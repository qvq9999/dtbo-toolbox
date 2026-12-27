package dev.dtbo.toolbox

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Display
import androidx.core.content.FileProvider
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.dtbo.core.Change
import dev.dtbo.core.DisplayEditor
import dev.dtbo.core.DtboCompatibility
import dev.dtbo.core.EntryEquivalence
import dev.dtbo.core.FastChargeConfig
import dev.dtbo.core.FastChargeEditor
import dev.dtbo.core.FastChargeDataset
import dev.dtbo.core.HmbirdScan
import dev.dtbo.core.ImageAssessment
import dev.dtbo.core.Lineage
import dev.dtbo.core.NamedU32
import dev.dtbo.core.PowerEditor
import dev.dtbo.core.TuningProfile
import dev.dtbo.core.TuningProfiles
import dev.dtbo.core.sha256Hex
import dev.dtbo.core.u32s
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.UUID

/**
 * Shutdown slider mapping: floor is the verified product endpoint (2800 mV); ceiling is at least
 * the official factory baseline (3000 mV) so an image already at 2800 still has a usable range
 * instead of a collapsed slider. Values stay inside [SHUTDOWN_MIN_MV, SHUTDOWN_MAX_MV].
 */
internal fun effectiveSiblingSync(eligible: Boolean, userChoice: Boolean?): Boolean = userChoice ?: eligible

internal fun shutdownUiCeilingMv(baseMv: Int): Int =
    maxOf(baseMv, 3000).coerceIn(PowerEditor.SHUTDOWN_MIN_MV, PowerEditor.SHUTDOWN_MAX_MV)

internal fun shutdownTargetForSliderLevel(level: Int, baseMv: Int): Int {
    val low = PowerEditor.PRODUCT_TARGET_MV
    val ceiling = shutdownUiCeilingMv(baseMv)
    val maxLevel = FastChargeEditor.LEVEL_COUNT - 1
    return Math.round(low + (ceiling - low).toDouble() * level.coerceIn(0, maxLevel) / maxLevel).toInt()
        .coerceIn(PowerEditor.SHUTDOWN_MIN_MV, PowerEditor.SHUTDOWN_MAX_MV)
}

internal fun shutdownSliderLevel(targetMv: Int, baseMv: Int, touched: Boolean): Int {
    val low = PowerEditor.PRODUCT_TARGET_MV
    val ceiling = shutdownUiCeilingMv(baseMv)
    val span = ceiling - low
    val effective = if (!touched) baseMv else targetMv
    val maxLevel = FastChargeEditor.LEVEL_COUNT - 1
    return Math.round((effective - low).toDouble() / span * maxLevel).toInt().coerceIn(0, maxLevel)
}

data class ExternalFlash(
    val name: String, val bytes: ByteArray, val sha256: String, val entries: Int,
)

/** One runtime display mode exposed by the panel (resolution + refresh rate). */
data class DisplayModeOption(
    val modeId: Int,
    val sfModeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
) {
    val label: String get() = "${width}×${height} · ${formatRefreshRate(refreshRate)}"
}

fun formatRefreshRate(hz: Float): String {
    val r = Math.round(hz.toDouble())
    return if (Math.abs(hz - r) < 0.05) "${r}Hz" else String.format(Locale.US, "%.2fHz", hz)
}

private data class EntryDerived(
    val thresholds: List<NamedU32>,
    val hmbirdScan: HmbirdScan?,
    val refreshSupport: DisplayEditor.RefreshSupport,
    val fastChargeSupported: Boolean,
    val fastChargeConfig: FastChargeConfig,
    val refreshHz: Int,
    val shutdownBaselineMv: Int?,
    val siblingCandidates: List<Int>,
    val siblingSyncEligible: Boolean,
)

data class LogEntry(val text: String, val isError: Boolean = false)

private data class PlanRequest(
    val image: LoadedImage,
    val entry: Int,
    val hmbird: Boolean,
    val shutdown: Int?,
    val refresh: Int,
    val panel: String?,
    val battery: String?,
    val fastCharge: FastChargeConfig?,
    val profile: TuningProfile?,
    val extraEntries: List<Int>,
)

sealed class UpdateUiState {
    object Idle : UpdateUiState()
    object Checking : UpdateUiState()
    data class UpToDate(val manual: Boolean = false) : UpdateUiState()
    data class Available(val release: UpdateChecker.ReleaseInfo) : UpdateUiState()
    data class Error(val message: String) : UpdateUiState()
}

