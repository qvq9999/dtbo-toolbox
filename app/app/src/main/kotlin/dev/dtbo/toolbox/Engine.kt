package dev.dtbo.toolbox

import android.content.Context
import dev.dtbo.core.AvbFooter
import dev.dtbo.core.Change
import dev.dtbo.core.DtboImage
import dev.dtbo.core.FdtBlob
import dev.dtbo.core.HmbirdPatcher
import dev.dtbo.core.HmbirdScan
import dev.dtbo.core.PowerEditor
import dev.dtbo.core.DisplayEditor
import dev.dtbo.core.sha256Hex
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
    val bootDeviceState: String = "unknown", val bootStateSource: String = "unknown",
    val batteryType: String? = null, val runtimeVbatUvMv: Int? = null,
)

data class LoadedImage(
    val sourceName: String, val raw: ByteArray, val image: DtboImage, val avb: AvbFooter?,
) {
    val sha256: String get() = sha256Hex(raw)
    val fromPartition: Boolean get() = sourceName.startsWith("partition:")
}

data class PatchPlan(
    val entryIndex: Int, val patchedDtbo: ByteArray, val changes: List<Change>,
    val hmbird: HmbirdScan?, val notes: List<String>,
) {
    val sha256: String get() = sha256Hex(patchedDtbo)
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

    private fun exec(args: List<String>, timeoutSec: Long): ShellResult {
        val p = try { ProcessBuilder(args).redirectErrorStream(false).start() } catch (e: Exception) {
            return ShellResult(-1, ByteArray(0), e.message ?: e.javaClass.simpleName)
        }
        val out = ByteArrayOutputStream(); val err = ByteArrayOutputStream()
        val t1 = Thread { try { p.inputStream.use { it.copyTo(out) } } catch (_: Exception) {} }.apply { isDaemon = true; start() }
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
            val outBytes = if (readersDone) out.toByteArray() else ByteArray(0)
            val errText = if (readersDone) err.toString("UTF-8") else "output readers did not stop"
            return ShellResult(-1, outBytes, "timeout after ${timeoutSec}s: $errText")
        }
        if (!finishReaders(p, t1, t2)) {
            return ShellResult(-1, ByteArray(0), "process exited but output readers did not stop")
        }
        return ShellResult(p.exitValue(), out.toByteArray(), err.toString("UTF-8"))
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

    /** Reads authoritative androidboot.* values from bootconfig; props are only a fallback. */
    fun readBootState(): BootState {
        val text = su("cat /proc/bootconfig 2>/dev/null", 8).text
        return bootStateFrom(text) { prop(it) }
    }

    fun probe(): DeviceInfo {
        val root = su("id", 8).text.contains("uid=0")
        val boot = readBootState()
        val slot = boot.slotSuffix
        val byName = "/dev/block/by-name/dtbo$slot"
        val hasPart = if (root) su("test -e $byName && echo yes || echo no", 8).text.contains("yes")
        else sh("test -e $byName && echo yes || echo no", 8).text.contains("yes")
        val cmdline = if (root) su("cat /proc/cmdline 2>/dev/null", 8).text else sh("cat /proc/cmdline 2>/dev/null", 8).text
        val panel = Regex("(?:^|\\s)msm_drm\\.dsi_display0=([^:\\s]+)").find(cmdline)?.groupValues?.get(1)
        val batteryText = if (root) {
            su("printf 'BT='; cat /sys/class/oplus_chg/battery/battery_type 2>/dev/null; printf '\\nUV='; cat /sys/class/oplus_chg/battery/vbat_uv 2>/dev/null; printf '\\n'", 8).text
        } else ""
        val batteryType = Regex("(?:^|\\n)BT=([^\\r\\n]*)").find(batteryText)?.groupValues?.get(1)?.trim()
            ?.takeIf { Regex("^[A-Za-z0-9_,.+-]{1,64}$").matches(it) }
        val runtimeVbatUv = Regex("(?:^|\\n)UV=(\\d+)").find(batteryText)?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { it in 2000..5000 }
        return DeviceInfo(
            brand = prop("ro.product.brand"), model = prop("ro.product.model"), android = prop("ro.build.version.release"),
            slot = slot.ifEmpty { "(无)" }, prjname = boot.prjname.ifEmpty { "-" }, platform = prop("ro.board.platform"),
            verifiedBootState = boot.verifiedBootState, rootGranted = root,
            dtboDevice = if (hasPart) byName else "", soc = prop("ro.soc.model"),
            dtboIdx = boot.dtboIdx,
            panelName = panel,
            bootUnlocked = root && boot.isUnlockedOrange,
            bootDeviceState = boot.deviceState,
            bootStateSource = boot.source,
            batteryType = batteryType,
            runtimeVbatUvMv = runtimeVbatUv,
        )
    }

    /** Read the whole dtbo partition of the current slot through root; returns raw bytes. */
    fun readPartition(path: String): ShellResult = su("cat '$path'", 180)

    fun loadFromBytes(name: String, bytes: ByteArray): LoadedImage {
        val img = DtboImage.parse(bytes, sha256Hex(bytes))
        // DtboImage.parse validates every FDT header; parse each complete tree too so a malformed
        // entry is rejected before it replaces the current editing session.
        img.entries.forEach { FdtBlob.parse(it.dtBytes) }
        return LoadedImage(name, bytes, img, DtboImage.findAvbFooter(bytes))
    }

    class PlanException(message: String) : Exception(message)

    fun inspectEntry(image: LoadedImage, entryIndex: Int): FdtBlob =
        FdtBlob.parse(image.image.entries[entryIndex].dtBytes)

    fun entrySummary(image: LoadedImage, index: Int): String {
        val e = image.image.entries[index]
        return runCatching {
            val b = FdtBlob.parse(e.dtBytes)
            val pid = b.root.prop("oplus,project-id")?.value?.takeIf { it.isNotEmpty() && it.size % 4 == 0 }
                ?.u32s()?.joinToString(" ") { "0x%x".format(it) } ?: "-"
            val hwid = b.root.prop("oplus,hw-id")?.value?.u32s()?.joinToString(" ") { "0x%x".format(it) } ?: "-"
            val model = b.root.stringProp("model") ?: "-"
            "#$index  id=0x%x rev=0x%x  project=%s hw=[%s]  %s".format(e.id, e.rev, pid, hwid, model)
        }.getOrElse { "#$index  id=0x%x rev=0x%x  (FDT parse failed: %s)".format(e.id, e.rev, it.message) }
    }

    /** All project-id cells of this overlay (some versions declare two projects in one entry). */
    fun entryProjectIds(image: LoadedImage, index: Int): List<Long> = runCatching {
        val blob = FdtBlob.parse(image.image.entries[index].dtBytes)
        blob.root.prop("oplus,project-id")?.value?.takeIf { it.isNotEmpty() && it.size % 4 == 0 }?.u32s() ?: emptyList()
    }.getOrElse { emptyList() }

    fun entryProjectId(image: LoadedImage, index: Int): Long? = entryProjectIds(image, index).firstOrNull()

    /** true/false = comparable; null = this entry or runtime property has no usable numeric id. */
    fun projectIdMatches(image: LoadedImage, index: Int, runtimePrjname: String): Boolean? {
        val ids = entryProjectIds(image, index).takeIf { it.isNotEmpty() } ?: return null
        val runtime = runtimePrjname.trim().toLongOrNull() ?: return null
        return runtime in ids
    }

    fun buildPlan(
        base: LoadedImage, entryIndex: Int, hmbirdOn: Boolean,
        shutdownTargetMv: Int?, refreshTargetHz: Int, panelName: String?, batteryType: String? = null,
    ): PatchPlan {
        if (entryIndex !in base.image.entries.indices) throw PlanException("条目序号越界")
        val blob = FdtBlob.parse(base.image.entries[entryIndex].dtBytes)
        val changes = ArrayList<Change>()
        val notes = ArrayList<String>()
        var hmbirdScan: HmbirdScan? = null
        if (hmbirdOn) {
            hmbirdScan = HmbirdPatcher.apply(blob, changes)
            if (!hmbirdScan.applied && !hmbirdScan.alreadyPresent) notes.add(hmbirdScan.message)
        }
        if (shutdownTargetMv != null) {
            if (batteryType != null) {
                val templates = base.image.entries.indices.filter { it != entryIndex }.mapNotNull { idx ->
                    runCatching { FdtBlob.parse(base.image.entries[idx].dtBytes) }.getOrNull()
                }
                val result = PowerEditor.ensureRuntimeProfile(
                    blob, batteryType, templates, setOf("oplus,comm", "oplus,mms_gauge"), changes,
                )
                for (path in result.unresolved) {
                    notes.add("运行时电池配置 $batteryType 未覆盖 $path，且条目中无模板；该项可能不生效")
                }
            }
            PowerEditor.setShutdownVoltage(blob, shutdownTargetMv, changes, batteryType)
        }
        if (refreshTargetHz > 120) {
            val n = DisplayEditor.overclock(blob, panelName, refreshTargetHz, changes, autoDiscover = true)
            if (n == 0) notes.add("所选条目的显示节点不在已验证的实验超频列表")
        }

        val newEntries = base.image.entries.map { it.copy(custom = it.custom.copyOf(), dtBytes = it.dtBytes.copyOf()) }.toMutableList()
        if (changes.isNotEmpty()) {
            newEntries[entryIndex].dtBytes = blob.serialize()
            notes.add("仅改写了条目 #$entryIndex；其余条目逐字节保持")
        } else {
            notes.add("没有改动：输出与输入相同")
        }
        val rebuilt = DtboImage(base.image.headerSize, base.image.entrySize, base.image.pageSize, base.image.headerVersion, newEntries, ByteArray(0), 0, "")
        val patched = rebuilt.serialize()
        // sanity: reparse output and verify every untouched entry is byte-identical
        val check = DtboImage.parse(patched)
        if (check.entries.size != base.image.entries.size) throw PlanException("内部校验失败：条目数量变化")
        for (i in check.entries.indices) {
            if (i != entryIndex && !check.entries[i].dtBytes.contentEquals(base.image.entries[i].dtBytes)) {
                throw PlanException("内部校验失败：条目 #$i 被意外改动")
            }
        }
        notes.add("导出/刷入时使用原 AVB 元数据与 AOSP testkey 重签")
        return PatchPlan(entryIndex, patched, changes, hmbirdScan, notes)
    }

    fun thresholds(blob: FdtBlob) = PowerEditor.thresholds(blob)
    fun hmbirdScan(blob: FdtBlob) = HmbirdPatcher.scan(blob)
    fun refreshSupport(blob: FdtBlob, panelName: String?) = DisplayEditor.scan(blob, panelName, autoDiscover = true)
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
        ExportStorage.save(context, name, bytes, location)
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

/**
 * Flash an AVB-signed full partition image to the current active dtbo slot.
 * The partition path is derived from [activeSlot]; no caller-selected slot is accepted.
 * Safety chain: root + orange/unlocked + bootconfig slot recheck -> read target -> optional
 * configured-location backup (controlled by [saveBackup]) + hash verify -> dd -> full read-back hash compare.
 * [image] is either the plan's re-signed output or a user-selected verified dtbo image.
 */
fun flashSignedToPartition(
    context: Context,
    image: ByteArray,
    activeSlot: String,
    saveBackup: Boolean = true,
): FlashResult {
    val slot = activeSlotFrom(activeSlot) ?: return FlashResult(false, "当前槽位无效，已拒绝写入")
    val partition = "/dev/block/by-name/dtbo_$slot"
    val root = Engine.su("id", 8).text.contains("uid=0")
    if (!root) return FlashResult(false, "未取得 root 权限")
    val boot = Engine.readBootState()
    if (!boot.isUnlockedOrange) {
        return FlashResult(
            false,
            "设备 verifiedbootstate=${boot.verifiedBootState} · vbmeta.device_state=${boot.deviceState}（${boot.source}），仅 orange + unlocked 允许刷入，已拒绝写入",
        )
    }
    val bootSlot = activeSlotFrom(boot.slotSuffix)
        ?: return FlashResult(false, "无法确认当前槽位，已拒绝写入")
    if (bootSlot != slot) {
        return FlashResult(
            false,
            "当前槽位已变化（启动槽 ${bootSlot.uppercase()}，目标 ${slot.uppercase()}），已拒绝写入",
        )
    }
    val footer = DtboImage.findAvbFooter(image) ?: return FlashResult(false, "待刷镜像缺少 AVB footer，已拒绝写入")
    if (footer.vbmetaSize <= 0) return FlashResult(false, "AVB footer 无效，已拒绝写入")
    if (footer.vbmetaOffset < 0 || footer.vbmetaOffset > image.size.toLong() - footer.vbmetaSize) {
        return FlashResult(false, "AVB footer 的 vbmeta 范围越界，已拒绝写入")
    }
    val before = Engine.readPartition(partition)
    if (!before.ok || before.out.isEmpty()) {
        val why = before.err.trim().ifEmpty { "退出码 ${before.exit}，未返回错误输出" }
        return FlashResult(false, "读取目标分区 $partition 失败：$why")
    }
    if (image.size != before.out.size) {
        return FlashResult(false, "镜像大小 ${image.size} 与目标分区 ${before.out.size} 不一致，拒绝写入")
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
        tmp.writeBytes(image)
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
    val back = Engine.readPartition(partition)
    if (!back.ok || back.out.isEmpty()) {
        val why = back.err.trim().ifEmpty { "退出码 ${back.exit}，未返回错误输出" }
        return FlashResult(false, "写入完成但回读失败，暂停重启：$why · $restoreHint", backup?.backupName, backup?.backupLocation)
    }
    val backHash = sha256Hex(back.out)
    if (backHash != sha256Hex(image)) {
        val hint = if (backup != null) "请用备份恢复（$restoreHint）" else "未保存原版备份（设置已关闭）"
        return FlashResult(false, "回读哈希不一致，$hint", backup?.backupName, backup?.backupLocation)
    }
    return FlashResult(
        true,
        "已写入 dtbo_${slot} · AVB 镜像 · 回读 SHA-256 一致 · 重启后生效 · $restoreHint",
        backup?.backupName,
        backup?.backupLocation,
    )
}
