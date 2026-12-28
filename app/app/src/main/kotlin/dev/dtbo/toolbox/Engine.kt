package dev.dtbo.toolbox

import android.content.Context
import dev.dtbo.core.AvbFooter
import dev.dtbo.core.Change
import dev.dtbo.core.DtboImage
import dev.dtbo.core.FdtBlob
import dev.dtbo.core.FastChargeConfig
import dev.dtbo.core.FastChargeEditor
import dev.dtbo.core.HmbirdPatcher
import dev.dtbo.core.HmbirdScan
import dev.dtbo.core.ImageAssessment
import dev.dtbo.core.ImageLineageDetector
import dev.dtbo.core.PowerEditor
import dev.dtbo.core.TuningProfile
import dev.dtbo.core.TuningProfiles
import dev.dtbo.core.fdtTreesEqual
import dev.dtbo.core.DisplayEditor
import dev.dtbo.core.sha256Hex
import dev.dtbo.core.beU32
import dev.dtbo.core.u32s
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

data class ShellResult(val exit: Int, val out: ByteArray, val err: String) {
    val text: String get() = out.toString(Charsets.UTF_8)
    val ok: Boolean get() = exit == 0
}

data class DeviceInfo(
    val brand: String = "-", val model: String = "-", val android: String = "-",
    val slot: String = "", val prjname: String = "-", val platform: String = "-",
    val verifiedBootState: String = "unknown", val rootGranted: Boolean = false,
    val dtboDevice: String = "", val soc: String = "-", val dtboIdx: String = "",
    val panelName: String? = null, val bootUnlocked: Boolean = false,
    val batteryType: String? = null, val runtimeVbatUvMv: Int? = null,
    val pcbHwIds: List<Long> = emptyList(),
    val bootSource: String = "未知",
)

data class LoadedImage(
    val sourceName: String, val raw: ByteArray, val image: DtboImage, val avb: AvbFooter?,
    val assessment: ImageAssessment? = null,
    val blobs: List<FdtBlob> = emptyList(),
    /** Hash of this immutable raw snapshot. Computing it here avoids repeated 24 MiB scans on UI reads. */
    val sha256: String = sha256Hex(raw),
) {
    val fromPartition: Boolean get() = sourceName.startsWith("partition:")
    /** Cached parsed entry; avoids re-parsing the same 1.2 MB FDT across import/UI/plan paths. */
    fun blob(index: Int): FdtBlob = blobs.getOrNull(index) ?: FdtBlob.parse(image.entries[index].dtBytes, keepOriginal = false)
}

data class PatchPlan(
    val entryIndex: Int, val patchedDtbo: ByteArray, val changes: List<Change>,
    val hmbird: HmbirdScan?, val notes: List<String>,
    /** Hash of the immutable serialized plan, computed once at construction. */
    val sha256: String = sha256Hex(patchedDtbo),
) {
}

/** The image's preselected rate is read-only. Only a different selection is a display edit. */
internal data class RefreshSelection(val baselineHz: Int, val selectedHz: Int = baselineHz) {
    constructor(blob: FdtBlob, support: DisplayEditor.RefreshSupport) :
        this(DisplayEditor.currentRefreshHz(blob, support.targets.firstOrNull()))

    // null preserves the original panel, including any nonstandard timings. 0 requests stock.
    val editHz: Int? get() = selectedHz.takeUnless { it == baselineHz }

    fun select(hz: Int): RefreshSelection? = when (hz) {
        0, 120 -> copy(selectedHz = 0)
        in 121..175 -> copy(selectedHz = hz)
        else -> null
    }
}

