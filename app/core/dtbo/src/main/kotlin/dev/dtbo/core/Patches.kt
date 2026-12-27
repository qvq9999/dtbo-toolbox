package dev.dtbo.core

/** One human-readable, reviewable modification made to a DTB. */
data class Change(
    val module: String,
    val path: String,
    val property: String,
    val oldValue: String,
    val newValue: String,
)

// ---------------------------------------------------------------------------------------------
// HMBird (风驰) node insertion
// ---------------------------------------------------------------------------------------------

data class HmbirdScan(
    val targetFragments: List<String>,
    val anchorRoles: List<String>,
    val alreadyPresent: Boolean,
    val applied: Boolean,
    val message: String,
)

object HmbirdPatcher {
    private val LEGACY_ANCHORS = listOf("reboot_reason", "pmic-pon-log", "regulator-ocp-notifier")
    private val NEW_ANCHORS = listOf("oplus-pmic-monitor-log", "oplus-ocp-state-log")

    /** Fragments whose `target` is resolved to the `soc` label through __fixups__. */
    fun socTargets(root: FdtNode): Set<String> {
        val fixups = root.child("__fixups__") ?: return emptySet()
        val resolved = HashSet<String>()
        for (p in fixups.props) {
            val v = p.value.decodeToString()
            if (p.name != "soc") continue
            for (entry in v.split('\u0000')) {
                val m = Regex("^/(fragment@[^/:]+):target:0$").find(entry.trim()) ?: continue
                resolved.add(m.groupValues[1])
            }
        }
        return resolved
    }

    private fun candidates(blob: FdtBlob): List<Pair<String, FdtNode>> {
        val soc = socTargets(blob.root)
        val legacyOut = ArrayList<Pair<String, FdtNode>>()
        val newOut = ArrayList<Pair<String, FdtNode>>()
        // Without a resolved `soc` fixup there is no evidence that a role-anchor fragment targets
        // &soc. Refuse instead of guessing from a node name; a wrong target would be a silent
        // firmware modification. Images that need this path must retain __fixups__:soc.
        if (soc.isEmpty()) return legacyOut
        for (frag in blob.root.children) {
            if (!frag.name.startsWith("fragment@")) continue
            val overlay = frag.child("__overlay__") ?: continue
            if (frag.name !in soc) continue
            val names = overlay.children.map { it.name }.toSet()
            if (names.any { it in LEGACY_ANCHORS }) legacyOut.add(frag.name to overlay)
            else if (names.any { it in NEW_ANCHORS }) newOut.add(frag.name to overlay)
        }
        // Match the factory third-party convention: insert once in the legacy reboot_reason/PMIC
        // fragment rather than duplicating oplus,hmbird into multiple &soc overlays. Fall back to
        // new-style anchors only when no legacy fragment exists.
        return if (legacyOut.isNotEmpty()) legacyOut else newOut
    }

    fun scan(blob: FdtBlob): HmbirdScan {
        val cand = candidates(blob)
        val roles = cand.flatMap { (_, ov) -> ov.children.map { it.name }.filter { it in LEGACY_ANCHORS || it in NEW_ANCHORS } }.distinct()
        val already = cand.any { it.second.child("oplus,hmbird") != null }
        return when {
            cand.isEmpty() -> HmbirdScan(emptyList(), emptyList(), false, false, "未找到目标为 &soc 且含 OPLUS PMIC/重启原因锚点的 overlay；该固件布局未适配")
            already -> HmbirdScan(cand.map { it.first }, roles, true, false, "已存在 oplus,hmbird 节点，无需重复插入")
            else -> HmbirdScan(cand.map { it.first }, roles, false, false, "就绪：将向 ${cand.joinToString { it.first }} 的 __overlay__ 插入 oplus,hmbird/version_type/type")
        }
    }

    /** Mutates [blob] in place. Returns the applied scan with changes. */
    fun apply(blob: FdtBlob, changes: MutableList<Change>): HmbirdScan {
        val s = scan(blob)
        if (s.targetFragments.isEmpty() || s.alreadyPresent) return s
        for (fragName in s.targetFragments) {
            val frag = blob.root.child(fragName) ?: continue
            val ov = frag.child("__overlay__") ?: continue
            val h = FdtNode("oplus,hmbird")
            val vt = FdtNode("version_type")
            vt.props.add(FdtProperty("type", "HMBIRD_OGKI".encodeToByteArray() + 0))
            h.children.add(vt)
            ov.children.add(0, h)
            changes.add(Change("风驰", "/$fragName/__overlay__/oplus,hmbird", "version_type/type", "(无)", "HMBIRD_OGKI"))
        }
        return s.copy(applied = true, message = "已插入 oplus,hmbird（HMBIRD_OGKI）到 ${s.targetFragments.joinToString()}")
    }
}

// ---------------------------------------------------------------------------------------------
// Shutdown threshold
// ---------------------------------------------------------------------------------------------

