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
        val out = ArrayList<Pair<String, FdtNode>>()
        // Without a resolved `soc` fixup there is no evidence that a role-anchor fragment targets
        // &soc. Refuse instead of guessing from a node name; a wrong target would be a silent
        // firmware modification. Images that need this path must retain __fixups__:soc.
        if (soc.isEmpty()) return out
        for (frag in blob.root.children) {
            if (!frag.name.startsWith("fragment@")) continue
            val overlay = frag.child("__overlay__") ?: continue
            val names = overlay.children.map { it.name }.toSet()
            val byRole = names.any { it in LEGACY_ANCHORS } || names.any { it in NEW_ANCHORS }
            if (!byRole) continue
            if (frag.name !in soc) continue
            out.add(frag.name to overlay)
        }
        return out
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
data class ProfileOverlayResult(
    val inserted: List<String>, val unresolved: List<String>,
)

object PowerEditor {
    const val SHUTDOWN_MIN_MV = 2800
    const val SHUTDOWN_MAX_MV = 3060
    val SHUTDOWN_PROPS = listOf("oplus_spec,vbat_uv_thr_mv", "oplus_spec,vbat_charging_uv_thr_mv", "oplus,chg_shutdown_max_mv")
    private val DEEP_DISCHARGE_UV_PROPS = setOf("deep_spec,uv_thr")
    private val PROFILE_PARENTS = setOf("oplus,wired", "oplus,comm", "oplus,ufcs_charge", "oplus,pps_charge", "oplus,mms_gauge")

    private fun findNode(root: FdtNode, path: String): FdtNode? {
        var n = root
        for (part in path.split('/')) {
            if (part.isEmpty()) continue
            n = n.child(part) ?: return null
        }
        return n
    }

    private fun copyProfile(src: FdtNode, skipProps: Set<String>): FdtNode {
        val dst = FdtNode(src.name)
        for (p in src.props) if (p.name !in skipProps) dst.props.add(FdtProperty(p.name, p.value.copyOf()))
        for (c in src.children) dst.children.add(copyProfile(c, emptySet()))
        return dst
    }

    private fun localFixupProps(template: FdtBlob, path: String, profile: String): Set<String> {
        var n = template.root.child("__local_fixups__") ?: return emptySet()
        for (part in path.split('/')) {
            if (part.isEmpty()) continue
            n = n.child(part) ?: return emptySet()
        }
        return n.child(profile)?.props?.map { it.name }?.toSet() ?: emptySet()
    }

    /**
     * A DTBO entry can be authored for one battery profile while the running gauge reports another.
     * Profile-specific properties in the missing overlay child then keep the base DTB's original
     * values, even though parent/default properties in the entry were edited. Before changing the
     * shutdown threshold, add a complete runtime-profile override cloned from a sibling entry that
     * ships that exact profile. Phandle properties listed in __local_fixups__ are omitted: they
     * would need relocation entries in the destination overlay, and the base node's already-relocated
     * value stays in effect.
     */
    fun ensureRuntimeProfile(
        blob: FdtBlob, batteryType: String?, templates: List<FdtBlob>, parents: Set<String>,
        changes: MutableList<Change>,
    ): ProfileOverlayResult {
        val profile = batteryType?.trim().orEmpty()
        if (profile.isEmpty() || !Regex("^[A-Za-z0-9_,.+-]+$").matches(profile)) return ProfileOverlayResult(emptyList(), emptyList())
        val inserted = ArrayList<String>()
        val unresolved = ArrayList<String>()
        for ((path, node) in blob.root.walk()) {
            if (node.name !in PROFILE_PARENTS || node.name !in parents) continue
            if (node.children.none { it.name.startsWith("silicon_p_") }) continue
            if (node.child(profile) != null) continue
            var done = false
            for (template in templates) {
                val parent = findNode(template.root, path) ?: continue
                val source = parent.child(profile) ?: continue
                val skip = localFixupProps(template, path, profile)
                val clone = copyProfile(source, skip)
                if (clone.props.isEmpty()) continue
                node.children.add(clone)
                changes.add(Change("运行时配置", "$path/$profile", "profile override", "(条目未包含)", "补齐 ${clone.props.size} 项属性"))
                inserted.add(path)
                done = true
                break
            }
            if (!done) unresolved.add(path)
        }
        return ProfileOverlayResult(inserted, unresolved)
    }

    fun thresholds(blob: FdtBlob): List<NamedU32> =
        blob.root.walk().flatMap { (path, node) ->
            node.props.filter { it.name in SHUTDOWN_PROPS && it.value.size == 4 }
                .map { NamedU32(path, it.name, it.value.beU32()) }
        }.toList()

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
    fun setShutdownVoltage(blob: FdtBlob, targetMv: Int, changes: MutableList<Change>, batteryType: String? = null): Int {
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

data class PanelTiming(val timing: String, val fps: Long, val clockRate: String, val cellIndex: Long?)
data class PanelInfo(val name: String, val path: String, val timings: List<PanelTiming>, val dynClk: Boolean)

object DisplayInspector {
    fun panels(blob: FdtBlob): List<PanelInfo> {
        val out = ArrayList<PanelInfo>()
        for ((path, node) in blob.root.walk()) {
            val container = node.child("qcom,mdss-dsi-display-timings") ?: continue
            val timings = ArrayList<PanelTiming>()
            for (t in container.children) {
                val f = t.prop("qcom,mdss-dsi-panel-framerate") ?: continue
                val clock = t.prop("qcom,mdss-dsi-panel-clockrate")
                val clockStr = when {
                    clock == null -> "-"
                    clock.value.size == 4 -> "0x${clock.value.beU32().toString(16)}"
                    else -> clock.value.decodeToString().trimEnd('\u0000')
                }
                timings.add(PanelTiming(t.name, f.value.beU32(), clockStr, t.prop("cell-index")?.value?.takeIf { it.size == 4 }?.beU32()))
            }
            out.add(PanelInfo(node.name, path, timings, node.prop("qcom,dsi-dyn-clk-enable") != null))
        }
        return out
    }
}