object Engine {
    private fun stopTree(process: Process, rootShell: Boolean) {
        // Process.pid() is a Java 9 API exposed only on newer Android releases. Resolve it
        // reflectively so the timeout cleanup keeps working on minSdk 26 without a NewApi crash.
        val pid = try {
            (Process::class.java.getMethod("pid").invoke(process) as? Number)?.toLong() ?: -1L
        } catch (_: Throwable) {
            -1L
        }
        if (pid > 0) {
            // Android's java.lang.Process has no public descendant-kill API at minSdk 26.
            // Walk /proc/<pid>/task/<pid>/children recursively before killing the parent, so a
            // timed-out root `su -> sh -> dd` chain cannot keep writing after we report failure.
            val script = "k(){ for c in \$(cat /proc/\$1/task/\$1/children 2>/dev/null); do k \$c; done; kill -KILL \$1 2>/dev/null; }; k $pid"
            try {
                val killer = ProcessBuilder(if (rootShell) listOf("su", "-c", script) else listOf("sh", "-c", script))
                    .redirectErrorStream(true).start()
                if (!killer.waitFor(2, TimeUnit.SECONDS)) {
                    killer.destroyForcibly()
                }
            } catch (_: Throwable) {
                // Best effort only; the direct process is still force-killed below.
            }
        }
        process.destroyForcibly()
    }

    private fun finishReaders(process: Process, outThread: Thread, errThread: Thread): Boolean {
        outThread.join(5000)
        errThread.join(5000)
        if (outThread.isAlive || errThread.isAlive) {
            runCatching { process.inputStream.close() }
            runCatching { process.errorStream.close() }
            outThread.join(1000)
            errThread.join(1000)
        }
        return !outThread.isAlive && !errThread.isAlive
    }

    private fun exec(args: List<String>, timeoutSec: Long, expectedSize: Long? = null): ShellResult {
        val p = try { ProcessBuilder(args).redirectErrorStream(false).start() } catch (e: Exception) {
            return ShellResult(-1, ByteArray(0), e.message ?: e.javaClass.simpleName)
        }
        var out = ByteArray(0)
        var readFailed = false
        val err = ByteArrayOutputStream()
        val t1 = Thread {
            try { out = p.inputStream.use { readBounded(it, expectedSize) } } catch (_: Exception) { readFailed = true }
        }.apply { isDaemon = true; start() }
        val t2 = Thread { try { p.errorStream.use { it.copyTo(err) } } catch (_: Exception) {} }.apply { isDaemon = true; start() }
        val done = try { p.waitFor(timeoutSec, TimeUnit.SECONDS) } catch (e: InterruptedException) {
            stopTree(p, args.firstOrNull() == "su")
            Thread.currentThread().interrupt()
            finishReaders(p, t1, t2)
            return ShellResult(-1, ByteArray(0), "interrupted")
        }
        if (!done) {
            stopTree(p, args.firstOrNull() == "su")
            val readersDone = finishReaders(p, t1, t2)
            val outBytes = if (readersDone) out else ByteArray(0)
            val errText = if (readersDone) err.toString("UTF-8") else "output readers did not stop"
            return ShellResult(-1, outBytes, "timeout after ${timeoutSec}s: $errText")
        }
        if (!finishReaders(p, t1, t2)) {
            return ShellResult(-1, ByteArray(0), "process exited but output readers did not stop")
        }
        if (readFailed) return ShellResult(-1, ByteArray(0), "输出过大、长度不符或读取不完整")
        return ShellResult(p.exitValue(), out, err.toString("UTF-8"))
    }

    fun sh(cmd: String, timeoutSec: Long = 15): ShellResult = exec(listOf("sh", "-c", cmd), timeoutSec)
    fun su(cmd: String, timeoutSec: Long = 120): ShellResult = exec(listOf("su", "-c", cmd), timeoutSec)

    /**
     * Root command in the global mount namespace. KernelSU/ReSukiSU keeps a plain `su -c` inside
     * the calling app's per-process mount namespace, where other packages' /data/user/0 entries
     * are hidden. Cross-app maintenance (com.oplus.cosa reset) must use `-M/--mount-master`.
     */
    fun suGlobal(cmd: String, timeoutSec: Long = 120): ShellResult {
        val master = exec(listOf("su", "-M", "-c", cmd), timeoutSec)
        if (master.ok || !looksUnsupportedSuOption(master.err)) return master
        val long = exec(listOf("su", "--mount-master", "-c", cmd), timeoutSec)
        if (long.ok || !looksUnsupportedSuOption(long.err)) return long
        return exec(listOf("su", "-c", cmd), timeoutSec)
    }