class AppState(val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val operationMutex = Mutex()
    private var activeOperations = 0
    private var planJob: Job? = null
    private var planVersion = 0L
    private var lastPlanRequest: PlanRequest? = null
    private var confirmedFlashVersion = -1L
    private var confirmedFlashSlot: String? = null
    private var confirmedFlashBackup: Boolean? = null
    private var confirmedExternalSha: String? = null
    private var confirmedExternalSlot: String? = null
    private var confirmedExternalBackup: Boolean? = null
    private var signedSavedResult: ExportStorage.ExportResult? = null
    private var shutdownBaseline by mutableStateOf(3000)
    private var pendingSavedState: Bundle? = null
    @Volatile private var sessionToken: String? = null
    private val sessionCacheLock = Any()
    private var cacheStatsRequest = 0L
    var initialized: Boolean = false
        private set
    var selectedTab by mutableStateOf(0)
    val pageScrollPositions = mutableStateMapOf<Int, Int>()
    private val pageScrollStates = mutableMapOf<Int, ScrollState>()

    /** Reuses the same ScrollState object when Android recreates the Activity in-process. */
    fun scrollStateFor(tab: Int): ScrollState =
        pageScrollStates.getOrPut(tab) { ScrollState(pageScrollPositions[tab] ?: 0) }

    var device by mutableStateOf(DeviceInfo())
    var status by mutableStateOf("准备中…")
    var busy by mutableStateOf(false)
    var planning by mutableStateOf(false)
    var image by mutableStateOf<LoadedImage?>(null)
    var entrySummaries by mutableStateOf<List<String>>(emptyList())
    var selectedEntry by mutableStateOf(0)
    var autoTargetReason by mutableStateOf("")
    var hmbirdOn by mutableStateOf(false)
    var shutdownTarget by mutableStateOf(3000)
    private var shutdownTouched by mutableStateOf(false)
    val shutdownBaseMv: Int get() = shutdownBaseline
    val shutdownIsTouched: Boolean get() = shutdownTouched
    var refreshTargetHz by mutableStateOf(0)
    var fastChargeConfig by mutableStateOf(FastChargeConfig())
        private set
    /** Levels already present in the loaded image; user selections are applied relative to this. */
    var fastChargeBaseline by mutableStateOf(FastChargeConfig())
        private set
    var fastChargeSupported by mutableStateOf(false)
        private set

    /** Manual override of detected base lineage (null = automatic). */
    var lineageOverride by mutableStateOf<Lineage?>(null)
        private set
    /** Only when sibling entries are semantically equivalent (ignoring hw-id / phandle numbering). */
    var siblingSyncEligible by mutableStateOf(true)
        private set
    /** null = follow automatic default (ON when equivalent, OFF when variants differ); explicit Boolean = user choice. */
    private var siblingSyncUserChoice: Boolean? = null
    val syncSiblingEntries: Boolean get() = effectiveSiblingSync(siblingSyncEligible, siblingSyncUserChoice)
    var siblingEntryCandidates by mutableStateOf<List<Int>>(emptyList())
        private set

    val imageAssessment: ImageAssessment? get() = image?.assessment
    val activeProfile: TuningProfile? get() = TuningProfiles.forLineage(lineageOverride ?: image?.assessment?.lineage)
    val activeLineage: Lineage get() = lineageOverride ?: image?.assessment?.lineage ?: Lineage.UNKNOWN
    val fastChargeDataset: FastChargeDataset get() = activeProfile?.dataset ?: FastChargeEditor.c17Dataset

    /** True while the controls describe a change relative to the loaded image snapshot. */
    val hasPendingEdits: Boolean
        get() = hmbirdOn || shutdownTouched || refreshTargetHz != 0 || fastChargeConfig != fastChargeBaseline

    /** Number of items the USER changed relative to the loaded image snapshot (not baseline non-zero count). */
    val fastChargeUserDeltaCount: Int
        get() {
            val ds = activeProfile?.dataset ?: return 0
            var n = 0
            for (c in ds.controls) if ((fastChargeConfig.values[c.id] ?: 0) != (fastChargeBaseline.values[c.id] ?: 0)) n++
            for (t in ds.toggles) if ((fastChargeConfig.toggles[t.id] == true) != (fastChargeBaseline.toggles[t.id] == true)) n++
            return n
        }
    var refreshSupport by mutableStateOf(DisplayEditor.RefreshSupport(null, false, false, false))
    // Runtime display-mode selector + refresh-rate test (overview quick actions).
    var displayModes by mutableStateOf<List<DisplayModeOption>>(emptyList())
        private set
    var currentDisplayModeId by mutableStateOf(-1)
        private set
    var displayMessage by mutableStateOf<String?>(null)
        private set
    var displayBusy by mutableStateOf(false)
        private set
    var appliedDisplayOption by mutableStateOf<DisplayModeOption?>(null)
        private set
    var displayModeDialogVisible by mutableStateOf(false)
        private set
    var refreshTestDialogVisible by mutableStateOf(false)
        private set
    var hmbirdScan by mutableStateOf<HmbirdScan?>(null)
    var thresholds by mutableStateOf<List<NamedU32>>(emptyList())
    var plan by mutableStateOf<PatchPlan?>(null)
    var planError by mutableStateOf<String?>(null)
    var changes by mutableStateOf<List<Change>>(emptyList())
    var notes by mutableStateOf<List<String>>(emptyList())
    var updateState by mutableStateOf<UpdateUiState>(UpdateUiState.Idle)
        private set
    var updateProgress by mutableStateOf<Int?>(null)
        private set
    var updateMessage by mutableStateOf<String?>(null)
        private set
    var pendingInstallUri by mutableStateOf<Uri?>(null)
        private set
    var changelogVisible by mutableStateOf(false)
        private set
    private val updatePrefs = context.getSharedPreferences("dtbo_settings", Context.MODE_PRIVATE)
    val logs = mutableStateListOf<LogEntry>()

    // AVB signing + current-slot flashing
    var signedImage by mutableStateOf<ByteArray?>(null)
    var signedInfo by mutableStateOf<String?>(null)
    var avbInfo by mutableStateOf<AvbSigner.AvbInfo?>(null)
    var flashConfirm by mutableStateOf(false)
    var externalConfirm by mutableStateOf(false)
    var externalFlash by mutableStateOf<ExternalFlash?>(null)
    var flashMessage by mutableStateOf<String?>(null)
    var flashMessageIsError by mutableStateOf(false)
        private set
    /** True after a verified dtbo write; the primary action stays "reboot" until the device restarts. */
    var flashSucceeded by mutableStateOf(false)
        private set
    var lastFlashBackupPath by mutableStateOf<String?>(null)
        private set
    var exportMessage by mutableStateOf<String?>(null)
    var exportMessageIsError by mutableStateOf(false)
    var storagePermissionRequest by mutableStateOf(0)
    private var afterStoragePermission: (() -> Unit)? = null

    // Settings
    var exportLocation by mutableStateOf(ExportStorage.load(context))
        private set
    var exportLocationValid by mutableStateOf(ExportStorage.isAccessValid(context, exportLocation))
        private set
    var cacheBytes by mutableStateOf(0L)
        private set
    var cacheFiles by mutableStateOf(0)
        private set
    var backupBeforeFlash by mutableStateOf(AppSettings.backupBeforeFlash(context))
        private set

    // Cloud model spoofing
    private val cloudPrefs = context.getSharedPreferences(CloudControl.PREFS_GROUP, Context.MODE_PRIVATE)
    /** The code actually written to LSPosed / the hook (truth from remote preferences). */
    var fakePrjname by mutableStateOf(CloudCode.sanitize(cloudPrefs.getString(CloudControl.KEY_PRJ, null)))
        private set
    /** Draft preset selected on the page; only written to LSPosed when the user taps apply. */
    var cloudSelectedPrjname by mutableStateOf(fakePrjname)
        private set
    private var cloudSelectionTouched = false
    var cloudMessage by mutableStateOf<String?>(null)

    // Live cloud state: the LSPosed service binder (framework/scope) + a root probe of the cloud
    // app's cache and the module heartbeat. Only refreshed on demand, never polled.
    var cloudService by mutableStateOf<LsposedServiceInfo?>(null)
        private set
    var cloudServiceChecked by mutableStateOf(false)
        private set
    var cloudProbe by mutableStateOf<CloudLiveProbe?>(null)
        private set
    var cloudStatusBusy by mutableStateOf(false)
        private set
    var cloudStatusAt by mutableStateOf(0L)
        private set
    private var cloudRefreshQueued = false
    private var cloudAutoProbed = false
    private val cloudServiceObserver: () -> Unit = {
        // A real service bind/die is the only reactive refresh. Coalesce with an in-flight probe so
        // the single auto probe per app open is not doubled at startup, while later changes update.
        scope.launch {
            if (selectedTab == 2 && !cloudStatusBusy) {
                cloudAutoProbed = true
                refreshCloudStatus(force = true)
            }
        }
    }

    init {
        LsposedBridge.addObserver(cloudServiceObserver)
    }

    val activeSlot: String?
        get() = activeSlotFrom(device.slot)
    val currentSlotLetter: String
        get() = activeSlot ?: "?"

    fun log(msg: String, isError: Boolean = false) {
        logs.add(0, LogEntry(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + "  " + msg, isError))
        if (logs.size > 200) while (logs.size > 200) logs.removeAt(logs.size - 1)
    }

    private fun io(block: suspend () -> Unit) {
        scope.launch {
            activeOperations++
            busy = true
            try {
                operationMutex.withLock { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "出错：${e.message ?: e.javaClass.simpleName}"
                log("错误：${e.message ?: e.javaClass.simpleName}", isError = true)
            } finally {
                activeOperations = (activeOperations - 1).coerceAtLeast(0)
                busy = activeOperations > 0
            }
        }
    }

    private fun resetWriteConfirmations(clearMessage: Boolean = true) {
        flashConfirm = false
        externalConfirm = false
        confirmedFlashVersion = -1L
        confirmedFlashSlot = null
        confirmedFlashBackup = null
        confirmedExternalSha = null
        confirmedExternalSlot = null
        confirmedExternalBackup = null
        if (clearMessage) setFlashMessage(null, false)
    }

    private fun setFlashMessage(message: String?, isError: Boolean = false) {
        flashMessage = message
        flashMessageIsError = isError
    }

    private fun invalidateSignedArtifacts(clearMessages: Boolean = true) {
        signedImage = null
        signedInfo = null
        signedSavedResult = null
        resetWriteConfirmations(clearMessage = clearMessages)
        if (clearMessages) {
            exportMessage = null
            exportMessageIsError = false
        }
    }

    private fun cancelPlanWork() {
        planJob?.cancel()
        planJob = null
        planVersion++
        lastPlanRequest = null
        planning = false
    }

    private suspend fun probeDeviceIntoState() {
        val previousSlot = activeSlot
        val d = withContext(Dispatchers.IO) { Engine.probe() }
        device = d
        if (previousSlot != activeSlot) resetWriteConfirmations()
    }

    /** MainActivity passes its savedInstanceState so system-recreated tasks can restore once. */
    fun attachSavedState(savedInstanceState: Bundle) {
        pendingSavedState = savedInstanceState
        selectedTab = savedInstanceState.getInt(KEY_BUNDLE_TAB, 0).coerceIn(0, PAGE_COUNT - 1)
        for (i in 0 until PAGE_COUNT) {
            pageScrollPositions[i] = savedInstanceState.getInt("$KEY_BUNDLE_SCROLL$i", 0)
        }
    }

    /**
     * Startup: probe the device. A session is restored only when Android recreated this Activity
     * from saved instance state (same task). A fresh launch, including after removing the app from
     * recents, starts clean. Legacy persistent-session storage from older builds is deleted.
     */
    fun initialize(initialUri: Uri? = null) {
        if (initialized) {
            if (initialUri != null) importUri(initialUri)
            return
        }
        initialized = true
        checkUpdate(force = false)
        refreshSettingsInfo()
        io {
            status = "正在检测设备…"
            probeDeviceIntoState()
            withContext(Dispatchers.IO) { purgeLegacyPersistentSession() }
            val saved = pendingSavedState
            pendingSavedState = null
            if (saved != null) {
                selectedTab = saved.getInt(KEY_BUNDLE_TAB, 0).coerceIn(0, PAGE_COUNT - 1)
                for (i in 0 until PAGE_COUNT) pageScrollPositions[i] = saved.getInt("$KEY_BUNDLE_SCROLL$i", 0)
            }
            val restored = if (saved != null) {
                restoreSavedSession(saved)
            } else {
                sessionToken = null
                withContext(Dispatchers.IO) { clearSessionCacheNow() }
                false
            }
            if (initialUri != null) {
                importUriInternal(initialUri)
            } else {
                status = if (restored) "已恢复上次会话 · 条目 #$selectedEntry"
                else if (device.rootGranted) "Root 已连接 · 当前槽 ${currentSlotLetter.uppercase()}" else "未取得 root · 可离线导入镜像"
            }
            refreshCacheStats()
            // Do not run the root cloud probe at startup; the cloud page requests it when shown.
            if (selectedTab == 2) refreshCloudStatusOnce()
        }
    }

    /** Re-entering the app re-checks the cloud page only for the first probe of this session. */
    fun onAppResumed() {
        if (selectedTab == 2) refreshCloudStatusOnce()
    }

    fun refreshDevice() = io {
        status = "正在检测设备…"
        probeDeviceIntoState()
        // Refreshing is a new device snapshot: never leave a previously armed write confirmation.
        resetWriteConfirmations()
        if (image != null) schedulePlan()
        status = if (device.rootGranted) "Root 已连接 · 当前槽 ${currentSlotLetter.uppercase()}" else "未取得 root · 可离线导入镜像"
        log("设备 ${device.brand}/${device.model} · Android ${device.android} · 当前槽 ${currentSlotLetter.uppercase()} · prjname ${device.prjname}")
        if (selectedTab == 2) refreshCloudStatusOnce()
    }

    fun readDeviceDtbo() = io {
        val path = device.dtboDevice
        if (path.isEmpty()) { status = "未找到 dtbo 分区"; return@io }
        status = "正在读取当前槽 dtbo…"
        val r = withContext(Dispatchers.IO) { Engine.readPartition(path) }
        if (!r.ok || r.out.isEmpty()) { status = "读取失败"; log("读取 $path 失败 ${r.err.take(120)}"); return@io }
        val loaded = withContext(Dispatchers.IO) { Engine.loadFromBytes("partition:$path", r.out) }
        adoptImage(loaded)
        status = "已读取当前槽 DTBO · ${loaded.image.entries.size} 个条目"
        log("读取当前槽 DTBO 成功 · ${loaded.image.entries.size} 条目 · ${loaded.raw.size} 字节")
    }

    private fun readUriBytes(uri: Uri, limit: Long = MAX_IMAGE_BYTES): ByteArray {
        if (uri.scheme == "file") {
            val file = File(uri.path ?: throw IllegalStateException("empty file uri"))
            if (file.length() > limit) throw IOException("镜像超过 ${limit / 1024 / 1024} MiB 上限")
            return file.inputStream().use { readLimited(it, limit) }
        }
        val input = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("无法打开文件")
        return input.use { readLimited(it, limit) }
    }

    private fun readLimited(input: InputStream, limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            total += read
            if (total > limit) throw IOException("镜像超过 ${limit / 1024 / 1024} MiB 上限")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private suspend fun importUriInternal(uri: Uri) {
        status = "正在导入镜像…"
        if (device.model == "-") device = withContext(Dispatchers.IO) { Engine.probe() }
        val bytes = withContext(Dispatchers.IO) { readUriBytes(uri) }
        val name = uri.lastPathSegment ?: "imported.img"
        val loaded = withContext(Dispatchers.IO) { Engine.loadFromBytes(name, bytes) }
        adoptImage(loaded)
        status = "已导入 $name · ${loaded.image.entries.size} 个条目"
        log("导入 $name · ${loaded.image.entries.size} 个条目")
    }

    fun importUri(uri: Uri) = io { importUriInternal(uri) }

    /** Reads the selected image's own project/hardware/panel data; imported images are not assumed to be the runtime partition. */
    private suspend fun autoPickEntry(loaded: LoadedImage): Pair<Int, String> {
        val pick = withContext(Dispatchers.IO) {
            DtboCompatibility.pick(
                loaded.image,
                device.prjname,
                device.dtboIdx,
                device.panelName,
                loaded.fromPartition,
                device.pcbHwIds,
                loaded.blobs,
            )
        }
        return pick.index to pick.reason
    }

    private fun clearSessionCacheNow() {
        // A cache write is intentionally asynchronous. Serialize cleanup with that write so an
        // old import cannot recreate a session image after the task has been removed.
        synchronized(sessionCacheLock) {
            runCatching { CacheManager.clear(context.cacheDir, context.filesDir, null) }
        }
    }

    /** Called only when the task really finishes (Back or removal from recents), not on backgrounding. */
    fun disposeForTaskRemoval() {
        LsposedBridge.removeObserver(cloudServiceObserver)
        clearSessionCacheNow()
        scope.cancel()
    }

    private fun purgeLegacyPersistentSession() {
        runCatching { File(context.filesDir, "session").deleteRecursively() }
        runCatching { File(context.filesDir, "backups").deleteRecursively() }
        runCatching { File(context.filesDir, "last_signed_dtbo.img").delete() }
        runCatching { context.deleteSharedPreferences("dtbo_session") }
    }

    private suspend fun cacheSessionImage(loaded: LoadedImage, token: String) {
        try {
            withContext(Dispatchers.IO) {
                synchronized(sessionCacheLock) {
                    // A later import owns the cache. The older job must leave it untouched.
                    if (sessionToken != token) return@synchronized
                    val d = File(context.cacheDir, "session").apply { mkdirs() }
                    d.listFiles()?.forEach { if (it.name != "$token.img") it.deleteRecursively() }
                    val tmp = File(d, "$token.tmp")
                    val dst = File(d, "$token.img")
                    FileOutputStream(tmp).use { out ->
                        out.write(loaded.raw)
                        out.flush()
                        out.fd.sync()
                    }
                    if (!tmp.renameTo(dst)) {
                        dst.delete()
                        if (!tmp.renameTo(dst)) throw IllegalStateException("无法写入会话镜像")
                    }
                }
            }
            if (sessionToken != token) return
        } catch (e: Exception) {
            if (sessionToken == token) {
                sessionToken = null
                log("会话缓存失败：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /** Tiny task-scoped state for Android's saved-instance bundle; the 25 MB image stays in cache. */
    fun saveToSavedState(outState: Bundle) {
        outState.putInt(KEY_BUNDLE_TAB, selectedTab)
        for (i in 0 until PAGE_COUNT) {
            outState.putInt("$KEY_BUNDLE_SCROLL$i", pageScrollStates[i]?.value ?: pageScrollPositions[i] ?: 0)
        }
        val img = image ?: return
        val token = sessionToken ?: return
        outState.putString(KEY_BUNDLE_TOKEN, token)
        outState.putString(KEY_BUNDLE_SHA, img.sha256)
        outState.putString(KEY_BUNDLE_SOURCE, img.sourceName)
        outState.putInt(KEY_BUNDLE_ENTRY, selectedEntry)
        outState.putString(KEY_BUNDLE_REASON, autoTargetReason)
        outState.putBoolean(KEY_BUNDLE_HMBIRD, hmbirdOn)
        outState.putInt(KEY_BUNDLE_SHUTDOWN, shutdownTarget)
        outState.putBoolean(KEY_BUNDLE_SHUTDOWN_TOUCHED, shutdownTouched)
        outState.putInt(KEY_BUNDLE_REFRESH, refreshTargetHz)
        outState.putString(KEY_BUNDLE_FAST_VALUES, fastChargeConfig.values.entries.joinToString(",") { "${it.key}:${it.value}" })
        outState.putString(KEY_BUNDLE_FAST_TOGGLES, fastChargeConfig.toggles.filterValues { it }.keys.joinToString(","))
        outState.putString(KEY_BUNDLE_FAST_RESTORE, fastChargeConfig.restoreToggles.joinToString(","))
        outState.putString(KEY_BUNDLE_LINEAGE_OVERRIDE, lineageOverride?.name)
        outState.putString(KEY_BUNDLE_SYNC_SIBLINGS_CHOICE, siblingSyncUserChoice?.toString())
    }

    private suspend fun restoreSavedSession(saved: Bundle): Boolean {
        val token = saved.getString(KEY_BUNDLE_TOKEN) ?: return false
        val dst = File(File(context.cacheDir, "session"), "$token.img")
        if (!dst.isFile) {
            log("恢复会话失败：缓存镜像不存在")
            return false
        }
        val expectedSha = saved.getString(KEY_BUNDLE_SHA, null)
        val source = saved.getString(KEY_BUNDLE_SOURCE, "saved.img") ?: "saved.img"
        val loaded = try {
            withContext(Dispatchers.IO) {
                val bytes = dst.readBytes()
                if (expectedSha != null && sha256Hex(bytes) != expectedSha) throw IllegalStateException("保存的镜像哈希不一致")
                Engine.loadFromBytes(source, bytes)
            }
        } catch (e: Exception) {
            log("恢复会话失败：${e.message ?: e.javaClass.simpleName}")
            withContext(Dispatchers.IO) { clearSessionCacheNow() }
            return false
        }
        sessionToken = token
        adoptImage(loaded, restored = saved)
        log("已恢复会话 · ${loaded.sourceName} · 条目 #$selectedEntry · 设置已还原")
        return true
    }

    private suspend fun adoptImage(loaded: LoadedImage, restored: Bundle? = null) {
        cancelPlanWork()
        plan = null
        changes = emptyList()
        notes = emptyList()
        planError = null
        thresholds = emptyList()
        hmbirdScan = null
        refreshSupport = DisplayEditor.RefreshSupport(null, false, false, false)
        fastChargeSupported = false
        fastChargeConfig = FastChargeConfig()
        fastChargeBaseline = FastChargeConfig()
        lineageOverride = if (restored != null) {
            restored.getString(KEY_BUNDLE_LINEAGE_OVERRIDE, null)?.let { runCatching { Lineage.valueOf(it) }.getOrNull() }
        } else null
        siblingSyncUserChoice = restored?.let { saved ->
            if (saved.containsKey(KEY_BUNDLE_SYNC_SIBLINGS_CHOICE)) {
                when (saved.getString(KEY_BUNDLE_SYNC_SIBLINGS_CHOICE)) {
                    "true" -> true
                    "false" -> false
                    else -> null
                }
            } else null
        }
        siblingEntryCandidates = emptyList()
        avbInfo = null
        invalidateSignedArtifacts()
        image = loaded
        val (picked, pickedReason) = autoPickEntry(loaded)
        if (restored != null) {
            selectedEntry = restored.getInt(KEY_BUNDLE_ENTRY, picked).takeIf { it in loaded.image.entries.indices } ?: picked
            autoTargetReason = restored.getString(KEY_BUNDLE_REASON, pickedReason)?.takeIf { it.isNotBlank() } ?: pickedReason
        } else {
            selectedEntry = picked
            autoTargetReason = pickedReason
        }
        externalFlash = null
        entrySummaries = withContext(Dispatchers.IO) { loaded.image.entries.indices.map { Engine.entrySummary(loaded, it) } }
        refreshEntry(restored)
        if (restored == null) {
            val token = UUID.randomUUID().toString()
            sessionToken = token
            scope.launch(Dispatchers.IO) { cacheSessionImage(loaded, token) }
        }
    }

    private suspend fun refreshEntry(restored: Bundle? = null) {
        val img = image ?: return
        val idx = selectedEntry.coerceIn(0, img.image.entries.size - 1)
        val panelName = device.panelName
        // Derive everything off the main thread first, then publish one coherent snapshot. A
        // failure cannot leave half of the previous image's capabilities next to the new image.
        val profileForEntry = TuningProfiles.forLineage(lineageOverride ?: img.assessment?.lineage)
        val derived = withContext(Dispatchers.IO) {
            val blob = Engine.inspectEntry(img, idx)
            val support = Engine.refreshSupport(blob, panelName)
            val ds = profileForEntry?.dataset
            val fastSupported = ds != null && FastChargeEditor.isLayoutSupported(blob, ds)
            val selectedBlob = img.blob(idx)
            val myProjects = selectedBlob.root.prop("oplus,project-id")?.value?.takeIf { it.size % 4 == 0 }?.u32s()?.toSet() ?: emptySet()
            val siblings = if (myProjects.isEmpty()) emptyList() else img.image.entries.indices.filter { other ->
                other != idx && (img.blob(other).root.prop("oplus,project-id")?.value?.takeIf { it.size % 4 == 0 }?.u32s()?.any { it in myProjects } == true)
            }
            val eligible = siblings.isNotEmpty() && siblings.all { EntryEquivalence.equivalent(selectedBlob, img.blob(it)) }
            EntryDerived(
            thresholds = Engine.thresholds(blob),
            hmbirdScan = Engine.hmbirdScan(blob),
            refreshSupport = support,
            fastChargeSupported = fastSupported,
            fastChargeConfig = if (fastSupported) FastChargeEditor.detectConfig(blob, ds) else FastChargeConfig(),
            refreshHz = if (support.found && support.whitelisted) DisplayEditor.currentRefreshHz(blob, support.targets.firstOrNull() ?: panelName) else 0,
            shutdownBaselineMv = PowerEditor.currentShutdownMv(blob),
            siblingCandidates = siblings,
            siblingSyncEligible = eligible,
        )
        }
        thresholds = derived.thresholds
        hmbirdScan = derived.hmbirdScan
        refreshSupport = derived.refreshSupport
        hmbirdOn = false
        refreshTargetHz = derived.refreshHz
        fastChargeBaseline = derived.fastChargeConfig
        fastChargeConfig = derived.fastChargeConfig
        fastChargeSupported = derived.fastChargeSupported
        siblingEntryCandidates = derived.siblingCandidates
        siblingSyncEligible = derived.siblingSyncEligible
        // The slider baseline is the loaded image's own shutdown threshold: an imported endpoint
        // image carries 2800, while the current stock image (and old runtime sysfs) reads 3000.
        // The runtime reading is only a fallback for layouts that expose no threshold node.
        val originalShutdown = derived.shutdownBaselineMv ?: device.runtimeVbatUvMv ?: 3000
        shutdownBaseline = originalShutdown.coerceIn(PowerEditor.SHUTDOWN_MIN_MV, PowerEditor.SHUTDOWN_MAX_MV)
        shutdownTarget = shutdownBaseline
        shutdownTouched = false
        if (restored != null) {
            val scan = hmbirdScan
            hmbirdOn = restored.getBoolean(KEY_BUNDLE_HMBIRD, false) && scan != null &&
                !scan.alreadyPresent && scan.targetFragments.isNotEmpty()
            shutdownTarget = restored.getInt(KEY_BUNDLE_SHUTDOWN, shutdownTarget)
                .coerceIn(PowerEditor.SHUTDOWN_MIN_MV, PowerEditor.SHUTDOWN_MAX_MV)
            shutdownTouched = restored.getBoolean(KEY_BUNDLE_SHUTDOWN_TOUCHED, shutdownTarget != shutdownBaseline)
            val canOc = refreshSupport.found && refreshSupport.has120 && refreshSupport.whitelisted
            refreshTargetHz = restored.getInt(KEY_BUNDLE_REFRESH, 0).takeIf { it in 120..175 && canOc }?.takeIf { it != 120 } ?: 0
            val ds = profileForEntry?.dataset
            if (ds != null) {
                val rawValues = HashMap<String, Int>()
                for (part in restored.getString(KEY_BUNDLE_FAST_VALUES, "").orEmpty().split(',')) {
                    val kv = part.split(':')
                    val v = kv.getOrNull(1)?.toIntOrNull()
                    if (kv.size == 2 && v != null && FastChargeEditor.isValidControlLevel(kv[0], v, ds)) rawValues[kv[0]] = v
                }
                val rawToggles = restored.getString(KEY_BUNDLE_FAST_TOGGLES, "").orEmpty()
                    .split(',').filter { FastChargeEditor.isValidToggle(it, ds) }.associateWith { true }
                val rawRestore = restored.getString(KEY_BUNDLE_FAST_RESTORE, "").orEmpty()
                    .split(',').filter { FastChargeEditor.isValidToggle(it, ds) }.toSet()
                fastChargeConfig = FastChargeConfig(rawValues, rawToggles, rawRestore)
            } else {
                fastChargeConfig = derived.fastChargeConfig
            }
        }
        resetWriteConfirmations()
        val recognizedPanels = refreshSupport.profiles.joinToString("/").ifEmpty { device.panelName ?: "-" }
        log((if (restored != null) "恢复目标条目 #$idx" else "自动定位条目 #$idx") + "（$autoTargetReason）· ${thresholds.size} 项关机阈值 · 面板 $recognizedPanels" +
            (device.batteryType?.let { " · 电池 $it" } ?: "") + (device.runtimeVbatUvMv?.let { " · 运行时截止 ${it}mV" } ?: ""))
        schedulePlan()
    }

    /**
     * Latest-wins plan rebuild. Old artifacts are invalidated synchronously, every older job is
     * cancelled, and a result is accepted only if it still belongs to the current image/version.
     */
    private fun schedulePlan() {
        val img = image
        if (img == null) {
            planJob?.cancel()
            planJob = null
            planVersion++
            invalidateSignedArtifacts()
            lastPlanRequest = null
            plan = null
            changes = emptyList()
            notes = emptyList()
            planning = false
            return
        }
        val entry = selectedEntry
        val hmbird = hmbirdOn
        val shutdown = shutdownTarget.takeIf { shutdownTouched }
        val refresh = refreshTargetHz
        val panel = device.panelName
        val battery = device.batteryType
        val profile = activeProfile
        // Only a config that differs from the image's detected baseline is a real edit. Importing
        // an already-finished image therefore schedules no fast-charge work at all.
        val fastCharge = if (profile != null) fastChargeConfig.takeIf { it != fastChargeBaseline } else null
        val extraEntries = if (syncSiblingEntries) siblingEntryCandidates else emptyList()
        val request = PlanRequest(img, entry, hmbird, shutdown, refresh, panel, battery, fastCharge, profile, extraEntries)
        val previous = lastPlanRequest
        if (previous != null && previous.image === request.image && previous.entry == request.entry &&
            previous.hmbird == request.hmbird && previous.shutdown == request.shutdown &&
            previous.refresh == request.refresh && previous.panel == request.panel &&
            previous.battery == request.battery && previous.fastCharge == request.fastCharge &&
            previous.profile == request.profile && previous.extraEntries == request.extraEntries &&
            (planning || plan != null || planError != null)
        ) return
        planJob?.cancel()
        val version = ++planVersion
        invalidateSignedArtifacts()
        planError = null
        lastPlanRequest = request
        planning = true
        planJob = scope.launch {
            try {
                val p = withContext(Dispatchers.IO) {
                    val planContext = currentCoroutineContext()
                    Engine.buildPlan(
                        img, entry, hmbird, shutdown, refresh, panel, battery, fastCharge, profile, extraEntries,
                        checkCancelled = { planContext.ensureActive() },
                    )
                }
                if (version != planVersion || image !== img) return@launch
                plan = p
                changes = p.changes
                notes = p.notes
                planError = null
                planning = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (version == planVersion && image === img) {
                    plan = null
                    planError = e.message ?: e.javaClass.simpleName
                    planning = false
                    log("计划失败：${planError}")
                }
            }
        }
    }

    fun setHmbird(on: Boolean) { if (busy || hmbirdOn == on) return; hmbirdOn = on; schedulePlan() }
    fun updateShutdownTarget(v: Int) {
        if (busy) return
        val next = v.coerceIn(PowerEditor.SHUTDOWN_MIN_MV, PowerEditor.SHUTDOWN_MAX_MV)
        val nextTouched = next != shutdownBaseline
        if (shutdownTarget == next && shutdownTouched == nextTouched) return
        shutdownTarget = next
        shutdownTouched = nextTouched
        schedulePlan()
    }

    fun updateRefreshTarget(hz: Int) {
        if (busy || !(hz == 0 || hz in 120..175)) return
        val next = if (hz == 120) 0 else hz
        if (refreshTargetHz == next) return
        refreshTargetHz = next
        schedulePlan()
    }
    fun setFastChargeLevel(id: String, level: Int) {
        val ds = activeProfile?.dataset ?: return
        if (busy || !FastChargeEditor.isValidControlLevel(id, level, ds)) return
        val next = FastChargeEditor.withControlLevel(fastChargeConfig, fastChargeBaseline, id, level, ds)
        if (next == fastChargeConfig) return
        fastChargeConfig = next
        schedulePlan()
    }
    /** Synchronises every control in one purpose group to the same absolute level. */
    fun setFastChargeGroupLevel(groupId: String, level: Int) {
        val ds = activeProfile?.dataset ?: return
        if (busy || level !in 0..FastChargeEditor.MAX_LEVEL) return
        if (ds.groups.none { it.id == groupId }) return
        val next = FastChargeEditor.withGroupLevel(fastChargeConfig, fastChargeBaseline, groupId, level, ds)
        if (next == fastChargeConfig) return
        fastChargeConfig = next
        schedulePlan()
    }
    fun setFastChargeToggle(id: String, on: Boolean) {
        if (busy || !FastChargeEditor.isValidToggle(id, fastChargeDataset)) return
        val baseOn = fastChargeBaseline.toggles[id] == true
        val nextToggles = fastChargeConfig.toggles.toMutableMap()
        val nextRestore = fastChargeConfig.restoreToggles.toMutableSet()
        if (on) {
            nextToggles[id] = true
            nextRestore.remove(id)
        } else {
            nextToggles.remove(id)
            // Baseline already had it applied → turning OFF must rebuild factory data; a factory
            // baseline simply stays off (nothing to restore).
            if (baseOn) nextRestore.add(id) else nextRestore.remove(id)
        }
        val nextConfig = fastChargeConfig.copy(toggles = nextToggles, restoreToggles = nextRestore)
        if (nextConfig == fastChargeConfig) return
        fastChargeConfig = nextConfig
        schedulePlan()
    }
    /** Undo THIS session's fast-charge edits: back to the loaded image snapshot (not global zero). */
    fun resetFastCharge() {
        if (busy) return
        fastChargeConfig = fastChargeBaseline
        schedulePlan()
    }

    /** Explicit "write official factory values of this lineage's profile" action. */
    fun restoreOfficialFactoryFastCharge() {
        val profile = activeProfile ?: return
        if (busy || !fastChargeSupported) return
        val ds = profile.dataset
        fastChargeConfig = FastChargeConfig(
            values = ds.controls.associate { it.id to 0 },
            toggles = emptyMap(),
            restoreToggles = ds.toggles.map { it.id }.toSet(),
        )
        schedulePlan()
    }

    /** Manual lineage override (null returns to auto detection); re-reads image state under that profile. */
    fun selectLineageOverride(lineage: Lineage?) {
        if (busy || lineageOverride == lineage) return
        lineageOverride = lineage
        io { refreshEntry() }
    }

    fun selectEntry(idx: Int) {
        val img = image ?: return
        if (busy || idx !in img.image.entries.indices || idx == selectedEntry) return
        selectedEntry = idx
        autoTargetReason = "手动选择条目 #$idx"
        io { refreshEntry() }
    }

    fun updateSyncSiblingEntries(on: Boolean) {
        if (busy || syncSiblingEntries == on) return
        siblingSyncUserChoice = on
        schedulePlan()
    }

    // ---- Runtime display mode selector + refresh-rate test ----------------------------------
    private suspend fun reloadDisplayModes() {
        try {
            val dm = context.getSystemService(DisplayManager::class.java)
            val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
            val dm2 = context.resources.displayMetrics
            val cur = display.mode
            val fallbackW = if (cur.physicalWidth > 0) cur.physicalWidth else dm2.widthPixels
            val fallbackH = if (cur.physicalHeight > 0) cur.physicalHeight else dm2.heightPixels
            // dumpsys display carries the SurfaceFlinger mode id (sfModeId) that
            // `service call SurfaceFlinger 1035` needs; DisplayManager.Mode does not expose it.
            val dump = withContext(Dispatchers.IO) { Engine.su("dumpsys display", 25).text }
            val byDmId = LinkedHashMap<Int, DisplayModeOption>()
            val re = Regex("mMode=\\{id=(\\d+)[^}]*?sfModeId=(-?\\d+)[^}]*?width=(\\d+)[^}]*?height=(\\d+)[^}]*?fps=([\\d.]+)")
            for (m in re.findAll(dump)) {
                val dmId = m.groupValues[1].toIntOrNull() ?: continue
                val sfId = m.groupValues[2].toIntOrNull() ?: -1
                val w = m.groupValues[3].toIntOrNull() ?: continue
                val h = m.groupValues[4].toIntOrNull() ?: continue
                val fps = m.groupValues[5].toFloatOrNull() ?: continue
                byDmId[dmId] = DisplayModeOption(dmId, sfId, w, h, fps)
            }
            if (byDmId.isNotEmpty()) {
                displayModes = byDmId.values.sortedWith(compareBy({ it.width.toLong() * it.height }, { it.refreshRate }))
            } else {
                val seen = HashSet<Triple<Int, Int, Int>>()
                val modes = ArrayList<DisplayModeOption>()
                for (m in display.supportedModes) {
                    val w = if (m.physicalWidth > 0) m.physicalWidth else fallbackW
                    val h = if (m.physicalHeight > 0) m.physicalHeight else fallbackH
                    if (seen.add(Triple(w, h, Math.round(m.refreshRate * 100f)))) {
                        modes.add(DisplayModeOption(m.modeId, -1, w, h, m.refreshRate))
                    }
                }
                displayModes = modes.sortedWith(compareBy({ it.width.toLong() * it.height }, { it.refreshRate }))
            }
            val active = Regex("mActiveModeId=(\\d+)").find(dump)?.groupValues?.get(1)?.toIntOrNull()
            currentDisplayModeId = active ?: cur.modeId
        } catch (e: Exception) {
            displayMessage = "读取显示模式失败：${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun refreshDisplayModes() { scope.launch { reloadDisplayModes() } }

    suspend fun reloadDisplayModesNow() { reloadDisplayModes() }

    fun openDisplayModeDialog() {
        if (busy) return
        displayMessage = null
        displayModeDialogVisible = true
        scope.launch { reloadDisplayModes() }
    }

    fun dismissDisplayModeDialog() { displayModeDialogVisible = false }

    /**
     * 系统级切换：`service call SurfaceFlinger 1035 i32 <sfModeId>` 真正切换面板模式（分辨率+刷新率），
     * 再成对写 system 与 ColorOS 的 secure `oplus_customize_*` 刷新率键；命令经 root 执行。
     */
    fun applyDisplayMode(option: DisplayModeOption) {
        if (displayBusy) return
        displayBusy = true
        displayMessage = "正在切换系统显示…"
        scope.launch {
            val hz = String.format(Locale.US, "%.3f", option.refreshRate)
            val sb = StringBuilder()
            if (option.sfModeId >= 0) sb.append("service call SurfaceFlinger 1035 i32 ${option.sfModeId} >/dev/null 2>&1; ")
            sb.append("settings put system peak_refresh_rate $hz; settings put system min_refresh_rate $hz; ")
            sb.append("settings put secure oplus_customize_peak_refresh_rate $hz; settings put secure oplus_customize_min_refresh_rate $hz; ")
            sb.append("settings put secure oplus_customize_screen_refresh_rate 0; ")
            sb.append("cmd display set-user-preferred-display-mode ${option.width} ${option.height} $hz 2>/dev/null")
            val r = withContext(Dispatchers.IO) { Engine.su(sb.toString(), 30) }
            withContext(Dispatchers.IO) { runCatching { Thread.sleep(650) } }
            reloadDisplayModes()
            displayBusy = false
            val actual = displayModes.firstOrNull { it.modeId == currentDisplayModeId }
            val matches = actual != null && actual.width == option.width && actual.height == option.height &&
                Math.abs(actual.refreshRate - option.refreshRate) <= 0.1f
            appliedDisplayOption = if (matches) option else null
            when {
                !r.ok -> {
                    displayMessage = "切换失败：${r.err.trim().ifEmpty { r.text.trim() }.ifEmpty { "退出码 ${r.exit}" }}（需要 root）"
                    log("显示模式切换失败：${r.err.trim().take(160)}")
                }
                actual == null -> {
                    displayMessage = "系统仍在应用，暂未能确认实际显示模式"
                    log("显示模式命令已返回，但未能从 dumpsys display 确认当前模式")
                }
                matches -> {
                    displayMessage = "已切换：${actual.label}"
                    log("显示模式：SurfaceFlinger 1035 sf=${option.sfModeId} ${actual.label}")
                }
                else -> {
                    displayMessage = "系统未接受该显示模式，当前为 ${actual.label}"
                    log("显示模式未匹配目标：目标 ${option.label}，实际 ${actual.label}", isError = true)
                }
            }
        }
    }

    fun openRefreshTestDialog() {
        if (busy) return
        displayMessage = null
        refreshTestDialogVisible = true
        scope.launch { reloadDisplayModes() }
    }

    fun dismissRefreshTestDialog() { refreshTestDialogVisible = false }

    fun checkUpdate(force: Boolean = false) {
        if (updateState is UpdateUiState.Checking) return
        val now = System.currentTimeMillis()
        val last = updatePrefs.getLong(KEY_UPDATE_LAST_CHECK, 0L)
        if (!force && now - last < 24L * 60 * 60 * 1000) return
        updateState = UpdateUiState.Checking
        updateMessage = null
        scope.launch(Dispatchers.IO) {
            try {
                val release = UpdateChecker.latest(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                updatePrefs.edit().putLong(KEY_UPDATE_LAST_CHECK, System.currentTimeMillis()).apply()
                val ignored = updatePrefs.getString(KEY_UPDATE_IGNORED_TAG, null)
                updateState = when {
                    release == null -> {
                        if (force) updateMessage = "当前已是最新版本"
                        UpdateUiState.UpToDate(force)
                    }
                    release.tag == ignored -> UpdateUiState.UpToDate(force)
                    else -> UpdateUiState.Available(release)
                }
            } catch (e: Exception) {
                val msg = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                updateState = UpdateUiState.Error(msg)
                if (force) updateMessage = "检查更新失败：$msg"
            }
        }
    }

    fun dismissUpdate(tag: String) {
        updatePrefs.edit().putString(KEY_UPDATE_IGNORED_TAG, tag).apply()
        updateState = UpdateUiState.UpToDate(false)
        updateMessage = null
    }

    fun dismissUpdateDialog() {
        if (updateState !is UpdateUiState.Checking) updateState = UpdateUiState.Idle
        updateMessage = null
    }

    fun openChangelog() {
        changelogVisible = true
    }

    fun dismissChangelog() {
        changelogVisible = false
    }

    fun downloadUpdate(release: UpdateChecker.ReleaseInfo) {
        if (updateProgress != null) return
        updateProgress = 0
        updateMessage = null
        scope.launch(Dispatchers.IO) {
            try {
                // download() streams, verifies, caches, and exports the APK before returning.
                // Keep the same verified cache file for the FileProvider install intent so the
                // bytes offered to PackageInstaller are exactly the bytes that were checked.
                val target = UpdateChecker.download(context, release) { pct -> updateProgress = pct }
                pendingInstallUri = FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", target,
                )
                updateMessage = "已保存并校验，可点击安装"
            } catch (e: Exception) {
                updateMessage = "更新下载失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                updateProgress = null
            }
        }
    }

    // ---- Settings ---------------------------------------------------------------------------

    fun refreshCacheStats() {
        val request = ++cacheStatsRequest
        scope.launch {
            val snap = withContext(Dispatchers.IO) { CacheManager.snapshot(context.cacheDir, context.filesDir) }
            if (request == cacheStatsRequest) {
                cacheBytes = snap.bytes
                cacheFiles = snap.files
            }
        }
    }

    fun refreshSettingsInfo() {
        exportLocation = ExportStorage.load(context)
        exportLocationValid = ExportStorage.isAccessValid(context, exportLocation)
        refreshCacheStats()
    }

    /** Applies a persisted SAF tree chosen in the Settings page. */
    fun selectExportLocation(uri: Uri) {
        if (busy) return
        try {
            val location = ExportStorage.selectTree(context, uri)
            exportLocation = location
            exportLocationValid = true
            signedSavedResult = null
            resetWriteConfirmations()
            exportMessage = null
            exportMessageIsError = false
            val msg = "保存位置已设为：${location.displayLabel}"
            log(msg)
        } catch (e: Exception) {
            val msg = "设置保存位置失败：${e.message ?: e.javaClass.simpleName}"
            log(msg, isError = true)
        }
    }

    fun resetExportLocation() {
        if (busy) return
        try {
            val location = ExportStorage.resetToDefault(context)
            exportLocation = location
            exportLocationValid = true
            signedSavedResult = null
            resetWriteConfirmations()
            exportMessage = null
            exportMessageIsError = false
            val msg = "已恢复默认保存位置：Download"
            log(msg)
        } catch (e: Exception) {
            val msg = "恢复默认保存位置失败：${e.message ?: e.javaClass.simpleName}"
            log(msg, isError = true)
        }
    }

    /**
     * Clears previous unpack/repack/signing/session caches. The active in-memory session image is
     * kept so an in-process Activity recreation can still restore the current task.
     */
    fun clearCaches() {
        if (busy) return
        val cacheRequest = ++cacheStatsRequest
        io {
            try {
                val preserve = sessionToken?.let { File(File(context.cacheDir, "session"), "$it.img") }?.takeIf { it.isFile }
                val result = withContext(Dispatchers.IO) {
                    synchronized(sessionCacheLock) {
                        CacheManager.clear(context.cacheDir, context.filesDir, preserve)
                    }
                }
                if (cacheRequest == cacheStatsRequest) {
                    cacheBytes = result.remaining.bytes
                    cacheFiles = result.remaining.files
                }
                val suffix = if (preserve != null) "，当前会话镜像已保留" else ""
                val msg = "已清理缓存 ${CacheManager.formatBytes(result.freedBytes)}（${result.removedEntries} 项）$suffix"
                log(msg)
            } catch (e: Exception) {
                val msg = "清理缓存失败：${e.message ?: e.javaClass.simpleName}"
                log(msg, isError = true)
                throw e
            }
        }
    }

    /** Controls whether a verified flash first exports the untouched target slot image. */
    fun updateBackupBeforeFlash(enabled: Boolean) {
        if (busy) return
        backupBeforeFlash = enabled
        AppSettings.setBackupBeforeFlash(context, enabled)
        // The write confirmation text changes with this policy; require a fresh confirmation.
        resetWriteConfirmations()
        val msg = if (enabled) "已开启：刷入前保存原版镜像" else "已关闭：刷入时不自动保存原版镜像"
        log(msg)
    }

    private suspend fun signIfNeeded(): ByteArray {
        if (planning) throw IllegalStateException("修改计划仍在计算，请稍后")
        val version = planVersion
        signedImage?.let { return it }
        val p = plan ?: throw IllegalStateException("尚无可导出的改动")
        val img = image ?: throw IllegalStateException("未载入镜像")
        val (bytes, info, infoText) = withContext(Dispatchers.IO) {
            val inf = avbInfo ?: AvbSigner.readInfo(context, img.raw)
            val signed = AvbSigner.signPatched(context, inf, p.patchedDtbo)
            Triple(signed, inf, "AVB hash footer · ${inf.algorithm} · AOSP testkey · ${signed.size} 字节")
        }
        if (version != planVersion || plan !== p) throw IllegalStateException("修改设置已变化，请重新导出")
        avbInfo = info
        signedImage = bytes
        signedInfo = infoText
        signedSavedResult = null
        return bytes
    }

    /**
     * Every internally generated AVB-signed image lands in the configured DTBO save location.
     * Covers both the export button and the signing step that arms the in-app flash confirmation.
     * Reuses the same saved artifact while the signed bytes are still the current cached result.
     */
    private suspend fun ensureSignedImageSaved(): ExportStorage.ExportResult {
        val bytes = signIfNeeded()
        // The signed artifact is invalidated together with the plan, so an existing save result
        // is already tied to the current immutable bytes. Avoid another full-image SHA-256 scan.
        signedSavedResult?.let { return it }
        val res = withContext(Dispatchers.IO) {
            ExportStorage.save(context, SignedImageNaming.fileName(), bytes, exportLocation)
        }
        signedSavedResult = res
        return res
    }

    /**
     * Android 8/9 need WRITE_EXTERNAL_STORAGE for the public Download directory. On Android 10+
     * MediaStore.Downloads needs no permission, and a SAF tree carries its own grant.
     */
    private fun requireLegacyStoragePermission(action: () -> Unit): Boolean {
        if (!exportLocation.isDefault) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return false
        if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return false
        afterStoragePermission = action
        storagePermissionRequest++
        status = "需要存储权限才能写入 Download 文件夹"
        return true
    }

    fun onStoragePermissionResult(granted: Boolean) {
        val action = afterStoragePermission
        afterStoragePermission = null
        if (granted) {
            action?.invoke()
        } else {
            val msg = "未授予存储权限，操作已取消"
            exportMessage = msg
            exportMessageIsError = true
            resetWriteConfirmations(clearMessage = false)
            setFlashMessage(msg, isError = true)
            status = msg
            log(msg, isError = true)
        }
    }

    /** Common export pipeline: writes to the configured location and verifies SHA-256 on read-back. */
    private fun exportImage(label: String, produce: suspend () -> Pair<String, ByteArray>) {
        exportMessage = null
        exportMessageIsError = false
        io {
            val targetLabel = exportLocation.displayLabel
            status = "正在导出$label 到 $targetLabel…"
            try {
                val (requestedName, bytes) = produce()
                val res = withContext(Dispatchers.IO) { ExportStorage.save(context, requestedName, bytes, exportLocation) }
                val msg = "已导出$label → ${res.displayLocation}（${res.size} 字节）"
                exportMessage = msg
                status = msg
                log("已导出$label · ${res.displayLocation} · ${res.size} 字节 · SHA-256 回读一致（${res.sha256.take(16)}…）")
                refreshCacheStats()
            } catch (e: Exception) {
                exportMessage = "导出失败：${e.message ?: e.javaClass.simpleName}"
                exportMessageIsError = true
                throw e
            }
        }
    }

    fun exportOriginal() {
        if (busy) return
        val img = image ?: return
        if (requireLegacyStoragePermission { exportOriginal() }) return
        exportImage("原版 DTBO") { "dtbo_original_${img.sha256.take(8)}.img" to img.raw }
    }

    fun exportPatched() {
        if (busy || planning) return
        val version = planVersion
        val p = plan ?: return
        if (p.changes.isEmpty()) return
        if (requireLegacyStoragePermission { exportPatched() }) return
        exportMessage = null
        exportMessageIsError = false
        io {
            status = "正在生成重签镜像并保存到 ${exportLocation.displayLabel}…"
            try {
                if (version != planVersion || plan !== p) throw IllegalStateException("修改设置已变化，请重新导出")
                val res = ensureSignedImageSaved()
                val msg = "已导出修改版 DTBO（AVB 重签） → ${res.displayLocation}（${res.size} 字节）"
                exportMessage = msg
                status = msg
                log("已用 AOSP testkey 重签并保存修改版 · ${res.displayLocation} · ${res.size} 字节 · SHA ${res.sha256.take(16)}…")
                refreshCacheStats()
            } catch (e: Exception) {
                exportMessage = "导出失败：${e.message ?: e.javaClass.simpleName}"
                exportMessageIsError = true
                throw e
            }
        }
    }

    private fun flashGateError(): String? {
        if (!device.rootGranted) return "未取得 root 权限"
        if (!device.bootUnlocked) return "仅 orange + unlocked 允许刷入"
        if (activeSlot == null) return "无法识别当前槽位"
        return null
    }

    fun flash() {
        if (busy || planning) return
        if (flashSucceeded) { setFlashMessage("镜像已刷入成功，请先重启设备", isError = false); return }
        val img = image ?: return
        val p = plan ?: return
            val rawOnly = p.changes.isEmpty()
        val gate = flashGateError()
        if (gate != null) {
            setFlashMessage("刷入门禁：$gate", isError = true)
            log("刷入被拒绝：$gate", isError = true)
            return
        }
        val slot = activeSlot ?: return
        if (!flashConfirm) {
            if (requireLegacyStoragePermission { flash() }) return
            val version = planVersion
            val backupPolicy = backupBeforeFlash
            if (rawOnly) {
                // No tuning changes: the loaded DTBO is itself the payload. Flash it as-is; no
                // re-signing and no AVB requirement apply.
                val bytes = img.raw
                flashConfirm = true
                confirmedFlashVersion = version
                confirmedFlashSlot = slot
                confirmedFlashBackup = backupPolicy
                confirmedExternalSha = null
                confirmedExternalSlot = null
                confirmedExternalBackup = null
                externalConfirm = false
                lastFlashBackupPath = null
                val backupNote = if (backupPolicy) "刷入前保存原版镜像" else "刷入前不保存原版镜像"
                setFlashMessage("待刷入当前镜像原样 ${img.sourceName} · ${bytes.size} 字节 · SHA ${img.sha256.take(16)}…；目标当前槽 ${slot.uppercase()}；$backupNote。再次点击确认写入。")
                log("待刷入当前槽 ${slot.uppercase()}（dtbo_$slot） · 原样镜像 SHA ${img.sha256.take(16)}")
                status = "等待确认写入当前槽 ${slot.uppercase()}"
                return
            }
            io {
                status = "正在生成重签镜像并保存到 ${exportLocation.displayLabel}…"
                try {
                    val saved = ensureSignedImageSaved()
                    val bytes = signedImage ?: throw IllegalStateException("重签镜像未生成")
                    flashConfirm = true
                    confirmedFlashVersion = version
                    confirmedFlashSlot = slot
                    confirmedFlashBackup = backupPolicy
                    confirmedExternalSha = null
                    confirmedExternalSlot = null
                    confirmedExternalBackup = null
                    externalConfirm = false
                    lastFlashBackupPath = null
                    val backupNote = if (backupPolicy) "刷入前保存原版镜像" else "刷入前不保存原版镜像"
                    setFlashMessage("${signedInfo}；已保存 ${saved.displayLocation}；目标当前槽 ${slot.uppercase()}；$backupNote。再次点击确认写入。")
                    log("待刷入当前槽 ${slot.uppercase()}（dtbo_$slot） · SHA ${saved.sha256.take(16)} · 已保存 ${saved.displayLocation}")
                    status = "重签完成，已保存 ${saved.displayLocation}，等待确认写入当前槽 ${slot.uppercase()}"
                } catch (e: Exception) {
                    setFlashMessage("重签镜像生成或保存失败：${e.message ?: e.javaClass.simpleName}", isError = true)
                    throw e
                }
            }
        } else {
            val prepared = if (rawOnly) img.raw else signedImage
            if (confirmedFlashVersion != planVersion || confirmedFlashSlot != slot ||
                confirmedFlashBackup != backupBeforeFlash || prepared == null
            ) {
                resetWriteConfirmations()
                setFlashMessage("确认已失效，请重新确认当前槽位与当前改动", isError = true)
                return
            }
            if (backupBeforeFlash && requireLegacyStoragePermission { flash() }) return
            flashConfirm = false
            confirmedFlashVersion = -1L
            confirmedFlashSlot = null
            confirmedFlashBackup = null
            val bytesToFlash = prepared
            val backupPolicy = backupBeforeFlash
            io {
                status = "正在写入当前槽 ${slot.uppercase()}（dtbo_$slot）…"
                lastFlashBackupPath = null
                val res = withContext(Dispatchers.IO) {
                    flashSignedToPartition(context, bytesToFlash, slot, backupPolicy)
                }
                if (res.ok) {
                    flashSucceeded = true
                    lastFlashBackupPath = res.backupLocation
                    setFlashMessage("刷入成功：${res.message}", isError = false)
                    log("刷入成功当前槽 ${slot.uppercase()}（dtbo_$slot）：${res.message}")
                    status = "已写入当前槽 ${slot.uppercase()} 并回读校验，重启后生效"
                } else {
                    val reason = "刷入失败：${res.message}"
                    setFlashMessage(reason, isError = true)
                    log("刷入失败当前槽 ${slot.uppercase()}（dtbo_$slot）：${res.message}", isError = true)
                    status = reason
                }
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        val fromProvider = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        return fromProvider?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "selected.img"
    }

    /** Select any structurally valid DTBO image; AVB signature and partition size are not required. */
    fun pickFlashUri(uri: Uri) = io {
        resetWriteConfirmations()
        status = "正在读取所选 dtbo 镜像…"
        try {
            val name = withContext(Dispatchers.IO) { queryDisplayName(uri) }
            val bytes = withContext(Dispatchers.IO) { readUriBytes(uri) }
            val loaded = withContext(Dispatchers.IO) { Engine.loadFromBytes(name, bytes) }
            val sha = loaded.sha256
            val entries = loaded.image.entries.size
            externalFlash = ExternalFlash(name, bytes, sha, entries)
            status = "所选镜像已载入 · $name"
            log("外部刷入镜像已载入 · $name · ${bytes.size} 字节 · $entries 条目 · SHA ${sha.take(16)}…")
        } catch (e: Exception) {
            externalFlash = null
            setFlashMessage("所选镜像不可用：${e.message ?: e.javaClass.simpleName}", isError = true)
            throw e
        }
    }

    /** Stops using an externally selected image and returns the flash page to the loaded image. */
    fun clearExternalFlash() {
        if (busy) return
        externalFlash = null
        resetWriteConfirmations()
        status = "已切回当前载入镜像"
    }

    fun flashExternal() {
        if (busy) return
        if (flashSucceeded) { setFlashMessage("镜像已刷入成功，请先重启设备", isError = false); return }
        val ext = externalFlash ?: return
        val gate = flashGateError()
        if (gate != null) {
            setFlashMessage("刷入门禁：$gate", isError = true)
            log("刷入被拒绝：$gate", isError = true)
            return
        }
        val slot = activeSlot ?: return
        if (!externalConfirm) {
            externalConfirm = true
            flashConfirm = false
            confirmedFlashVersion = -1L
            confirmedFlashSlot = null
            confirmedFlashBackup = null
            confirmedExternalSha = ext.sha256
            confirmedExternalSlot = slot
            confirmedExternalBackup = backupBeforeFlash
            lastFlashBackupPath = null
            val backupNote = if (backupBeforeFlash) "刷入前保存原版镜像" else "刷入前不保存原版镜像"
            setFlashMessage("待刷入所选镜像 ${ext.name} · ${ext.bytes.size} 字节 · SHA ${ext.sha256.take(16)}…；目标当前槽 ${slot.uppercase()}；$backupNote。再次点击确认写入。")
            log("待刷入外部镜像 ${ext.name} · SHA ${ext.sha256.take(16)}")
            return
        }
        if (confirmedExternalSha != ext.sha256 || confirmedExternalSlot != slot ||
            confirmedExternalBackup != backupBeforeFlash || externalFlash !== ext
        ) {
            resetWriteConfirmations()
            setFlashMessage("确认已失效，请重新确认所选镜像与当前槽位", isError = true)
            return
        }
        if (backupBeforeFlash && requireLegacyStoragePermission { flashExternal() }) return
        externalConfirm = false
        confirmedExternalSha = null
        confirmedExternalSlot = null
        confirmedExternalBackup = null
        val bytes = ext.bytes
        val name = ext.name
        val backupPolicy = backupBeforeFlash
        io {
            status = "正在写入所选镜像到当前槽 ${slot.uppercase()}（dtbo_$slot）…"
            lastFlashBackupPath = null
            val res = withContext(Dispatchers.IO) {
                flashSignedToPartition(context, bytes, slot, backupPolicy)
            }
            if (res.ok) {
                externalFlash = null
                flashSucceeded = true
                lastFlashBackupPath = res.backupLocation
                setFlashMessage("刷入成功：${res.message}", isError = false)
                log("刷入成功所选镜像 $name 到当前槽 ${slot.uppercase()}（dtbo_$slot）：${res.message}")
                status = "已写入当前槽 ${slot.uppercase()} 并回读校验，重启后生效"
            } else {
                val reason = "刷入失败：${res.message}"
                setFlashMessage(reason, isError = true)
                log("刷入失败所选镜像 $name 到当前槽 ${slot.uppercase()}（dtbo_$slot）：${res.message}", isError = true)
                status = reason
            }
        }
    }

    /** Primary action after a verified write: reboot so the newly written dtbo becomes active. */
    fun rebootDevice() {
        if (busy || !flashSucceeded) return
        io {
            status = "正在重启设备…"
            val r = withContext(Dispatchers.IO) { Engine.su("reboot", 20) }
            if (r.ok) {
                setFlashMessage("已发出重启指令，设备即将重启…", isError = false)
                log("重启设备：已发出重启指令")
                status = "正在重启设备…"
            } else {
                val detail = r.err.trim().ifEmpty { r.text.trim() }.ifEmpty { "退出码 ${r.exit}，未返回错误输出" }
                val reason = "重启失败：$detail"
                setFlashMessage(reason, isError = true)
                log("重启设备失败：$detail", isError = true)
                status = reason
            }
        }
    }

    /**
     * Refreshes the real cloud state: LSPosed service (connection / version / scope), the remote
     * preference the hook reads, and one root probe for the cloud cache, processes and heartbeat.
     * Not polled; callers use the page-entry throttle or force=true after an action.
     */
    fun refreshCloudStatus(force: Boolean = false) {
        // A refresh already in flight will publish a fresh snapshot, so an ordinary (non-forced)
        // request during it is satisfied by that result. Only a forced request queues a re-run,
        // which avoids re-probing right after every page-entry/normal refresh.
        if (cloudStatusBusy) { if (force) cloudRefreshQueued = true; return }
        if (!force && cloudStatusAt != 0L && System.currentTimeMillis() - cloudStatusAt < CLOUD_STATUS_TTL_MS) return
        cloudStatusBusy = true
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) { LsposedBridge.query() }
                cloudService = info
                cloudServiceChecked = true
                if (info != null) {
                    val remote = withContext(Dispatchers.IO) { LsposedBridge.readFakePrjname() }
                    if (remote != null) {
                        val v = CloudCode.sanitize(remote)
                        if (v != fakePrjname) {
                            fakePrjname = v
                            cloudPrefs.edit().putString(CloudControl.KEY_PRJ, v).apply()
                        }
                    } else {
                        // The old build wrote the module's own SharedPreferences, which is not the
                        // store getRemotePreferences() reads in libxposed API 101. Push the saved
                        // selection once the framework service is connected so it takes effect.
                        withContext(Dispatchers.IO) { LsposedBridge.writeFakePrjname(fakePrjname) }
                    }
                }
                if (info != null && !cloudSelectionTouched) {
                    // Keep the draft in sync with the real applied code until the user picks something.
                    cloudSelectedPrjname = fakePrjname
                }
                val probe = withContext(Dispatchers.IO) { CloudProbe.probe(context, device.rootGranted) }
                cloudProbe = probe
                cloudStatusAt = System.currentTimeMillis()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("云控状态检测失败：${e.message ?: e.javaClass.simpleName}", isError = true)
            } finally {
                cloudStatusBusy = false
                if (cloudRefreshQueued) {
                    cloudRefreshQueued = false
                    refreshCloudStatus(force = true)
                }
            }
        }
    }

    /**
     * The single automatic cloud probe allowed per app session. Page entry, tab switches and
     * resume funnel here, so after the first probe they no longer touch the root probe and
     * reopening the cloud page does not re-detect. The manual refresh button and an applied reset
     * still force a fresh read through [refreshCloudStatus].
     */
    fun refreshCloudStatusOnce() {
        if (cloudAutoProbed) return
        cloudAutoProbed = true
        refreshCloudStatus(force = true)
    }

    /** Selects a preset on the page; nothing is written until applyCloudReset() is tapped. */
    fun selectFakePrjname(value: String) {
        val v = value.trim()
        if (!CloudCode.isValid(v)) { cloudMessage = "机型代码需为 5–6 位数字"; return }
        cloudSelectedPrjname = v
        cloudSelectionTouched = true
        cloudMessage = if (v == fakePrjname) "已选择机型代码 $v" else "已选择机型代码 $v，点击下方按钮应用"
    }

    /** One tap: persist the selected model code, clear com.oplus.cosa data, then write modified model cache. */
    fun applyCloudReset() {
        if (busy) return
        val code = cloudSelectedPrjname.trim()
        if (!CloudCode.isValid(code)) { cloudMessage = "机型代码需为 5–6 位数字"; return }
        fakePrjname = code
        cloudSelectedPrjname = code
        cloudSelectionTouched = false
        cloudPrefs.edit().putString(CloudControl.KEY_PRJ, code).apply()
        io {
            status = "正在写入机型并重置云控…"
            val remoteOk = withContext(Dispatchers.IO) { LsposedBridge.writeFakePrjname(code) }
            val res = withContext(Dispatchers.IO) { CloudReset.apply(context.applicationContext, code) }
            cloudMessage = if (res.ok && !remoteOk)
                "${res.message}；LSPosed 未连接，Hook 配置未写入（仅写入云控缓存）" else res.message
            log("云控重置：${res.message}")
            status = "就绪"
            refreshCloudStatus(force = true)
        }
    }

    private companion object {
        const val KEY_BUNDLE_TOKEN = "dtbo_session_token"
        const val KEY_BUNDLE_SHA = "dtbo_session_sha"
        const val KEY_BUNDLE_SOURCE = "dtbo_session_source"
        const val KEY_BUNDLE_ENTRY = "dtbo_session_entry"
        const val KEY_BUNDLE_REASON = "dtbo_session_reason"
        const val KEY_BUNDLE_HMBIRD = "dtbo_session_hmbird"
        const val KEY_BUNDLE_SHUTDOWN = "dtbo_session_shutdown"
        const val KEY_BUNDLE_SHUTDOWN_TOUCHED = "dtbo_session_shutdown_touched"
        const val KEY_BUNDLE_REFRESH = "dtbo_session_refresh"
        const val KEY_BUNDLE_FAST_VALUES = "dtbo_session_fast_values"
        const val KEY_BUNDLE_FAST_TOGGLES = "dtbo_session_fast_toggles"
        const val KEY_BUNDLE_FAST_RESTORE = "dtbo_session_fast_restore"
        const val KEY_BUNDLE_LINEAGE_OVERRIDE = "dtbo_session_lineage_override"
        const val KEY_BUNDLE_SYNC_SIBLINGS = "dtbo_session_sync_siblings"
        const val KEY_BUNDLE_SYNC_SIBLINGS_CHOICE = "dtbo_session_sync_siblings_choice"
        const val KEY_UPDATE_LAST_CHECK = "update_last_check_ms"
        const val KEY_UPDATE_IGNORED_TAG = "update_ignored_tag"
        const val KEY_BUNDLE_TAB = "dtbo_session_tab"
        const val KEY_BUNDLE_SCROLL = "dtbo_session_scroll_"
        const val PAGE_COUNT = 5
        const val MAX_IMAGE_BYTES = 64L * 1024 * 1024
        const val CLOUD_STATUS_TTL_MS = 3000L
    }
}