data class NamedU32(val path: String, val name: String, val value: Long)

object PowerEditor {
    const val SHUTDOWN_MIN_MV = 2800
    const val SHUTDOWN_MAX_MV = 3060
    const val PRODUCT_TARGET_MV = 2800
    val SHUTDOWN_PROPS = listOf("oplus_spec,vbat_uv_thr_mv", "oplus_spec,vbat_charging_uv_thr_mv", "oplus,chg_shutdown_max_mv")
    private val DEEP_DISCHARGE_UV_PROPS = setOf("deep_spec,uv_thr")

    fun thresholds(blob: FdtBlob): List<NamedU32> =
        blob.root.walk().flatMap { (path, node) ->
            node.props.filter { it.name in SHUTDOWN_PROPS && it.value.size == 4 }
                .map { NamedU32(path, it.name, it.value.beU32()) }
        }.toList()

    /** The loaded image's own shutdown UV threshold (default charger node) — the slider baseline. */
    fun currentShutdownMv(blob: FdtBlob): Int? = blob.root.nodes().firstNotNullOfOrNull { node ->
        node.props.firstOrNull { it.name == "oplus_spec,vbat_uv_thr_mv" && it.value.size == 4 }?.value?.beU32()?.toInt()
    }

    /**
     * Set the shutdown floor to [targetMv] (2800..3060 mV) in either direction: uv and
     * chg_shutdown_max become target, charging uv becomes target - 100 mV, and the deep-discharge
     * protection threshold follows target. Absolute targets make a previous change reversible.
     *
     * When [batteryType] is known, the finished c17 image's scope is honoured: system shutdown
     * properties are written on the default charger nodes and on that runtime battery profile
     * only (unused `silicon_p_*` siblings stay factory), while `deep_spec,uv_thr` is written only
     * inside the runtime profile node. Without a runtime battery type the legacy all-node walk is
     * kept as a fallback.
     */
    @JvmOverloads
    fun setShutdownVoltage(
        blob: FdtBlob, targetMv: Int, changes: MutableList<Change>, batteryType: String? = null,
        restrictUnknownBatteryToDefault: Boolean = false,
    ): Int {
        require(targetMv in SHUTDOWN_MIN_MV..SHUTDOWN_MAX_MV) {
            "关机阈值越界：$targetMv mV（允许 $SHUTDOWN_MIN_MV..$SHUTDOWN_MAX_MV mV）"
        }
        val runtime = batteryType?.trim()?.takeIf { it.isNotEmpty() }
        var n = 0
        for ((path, node) in blob.root.walk()) {
            val isRuntimeProfile = runtime != null && node.name == runtime
            val isOtherProfile = runtime != null && node.name.startsWith("silicon_p_") && !isRuntimeProfile
            for (p in node.props) {
                val isShutdown = p.name in SHUTDOWN_PROPS
                val isDeep = p.name in DEEP_DISCHARGE_UV_PROPS
                if (!isShutdown && !isDeep) continue
                if (runtime == null && restrictUnknownBatteryToDefault) {
                    // Without runtime battery type, avoid touching battery-profile deep_uv or sibling
                    // profile charger nodes; limit to default charger nodes (non silicon_p_*).
                    if (isDeep || node.name.startsWith("silicon_p_")) continue
                }
                if (runtime != null) {
                    if (isDeep && !isRuntimeProfile) continue
                    if (isShutdown && isOtherProfile) continue
                }
                if (p.value.size != 4) continue
                val old = p.value.beU32()
                val want = if (p.name == "oplus_spec,vbat_charging_uv_thr_mv") (targetMv - 100).toLong() else targetMv.toLong()
                if (want == old) continue
                p.value = u32Bytes(want)
                changes.add(Change("关机阈值", path, p.name, "$old mV", "$want mV"))
                n++
            }
        }
        return n
    }
}

// ---------------------------------------------------------------------------------------------
// Display panels / refresh rate report (read only)
// ---------------------------------------------------------------------------------------------

data class PanelTiming(val timing: String, val fps: Long, val cellIndex: Long?)
data class PanelInfo(val name: String, val path: String, val timings: List<PanelTiming>, val dynClk: Boolean)

object DisplayInspector {
    fun panels(blob: FdtBlob): List<PanelInfo> {
        val out = ArrayList<PanelInfo>()
        for ((path, node) in blob.root.walk()) {
            val container = node.child("qcom,mdss-dsi-display-timings") ?: continue
            val timings = ArrayList<PanelTiming>()
            for (t in container.children) {
                val f = t.prop("qcom,mdss-dsi-panel-framerate") ?: continue
                timings.add(PanelTiming(t.name, f.value.beU32(), t.prop("cell-index")?.value?.takeIf { it.size == 4 }?.beU32()))
            }
            out.add(PanelInfo(node.name, path, timings, node.prop("qcom,dsi-dyn-clk-enable") != null))
        }
        return out
    }
}