    private fun looksUnsupportedSuOption(err: String): Boolean {
        val e = err.lowercase()
        return "unknown option" in e || "invalid option" in e || "unrecognized" in e || "usage:" in e || "inaccessible or not found" in e
    }

    fun prop(name: String): String = sh("getprop $name").text.trim().ifEmpty { "-" }

    /** Reads a small, fixed property set with one shell process instead of one process per key. */
    private fun props(names: List<String>): Map<String, String> {
        if (names.isEmpty()) return emptyMap()
        val command = names.joinToString(";") { name ->
            "printf '%s=' '$name'; getprop '$name'"
        }
        val lines = sh(command, 8).text.lineSequence().toList()
        return names.mapIndexedNotNull { i, name ->
            lines.getOrNull(i)?.substringAfter('=', "")?.trim()?.takeIf { it.isNotEmpty() }?.let { name to it }
        }.toMap()
    }

    /** Reads authoritative androidboot.* values from bootconfig; props are only a fallback. */
    fun readBootState(): BootState {
        val text = su("cat /proc/bootconfig 2>/dev/null", 8).takeIf { it.ok }?.text.orEmpty()
        val config = parseBootConfigText(text)
        val fallbackNames = buildList {
            if (config["androidboot.verifiedbootstate"].isNullOrBlank()) add("ro.boot.verifiedbootstate")
            if (config["androidboot.vbmeta.device_state"].isNullOrBlank()) {
                add("ro.boot.vbmeta.device_state")
                add("ro.boot.flash.locked")
            }
            if (config["androidboot.dtbo_idx"].isNullOrBlank()) add("ro.boot.dtbo_idx")
            if (config["androidboot.prjname"].isNullOrBlank()) add("ro.boot.prjname")
            if (config["androidboot.slot_suffix"].isNullOrBlank()) add("ro.boot.slot_suffix")
        }
        val fallback = props(fallbackNames.distinct())
        return bootStateFrom(text) { fallback[it] ?: "-" }
    }

    fun probe(): DeviceInfo {
        val root = su("id", 8).text.contains("uid=0")
        val boot = readBootState()
        val slot = activeSlotFrom(boot.slotSuffix)?.let { "_$it" }.orEmpty()
        val byName = "/dev/block/by-name/dtbo$slot"
        // One root (or one shell) process for all remaining read-only probes instead of four.
        val probeText = if (root) su(deviceProbeScript(byName, includeBattery = true), 10).text
        else sh(deviceProbeScript(byName, includeBattery = false), 10).text
        val raw = parseDeviceProbeRaw(probeText)
        val hasPart = slot.isNotEmpty() && raw.hasPart
        val cmdline = raw.cmdline
        val panel = Regex("(?:^|\\s)msm_drm\\.dsi_display0=([^:\\s]+)").find(cmdline)?.groupValues?.get(1)
        val pcbHw = Regex("PcbVersion-0x([0-9a-fA-F]+)").find(cmdline)?.groupValues?.get(1)?.toLongOrNull(16)
            ?.let { listOf(it) } ?: emptyList()
        val batteryType = raw.batteryType.takeIf { Regex("^[A-Za-z0-9_,.+-]{1,64}$").matches(it) }
        val runtimeVbatUv = raw.vbatUv.toIntOrNull()?.takeIf { it in 2000..5000 }
        val p = props(listOf("ro.product.brand", "ro.product.model", "ro.build.version.release", "ro.board.platform", "ro.soc.model"))
        return DeviceInfo(
            brand = p["ro.product.brand"] ?: "-", model = p["ro.product.model"] ?: "-", android = p["ro.build.version.release"] ?: "-",
            slot = slot.ifEmpty { "(无)" }, prjname = boot.prjname.ifEmpty { "-" }, platform = p["ro.board.platform"] ?: "-",
            verifiedBootState = boot.verifiedBootState, rootGranted = root,
            dtboDevice = if (hasPart) byName else "", soc = p["ro.soc.model"] ?: "-",
            dtboIdx = boot.dtboIdx,
            panelName = panel,
            bootUnlocked = root && boot.permitsWrite, bootSource = boot.source,
            pcbHwIds = pcbHw,
            batteryType = batteryType,
            runtimeVbatUvMv = runtimeVbatUv,
        )
    }

    /** Read the whole dtbo partition of the current slot through root; returns raw bytes. */
    fun readPartition(path: String, expectedSize: Int? = null): ShellResult =
        exec(listOf("su", "-c", "cat '$path'"), 180, expectedSize?.toLong())

    fun loadFromBytes(name: String, bytes: ByteArray): LoadedImage {
        val hash = sha256Hex(bytes)
        // The application keeps the complete raw image for original export and AVB inspection,
        // while the parsed container does not need another tail copy and each read-only FDT does
        // not need an original byte snapshot. Those snapshots are available through [raw].
        val img = DtboImage.parse(bytes, keepTrailing = false)
        // Parse each complete tree exactly once and reuse it for validation, lineage assessment,
        // entry summaries, sibling detection and plan comparison.
        val blobs = img.entries.map { FdtBlob.parse(it.dtBytes, keepOriginal = false) }
        val assessment = ImageLineageDetector.assess(img, blobs)
        return LoadedImage(name, bytes, img, DtboImage.findAvbFooter(bytes), assessment, blobs, hash)
    }

    class PlanException(message: String) : Exception(message)

    fun inspectEntry(image: LoadedImage, entryIndex: Int): FdtBlob = image.blob(entryIndex)

    fun entrySummary(image: LoadedImage, index: Int): String {
        val e = image.image.entries[index]
        return runCatching {
            val b = image.blob(index)
            val pid = b.root.prop("oplus,project-id")?.value?.takeIf { it.isNotEmpty() && it.size % 4 == 0 }
                ?.u32s()?.joinToString(" ") { "0x%x".format(it) } ?: "-"
            val hwid = b.root.prop("oplus,hw-id")?.value?.u32s()?.joinToString(" ") { "0x%x".format(it) } ?: "-"
            val model = b.root.stringProp("model") ?: "-"
            "#$index  id=0x%x rev=0x%x  project=%s hw=[%s]  %s".format(e.id, e.rev, pid, hwid, model)
        }.getOrElse { "#$index  id=0x%x rev=0x%x  (FDT parse failed: %s)".format(e.id, e.rev, it.message) }
    }

    @JvmOverloads
    fun buildPlan(
        base: LoadedImage, entryIndex: Int, hmbirdOn: Boolean,
        shutdownTargetMv: Int?, refreshTargetHz: Int?, panelName: String?, batteryType: String? = null,
        fastCharge: FastChargeConfig? = null,
        profile: TuningProfile? = null,
        extraEntryIndices: List<Int> = emptyList(),
        checkCancelled: () -> Unit = {},
    ): PatchPlan {
        checkCancelled()
        if (entryIndex !in base.image.entries.indices) throw PlanException("条目序号越界")
        val effectiveProfile = profile ?: TuningProfiles.forLineage(base.assessment?.lineage)
        if (fastCharge != null && fastCharge.isTouched && effectiveProfile == null) {
            throw PlanException("未确认系统版本标尺，拒绝写入快充参数（请先在识别卡片确认底包版本）")
        }
        val targets = (listOf(entryIndex) + extraEntryIndices.filter { it in base.image.entries.indices && it != entryIndex }).distinct()
        // Callers may pass the preselected rate. Decide once against the original primary
        // entry so an unrelated edit cannot copy its display settings to different siblings.
        val refreshEdit = refreshTargetHz?.let { hz ->
            val original = base.blob(entryIndex)
            val selection = RefreshSelection(original, refreshSupport(original, panelName)).select(hz)
                ?: throw IllegalArgumentException("刷新率仅支持 0 或 120–175Hz")
            selection.editHz
        }
        if (!hmbirdOn && shutdownTargetMv == null && refreshEdit == null && fastCharge?.isTouched != true &&
            base.raw.size >= 32 && base.raw.beU32().toInt() == DtboImage.DTBO_MAGIC
        ) {
            val size = base.raw.beU32(4).toInt()
            val unsigned = if (size == base.raw.size) base.raw else base.raw.copyOf(size)
            return PatchPlan(entryIndex, unsigned, emptyList(), null, listOf("没有改动，保留原始 DTBO 条目"))
        }
        // Keep untouched entries and their byte arrays shared with the immutable loaded image.
        // A copy is allocated only when a target actually serializes a changed tree.
        val newEntries = base.image.entries.toMutableList()
        val allChanges = ArrayList<Change>()
        val notes = ArrayList<String>()
        var primaryHmbirdScan: HmbirdScan? = null

        for (idx in targets) {
            checkCancelled()
            val entry = base.image.entries[idx]
            // Always edit a fresh tree. The cached blob is read-only application state and must
            // remain reusable for summaries, sibling detection, and subsequent plans.
            val blob = FdtBlob.parse(entry.dtBytes, keepOriginal = false)
            val changes = ArrayList<Change>()
            if (hmbirdOn) {
                checkCancelled()
                val hs = HmbirdPatcher.apply(blob, changes)
                if (idx == entryIndex) {
                    primaryHmbirdScan = hs
                    if (!hs.applied && !hs.alreadyPresent) notes.add(hs.message)
                }
            }
            if (fastCharge != null && fastCharge.isTouched && effectiveProfile != null) {
                checkCancelled()
                FastChargeEditor.apply(blob, fastCharge, changes, effectiveProfile.dataset)
            }
            if (shutdownTargetMv != null) {
                checkCancelled()
                PowerEditor.setShutdownVoltage(
                    blob, shutdownTargetMv, changes, batteryType,
                    effectiveProfile?.restrictUnknownBatteryToDefault ?: false,
                )
            }
            checkCancelled()
            if (refreshEdit == 0) {
                DisplayEditor.restoreStock(
                    blob, panelName, changes, autoDiscover = true,
                    restoreBacklightProp = effectiveProfile?.restoreBacklightCheckOnDefault ?: true,
                )
            } else if (refreshEdit != null) {
                val n = DisplayEditor.overclock(blob, panelName, refreshEdit, changes, autoDiscover = true)
                if (n == 0) notes.add("屏幕超频仅适配 AB849 P1 A0022 成品面板，当前条目未命中")
            }
            // Byte-exact revert guarantee: when the resulting tree equals the loaded entry's
            // original tree, reuse original bytes (skip FDT string-table canonicalization).
            if (changes.isNotEmpty() && fdtTreesEqual(blob.root, base.blob(idx).root)) {
                // No mutation occurred relative to the loaded tree. Reuse the existing entry and
                // its exact bytes instead of allocating a second copy.
            } else if (changes.isNotEmpty()) {
                newEntries[idx] = entry.copy(dtBytes = blob.serialize())
            }
            if (idx == entryIndex) allChanges.addAll(changes) else allChanges.addAll(changes.map { it.copy(path = "entry#$idx " + it.path) })
        }
        val changedEntries = targets.filter { !newEntries[it].dtBytes.contentEquals(base.image.entries[it].dtBytes) }
        if (changedEntries.isNotEmpty()) {
            notes.add("改写了条目 ${changedEntries.sorted().joinToString(", ") { "#$it" }}；其余条目逐字节保持")
        } else {
            notes.add("没有改动：各条目 DTB 保持原始字节（输出容器仅去除尾部旧 AVB 以便重签）")
        }
        val rebuilt = DtboImage(base.image.headerSize, base.image.entrySize, base.image.pageSize, base.image.headerVersion, newEntries, ByteArray(0))
        checkCancelled()
        val patched = rebuilt.serialize()
        // sanity: reparse output and verify every untouched entry is byte-identical
        val check = DtboImage.parse(patched, keepTrailing = false)
        if (check.entries.size != base.image.entries.size) throw PlanException("内部校验失败：条目数量变化")
        for (i in check.entries.indices) {
            checkCancelled()
            if (i !in targets && !check.entries[i].dtBytes.contentEquals(base.image.entries[i].dtBytes)) {
                throw PlanException("内部校验失败：条目 #$i 被意外改动")
            }
        }
        notes.add(if (base.avb == null) "原镜像无 AVB 尾部，修改版保持无签名" else "导出/刷入时使用原 AVB 元数据与 AOSP testkey 重签")
        return PatchPlan(entryIndex, patched, allChanges, primaryHmbirdScan, notes)
    }

    fun thresholds(blob: FdtBlob) = PowerEditor.thresholds(blob)
    fun hmbirdScan(blob: FdtBlob) = HmbirdPatcher.scan(blob)
    fun refreshSupport(blob: FdtBlob, panelName: String?) = DisplayEditor.scan(blob, panelName, autoDiscover = true)
}

/** Values of the read-only device probes gathered by [deviceProbeScript]. */
internal data class DeviceProbeRaw(
    val hasPart: Boolean,
    val cmdline: String,
    val batteryType: String,
    val vbatUv: String,
)

/**
 * One shell script that emits every remaining read-only probe with `@@KEY=` markers, so device
 * detection starts a single process for the partition test, cmdline and (optionally) battery
 * instead of one per read. The values feed the same parsers as before.
 */
internal fun deviceProbeScript(partitionPath: String, includeBattery: Boolean): String = buildString {
    val quoted = partitionPath.replace("'", "'\\''")
    append("printf '@@PART='; test -e '").append(quoted).append("' && echo yes || echo no; ")
    append("printf '@@CMDLINE='; cat /proc/cmdline 2>/dev/null; printf '\\n'; ")
    if (includeBattery) {
        append("printf '@@BT='; cat /sys/class/oplus_chg/battery/battery_type 2>/dev/null; printf '\\n'; ")
        append("printf '@@UV='; cat /sys/class/oplus_chg/battery/vbat_uv 2>/dev/null; printf '\\n'; ")
    }
}

/** Parses [deviceProbeScript] output; missing markers leave the corresponding value empty. */
internal fun parseDeviceProbeRaw(text: String): DeviceProbeRaw {
    var hasPart = false
    var cmdline = ""
    var batteryType = ""
    var vbatUv = ""
    for (line in text.lineSequence()) {
        when {
            line.startsWith("@@PART=") -> hasPart = line.removePrefix("@@PART=").trim() == "yes"
            line.startsWith("@@CMDLINE=") -> cmdline = line.removePrefix("@@CMDLINE=").trim()
            line.startsWith("@@BT=") -> batteryType = line.removePrefix("@@BT=").trim()
            line.startsWith("@@UV=") -> vbatUv = line.removePrefix("@@UV=").trim()
        }
    }
    return DeviceProbeRaw(hasPart, cmdline, batteryType, vbatUv)
}

data class BackupOutcome(
    val backupName: String, val backupLocation: String, val sha256: String,
)

/** Saves the pre-flash partition backup to the configured DTBO location and requires hash verification. */
fun saveTargetBackup(context: Context, targetSlot: String, bytes: ByteArray, stamp: Long = System.currentTimeMillis()): BackupOutcome {
    val expected = sha256Hex(bytes)
    val name = "dtbo_${targetSlot}_original_${stamp}.img"
    val location = ExportStorage.load(context)
    val saved = try {
        ExportStorage.save(context, name, bytes, location, expectedSha256 = expected)
    } catch (e: Exception) {
        throw IllegalStateException("导出备份失败（${location.displayLabel}）：${e.message ?: e.javaClass.simpleName}", e)
    }
    if (saved.sha256 != expected) throw IllegalStateException("备份回读哈希不一致")
    return BackupOutcome(saved.displayName, saved.displayLocation, expected)
}

data class FlashResult(
    val ok: Boolean,
    val message: String,
    val backupName: String? = null,
    val backupLocation: String? = null,
)

/** Both raw and generated images must pass the same checks before any backup or write. */
@Synchronized
fun flashSignedToPartition(
    context: Context,
    image: ByteArray,
    activeSlot: String,
    saveBackup: Boolean = true,
): FlashResult {
    if (FlashHistory.read(context) != null) return FlashResult(false, "本次开机已经写入，请先重启设备")
    val slot = activeSlotFrom(activeSlot) ?: return FlashResult(false, "当前槽位无效，已拒绝写入")
    val partition = "/dev/block/by-name/dtbo_$slot"
    val root = Engine.su("id", 8).text.contains("uid=0")
    if (!root) return FlashResult(false, "未取得 root 权限")
    val boot = Engine.readBootState()
    if (!boot.permitsWrite) return FlashResult(false, FLASH_GATE_MESSAGE)
    val bootSlot = boot.bootconfigSlot
        ?: return FlashResult(false, "无法确认当前槽位，已拒绝写入")
    if (bootSlot != slot) {
        return FlashResult(
            false,
            "当前槽位已变化（启动槽 ${bootSlot.uppercase()}，目标 ${slot.uppercase()}），已拒绝写入",
        )
    }
    val before = Engine.readPartition(partition)
    if (!before.ok || before.out.isEmpty()) {
        val why = before.err.trim().ifEmpty { "退出码 ${before.exit}，未返回错误输出" }
        return FlashResult(false, "读取目标分区 $partition 失败：$why")
    }
    val payload = try {
        prepareDtboForPartition(image, before.out.size)
    } catch (e: Exception) {
        return FlashResult(false, "待刷文件不可用：${e.message ?: e.javaClass.simpleName}")
    }
    val stamp = System.currentTimeMillis()
    val backup = if (saveBackup) {
        try {
            saveTargetBackup(context, slot, before.out, stamp)
        } catch (e: Exception) {
            return FlashResult(false, "备份未完成，已中止写入：${e.message ?: e.javaClass.simpleName}")
        }
    } else {
        null
    }
    val restoreHint = backup?.let { "备份：${it.backupLocation}" } ?: "未保存原版备份（设置已关闭）"
    val tmp = File(context.cacheDir, "flash_signed_${slot}_$stamp.img")
    val r = try {
        tmp.writeBytes(payload)
        // Preserve dd's status; `sync` must not mask a failed write.
        Engine.su("dd if='${tmp.absolutePath}' of='$partition' bs=4096 conv=fsync 2>&1; rc=\$?; sync; exit \$rc", 300)
    } catch (e: Exception) {
        return FlashResult(false, "准备写入镜像失败：${e.message ?: e.javaClass.simpleName} · $restoreHint", backup?.backupName, backup?.backupLocation)
    } finally {
        runCatching { tmp.delete() }
    }
    if (!r.ok) {
        val why = r.text.trim().ifEmpty { r.err.trim() }.ifEmpty { "退出码 ${r.exit}，未返回错误输出" }
        return FlashResult(false, "dd 写入失败（退出码 ${r.exit}）：${why.takeLast(240)} · $restoreHint", backup?.backupName, backup?.backupLocation)
    }
    val back = Engine.readPartition(partition, payload.size)
    if (!back.ok || back.out.isEmpty()) {
        val why = back.err.trim().ifEmpty { "退出码 ${back.exit}，未返回错误输出" }
        return FlashResult(false, "写入完成但回读失败，暂停重启：$why · $restoreHint", backup?.backupName, backup?.backupLocation)
    }
    val backHash = sha256Hex(back.out)
    if (backHash != sha256Hex(payload)) {
        val hint = if (backup != null) "请用备份恢复（$restoreHint）" else "未保存原版备份（设置已关闭）"
        return FlashResult(false, "回读哈希不一致，$hint", backup?.backupName, backup?.backupLocation)
    }
    val recorded = runCatching { FlashHistory.record(context, slot, backup?.backupLocation) }.getOrDefault(false)
    val warning = if (recorded) "" else " · 重启提醒保存失败，请勿重复刷写"
    return FlashResult(
        true,
        "已写入 dtbo_${slot} · 回读 SHA-256 一致 · 重启后生效 · $restoreHint$warning",
        backup?.backupName,
        backup?.backupLocation,
    )
}
