package dev.dtbo.core

import java.util.Base64
import java.util.Locale

/** Generated-data schema (values populated in generated ReplicaProductData.kt). */
data class ReplicaControl(
    val id: String,
    val tab: String,
    val label: String,
    val baseAnchor: Long,
    val targetAnchor: Long,
    val unit: Int,
    val showAnchor: Boolean,
    /** Where the anchor value lives in the overlay, so the current image state can be read back. */
    val anchorPath: String,
    val anchorName: String,
    val anchorCell: Int,
)

data class ReplicaToggle(val id: String, val tab: String, val label: String)

data class ReplicaPropEdit(
    val frag: String,
    val label: String,
    val path: String,
    val name: String,
    /** Original c17 baseline value: level 0 and the lower end of every interpolation. */
    val baseB64: String,
    val targetB64: String,
    val stride: Int,
    val owner: String,
)

enum class ReplicaOpType { REMOVE_FRAGMENT, REMOVE_NODE, ADD_NODE, ADD_PROP, REPLACE_PROP, REMOVE_PROP }

/** One property of an embedded factory node, value kept as Base64 bytes (order preserved). */
data class ReplicaStockProp(val name: String, val valueB64: String)

/** An embedded factory node subtree. Used to rebuild removed nodes/fragments byte-exactly. */
data class ReplicaStockNode(val name: String, val props: List<ReplicaStockProp>, val children: List<ReplicaStockNode>)

/** A pruned metadata property to re-insert at its original position (index within its parent). */
data class ReplicaMetaProp(val index: Int, val name: String, val valueB64: String)

/**
 * Factory-restore recipe for a structural removal, captured from the original c17 image.
 * Only REMOVE_* ops carry one; ADD_* ops are reverted by simply removing what they added.
 *
 * [index] is the original insertion position (child list, property list or root fragment list).
 * [anchor] is (a) a surviving sibling node name for REMOVE_NODE, (b) a surviving property name
 * on the same node for REMOVE_PROP, or (c) the comma-joined target labels of the fragment that
 * preceded a removed fragment (for REMOVE_FRAGMENT). It locates the parent without relying on
 * fragment numbering, which shifts when a fragment is removed.
 */
data class ReplicaStructRestore(
    val index: Int,
    val anchor: String,
    val propB64: String? = null,
    val node: ReplicaStockNode? = null,
    val fixups: List<ReplicaMetaProp> = emptyList(),
    val symbols: List<ReplicaMetaProp> = emptyList(),
    val localFixupIndex: Int = -1,
    val localFixup: ReplicaStockNode? = null,
)

data class ReplicaStructOp(
    val type: ReplicaOpType,
    val frag: String,
    val label: String,
    val path: String,
    val name: String,
    val valueB64: String,
    val owner: String,
    val restore: ReplicaStructRestore? = null,
)

data class DisplayTimingEndpoint(
    val targetName: String,
    val sourceName: String,
    val fps: Int,
    val overrides: List<Pair<String, String>>,
    val removed: List<String>,
)

/**
 * User-adjustable fast-charge configuration: all 50 generated controls remain individually
 * adjustable with 4 absolute levels each (0 = original c17 baseline, 3 = product endpoint),
 * plus 5 independent structural switches. A key absent from [values] keeps the loaded image's
 * detected state; an explicit 0 reverts that control to the original baseline (used when a
 * finished image is edited back down from its endpoint).
 */
data class FastChargeConfig(
    val values: Map<String, Int> = emptyMap(),
    val toggles: Map<String, Boolean> = emptyMap(),
    /**
     * Structural switches that the loaded baseline already had applied but the user now wants
     * turned back to factory. Kept separate from [toggles] so an "already applied" baseline does
     * not read as a user edit while an explicit OFF does.
     */
    val restoreToggles: Set<String> = emptySet(),
) {
    val isTouched: Boolean get() = values.isNotEmpty() || toggles.values.any { it } || restoreToggles.isNotEmpty()

    companion object {
        /** Every control at maximum level and every structural switch on = full endpoint replica. */
        fun maxed(): FastChargeConfig = FastChargeEditor.maxed()
    }
}

/**
 * One self-contained set of sliders, groups and structural switches for a specific system lineage.
 * Level 0 = THIS lineage's official factory bytes (`baseB64`), level 3 = THIS lineage's product
 * endpoint bytes (`targetB64`). Never share c17 datasets with another lineage's image.
 */
data class FastChargeDataset(
    val controls: List<ReplicaControl>,
    val toggles: List<ReplicaToggle>,
    val groups: List<FastChargeEditor.FastChargeGroup>,
    val propEdits: List<ReplicaPropEdit>,
    val structOps: List<ReplicaStructOp>,
) {
    val propEditsByOwner: Map<String, List<ReplicaPropEdit>> = propEdits.groupBy { it.owner }
    val structOpsByOwner: Map<String, List<ReplicaStructOp>> = structOps.groupBy { it.owner }
    init {
        val controlIds = controls.map { it.id }.toSet()
        val toggleIds = toggles.map { it.id }.toSet()
        require(controlIds.size == controls.size) { "控件 id 重复" }
        require(toggleIds.size == toggles.size) { "开关 id 重复" }
        require(propEdits.all { it.owner in controlIds }) { "存在未归组快充属性" }
        require(structOps.all { it.owner in toggleIds }) { "存在未归组配套结构项" }
        require(groups.map { it.id }.toSet().size == groups.size) { "快充分组 id 重复" }
        val grouped = groups.flatMap { it.controlIds }
        require(grouped.size == controls.size && grouped.toSet() == controlIds) { "快充分组必须恰好覆盖全部控件" }
        require(groups.all { it.controlIds.size >= 2 }) { "快充分组至少包含两项" }
        for (g in groups) for (id in g.controlIds) {
            val c = controls.first { it.id == id }
            require(c.tab == g.tab) { "$id 分组 tab 不一致" }
        }
    }
}

/**
 * Product-aligned custom charging/power endpoint editor.
 *
 * Ownership is disjoint: shutdown UV properties are owned solely by [PowerEditor.setShutdownVoltage],
 * and display timing nodes are owned by [DisplayEditor.overclock]. Every control writes only its
 * own non-overlapping property set or structural op set, so at all-max the union reproduces the
 * reference entry's non-phandle overlay content while intermediate values stay inside factory→endpoint.
 */
object FastChargeEditor {
    const val LEVEL_COUNT = 4
    const val MAX_LEVEL = LEVEL_COUNT - 1

    /** Purpose-based section inside one fast-charge tab. A group level syncs every member control. */
    data class FastChargeGroup(
        val id: String,
        val tab: String,
        val title: String,
        val hint: String,
        val controlIds: List<String>,
    )

    val c17Dataset: FastChargeDataset by lazy {
        FastChargeDataset(
            controls = ReplicaProductData.controls,
            toggles = ReplicaProductData.toggles,
            groups = groups,
            propEdits = ReplicaProductData.propEdits,
            structOps = ReplicaProductData.structOps,
        )
    }

    fun maxed(ds: FastChargeDataset = c17Dataset): FastChargeConfig = FastChargeConfig(
        values = ds.controls.associate { it.id to MAX_LEVEL },
        toggles = ds.toggles.associate { it.id to true },
    )

    val controls: List<ReplicaControl> get() = c17Dataset.controls
    val toggles: List<ReplicaToggle> get() = c17Dataset.toggles
    val tabs: List<Pair<String, String>> = listOf("wired" to "有线", "ufcs" to "UFCS", "pps" to "PPS", "battery" to "电池")

    /**
     * 50 controls organised by purpose into 15 groups (no control is dropped or duplicated).
     * The groups only drive the UI / bulk level selection; every member keeps its own slider and
     * its own generated property set, so the all-max endpoint stays byte-for-byte the same.
     */
    val groups: List<FastChargeGroup> = listOf(
        FastChargeGroup("wired_current", "wired", "充电电流与功率", "峰值电流 / 输入限流 / 输入功率", listOf(
            "w_fcc", "w_led_fcc", "w_pd_icl", "w_nonstd", "w_input_power",
        )),
        FastChargeGroup("wired_cool", "wired", "温升降档", "PD/QC 与 VOOC 的降档电流、电压", listOf(
            "w_cool_pd_curr", "w_cool_pd_vol", "w_cool_vooc_curr",
        )),
        FastChargeGroup("wired_voltage", "wired", "满充与截止电压", "满充电压 / FFC / 快压下降", listOf(
            "w_fv", "w_ffc_volt", "w_pre_ffc", "w_fast_drop",
        )),
        FastChargeGroup("wired_protect", "wired", "温度与端口保护", "FFC 温度上限 / VBUS 过压、欠压", listOf(
            "w_ffc_temp", "w_vbus_ov", "w_vbus_uv",
        )),
        FastChargeGroup("wired_misc", "wired", "协议策略与电量显示", "VOOC 策略参数 / 预留与隐藏电量", listOf(
            "w_vooc_strategy", "w_arrays_misc",
        )),
        FastChargeGroup("ufcs_current", "ufcs", "充电电流与高电流策略", "电流上限 / 输入电流 / 高电流策略数组", listOf(
            "auto_ufcs_1_14600", "auto_ufcs_1_15000", "u_high_curr_arr",
        )),
        FastChargeGroup("ufcs_voltage", "ufcs", "满充电压", "低温 / 常温满充与三方电压", listOf(
            "auto_ufcs_2_4600", "auto_ufcs_2_4610",
        )),
        FastChargeGroup("ufcs_limits", "ufcs", "温控与电量边界", "高电量 SOC / 电池高温 / SOC、温度区间", listOf(
            "auto_ufcs_4_99", "u_batt_temp_arr", "u_soc_bound", "u_temp_bound",
        )),
        FastChargeGroup("ufcs_strategy", "ufcs", "策略曲线与协议能力", "策略曲线组 / 核心能力 / 协议列表", listOf(
            "ufcs_curves", "u_core_arr", "ufcs_residual_arrays",
        )),
        FastChargeGroup("pps_current", "pps", "充电电流与高电流策略", "电流上限 / 高电流策略数组", listOf(
            "auto_pps_1_6500", "p_high_curr_arr",
        )),
        FastChargeGroup("pps_voltage", "pps", "满充电压", "低温 / 常温满充与硬件满充电压", listOf(
            "auto_pps_2_4600", "auto_pps_2_4610",
        )),
        FastChargeGroup("pps_limits", "pps", "温控与电量边界", "电池高温 / 温度、SOC 区间", listOf(
            "p_batt_temp_arr", "p_temp_bound", "p_soc_bound",
        )),
        FastChargeGroup("pps_strategy", "pps", "策略曲线与超时", "策略曲线组 / PPS 超时参数", listOf(
            "pps_curves", "auto_pps_6_17208",
        )),
        FastChargeGroup("battery_deep", "battery", "深放电保护", "电流上限 / 限流比例 / 电压策略", listOf(
            "auto_battery_1_13700", "auto_battery_1_14420", "auto_battery_1_15000", "bt_ratio", "bt_ddrc",
        )),
        FastChargeGroup("battery_temp", "battery", "VOOC 温区阈值", "微冷 / 偏凉 / 常温 / 高温", listOf(
            "auto_battery_5_0", "auto_battery_5_100", "auto_battery_5_150", "auto_battery_5_420",
            "auto_battery_5_480", "auto_battery_5_510", "auto_battery_5_530",
        )),
    )

    private val targetCache = HashMap<String, ByteArray>()
    private val fragIndexCache = java.util.WeakHashMap<FdtNode, FragIndex>()
    private fun fragIndex(root: FdtNode): FragIndex = fragIndexCache.getOrPut(root) { FragIndex(root) }

    init {
        c17Dataset // triggers FastChargeDataset validation for the built-in c17 catalog
    }

    @JvmOverloads
    fun isValidControlLevel(id: String, level: Int, ds: FastChargeDataset = c17Dataset): Boolean =
        ds.controls.any { it.id == id } && level in 0..MAX_LEVEL

    @JvmOverloads
    fun isValidToggle(id: String, ds: FastChargeDataset = c17Dataset): Boolean =
        ds.toggles.any { it.id == id }

    @JvmOverloads
    fun control(id: String, ds: FastChargeDataset = c17Dataset): ReplicaControl? = ds.controls.firstOrNull { it.id == id }

    @JvmOverloads
    fun toggleLabel(id: String, ds: FastChargeDataset = c17Dataset): String? = ds.toggles.firstOrNull { it.id == id }?.label

    /** Shared level of a group (null when its members are at mixed levels). */
    fun commonLevel(group: FastChargeGroup, values: Map<String, Int>): Int? =
        group.controlIds.map { values[it] ?: 0 }.distinct().singleOrNull()

    /**
     * Select one control's absolute level relative to the loaded image's baseline: explicit 0 is
     * kept only when the baseline is non-zero, otherwise the key is removed as "same as baseline".
     */
    @JvmOverloads
    fun withControlLevel(config: FastChargeConfig, baseline: FastChargeConfig, id: String, level: Int, ds: FastChargeDataset = c17Dataset): FastChargeConfig {
        require(isValidControlLevel(id, level, ds)) { "未知快充参数或档位越界：$id=$level" }
        val next = config.values.toMutableMap()
        if (level == 0 && (baseline.values[id] ?: 0) == 0) next.remove(id) else next[id] = level
        return config.copy(values = next)
    }

    /** One group level sets every control in that purpose group to the same absolute level. */
    @JvmOverloads
    fun withGroupLevel(config: FastChargeConfig, baseline: FastChargeConfig, groupId: String, level: Int, ds: FastChargeDataset = c17Dataset): FastChargeConfig {
        val group = ds.groups.firstOrNull { it.id == groupId } ?: throw IllegalArgumentException("未知快充分组：$groupId")
        require(level in 0..MAX_LEVEL) { "档位越界：$level" }
        val next = config.values.toMutableMap()
        for (id in group.controlIds) {
            if (level == 0 && (baseline.values[id] ?: 0) == 0) next.remove(id) else next[id] = level
        }
        return config.copy(values = next)
    }

    fun levelLabel(level: Int): String = when (level) {
        0 -> "原厂"
        1 -> "低档"
        2 -> "中档"
        else -> "高档"
    }

    private fun anchorValueAt(spec: ReplicaControl, level: Int): Long {
        val r = (level.coerceIn(0, MAX_LEVEL)).toDouble() / MAX_LEVEL
        return Math.round(spec.baseAnchor + (spec.targetAnchor - spec.baseAnchor) * r)
    }

    /** Display text for one generated control at a discrete level (0..MAX_LEVEL). */
    fun controlValueText(spec: ReplicaControl, level: Int): String {
        val label = levelLabel(level)
        val anchor = anchorValueAt(spec, level)
        return if (spec.showAnchor) "$label · ${formatUnit(anchor, spec.unit)}" else label
    }

    private val BOUNDARY_EXACT = setOf(
        "oplus,temp_range", "oplus,soc_range",
        "oplus,ufcs_charge_strategy_temp", "oplus,ufcs_charge_strategy_soc",
        "oplus,pps_charge_strategy_temp", "oplus,pps_charge_strategy_soc",
    )

    private val PROP_LABELS = mapOf(
        "oplus_spec,pd-iclmax-ma" to "PD 输入限流",
        "oplus_spec,qc-iclmax-ma" to "QC 输入限流",
        "oplus_spec,non-standard-ibatmax-ma" to "非标电流上限",
        "oplus_spec,input-power-mw" to "输入功率档",
        "oplus_spec,fccmax-ma-lv" to "低压充电电流表",
        "oplus_spec,fccmax-ma-hv" to "高压充电电流表",
        "oplus_spec,fv-mv" to "满充电压",
        "oplus_spec,sw-fv-mv" to "软件满充电压",
        "oplus_spec,sw-over-fv-mv" to "过压满充电压",
        "deep_spec,curr_max_ma" to "深放电电流上限",
        "deep_spec,curr_limit_ma" to "深放电限流",
        "deep_spec,term_coeff" to "放电终止系数",
    )

    private fun b64(s: String): ByteArray = targetCache.getOrPut(s) { Base64.getDecoder().decode(s) }

    @JvmOverloads
    fun isLayoutSupported(blob: FdtBlob, ds: FastChargeDataset = c17Dataset): Boolean = isLayoutSupported(fragIndex(blob.root), ds)

    private fun isLayoutSupported(index: FragIndex, ds: FastChargeDataset): Boolean =
        ds.propEdits.any { findNodeForEdit(index, it.frag to it.label, it.path, it.name) != null }

    fun friendlyProperty(name: String): String =
        PROP_LABELS[name] ?: name.replace("oplus_spec,", "").replace("oplus,", "").replace("deep_spec, ", "")

    private fun segParts(seg: String): Pair<String, Int> {
        val i = seg.lastIndexOf('#')
        if (i >= 0) {
            val idx = seg.substring(i + 1).toIntOrNull()
            if (idx != null && idx >= 0) return seg.substring(0, i) to idx
        }
        return seg to 0
    }

    private fun findChildSegment(node: FdtNode, seg: String): FdtNode? {
        val (baseName, index) = segParts(seg)
        return node.children.filter { it.name == baseName }.getOrNull(index)
    }

    private fun removeChildSegment(node: FdtNode, seg: String): Boolean {
        val (baseName, index) = segParts(seg)
        val target = node.children.filter { it.name == baseName }.getOrNull(index) ?: return false
        return node.children.remove(target)
    }

    private fun resolveRel(ov: FdtNode, rel: String): FdtNode? {
        var cur: FdtNode? = ov
        for (seg in rel.split('/')) {
            if (seg.isEmpty()) continue
            val c = cur ?: return null
            cur = findChildSegment(c, seg)
        }
        return cur
    }

    /**
     * One-pass index of `__fixups__` target labels for a single operation. Building it costs one
     * scan of the fixup properties; every later lookup is a set membership test instead of
     * decoding all fixup strings again for every candidate fragment.
     */
    private class FragIndex(val root: FdtNode) {
        private val labelsByFrag: Map<String, Set<String>>

        init {
            val fx = root.child("__fixups__")
            if (fx == null) {
                labelsByFrag = emptyMap()
            } else {
                val map = HashMap<String, MutableSet<String>>()
                for (p in fx.props) {
                    val text = p.value.decodeToString().trimEnd('\u0000')
                    for (entry in text.split('\u0000')) {
                        if (!entry.startsWith("/")) continue
                        val colon = entry.indexOf(':', 1)
                        if (colon <= 1 || !entry.startsWith("target:", colon + 1)) continue
                        val fragName = entry.substring(1, colon)
                        map.getOrPut(fragName) { HashSet() }.add(p.name)
                    }
                }
                labelsByFrag = map
            }
        }

        fun labelsOf(frag: FdtNode): Set<String> = labelsByFrag[frag.name] ?: emptySet()
    }

    /** Fragments whose __fixups__ target label equals any of [labels]. */
    private fun labelledFragments(index: FragIndex, labels: Set<String>): List<FdtNode> {
        if (labels.isEmpty()) return emptyList()
        return index.root.children.filter { it.child("__overlay__") != null && labels.any { l -> l in index.labelsOf(it) } }
    }

    private fun matchInFrag(f: FdtNode, rel: String, requireProp: String?, requireChild: String? = null): FdtNode? {
        val ov = f.child("__overlay__") ?: return null
        val n = resolveRel(ov, rel) ?: return null
        if (requireProp != null && n.prop(requireProp) == null) return null
        if (requireChild != null && findChildSegment(n, requireChild) == null) return null
        return n
    }

    /**
     * Resolve an overlay node through its fragment's __fixups__ target label (semantic anchor).
     * Vendor rebuilds delete fragments and shift every later fragment@N number, so the numeric
     * name from the stock image is not an identity. Label candidates must be unambiguous; a
     * same-named fragment whose target label names another node is rejected (it is a
     * renumbered stranger, e.g. fragment@43 = reserved_memory once modem_pas is removed).
     * Name lookup is a fallback only for images that resolve no target label for the node.
     */
    private fun findFragWithNode(index: FragIndex, fragName: String, label: String, rel: String, requireProp: String? = null, requireChild: String? = null): Pair<FdtNode, FdtNode>? {
        val root = index.root
        val labels = label.split(',').filter { it.isNotEmpty() }.toSet()
        if (labels.isNotEmpty()) {
            val hits = labelledFragments(index, labels).mapNotNull { f -> matchInFrag(f, rel, requireProp, requireChild)?.let { f to it } }
            if (hits.size == 1) return hits[0]
            if (hits.size > 1) return null
        }
        val named = root.child(fragName)?.takeIf { it.child("__overlay__") != null } ?: return null
        if (labels.isNotEmpty() && index.labelsOf(named).any { it !in labels }) return null
        val n = matchInFrag(named, rel, requireProp, requireChild) ?: return null
        return named to n
    }

    /**
     * Level currently present in [blob] for [spec]. Exact byte equality with the four absolute
     * levels is tried first so array and flat-anchor controls read back exactly what apply()
     * wrote; the anchor tier is only a fallback for foreign images between generated levels.
     * On the stock image every control reads 0; a fully applied product endpoint reads 3.
     */
    @JvmOverloads
    fun currentLevel(blob: FdtBlob, spec: ReplicaControl, ds: FastChargeDataset = c17Dataset): Int = currentLevel(fragIndex(blob.root), spec, ds)

    private fun currentLevel(index: FragIndex, spec: ReplicaControl, ds: FastChargeDataset): Int {
        val edits = ds.propEditsByOwner[spec.id].orEmpty()
        if (edits.isEmpty()) return 0
        val observed = ArrayList<Pair<FdtProperty, ReplicaPropEdit>>(edits.size)
        for (e in edits) {
            val p = findFragWithNode(index, e.frag, e.label, e.path, e.name)?.second?.prop(e.name) ?: return 0
            observed.add(p to e)
        }
        for (l in 0..MAX_LEVEL) {
            val r = l.toDouble() / MAX_LEVEL
            var same = true
            for ((p, e) in observed) {
                if (!p.value.contentEquals(interpolateBytes(b64(e.baseB64), b64(e.targetB64), r, e.stride))) {
                    same = false
                    break
                }
            }
            if (same) return l
        }
        // Foreign image whose values do not equal a generated tier: fall back to the anchor.
        val seed = edits[0]
        val hit = findFragWithNode(index, seed.frag, seed.label, spec.anchorPath, spec.anchorName) ?: return 0
        val prop = hit.second.prop(spec.anchorName) ?: return 0
        val off = spec.anchorCell * 4
        if (off < 0 || off + 4 > prop.value.size) return 0
        val v = prop.value.beU32(off)
        return (0..MAX_LEVEL).minByOrNull { Math.abs(anchorValueAt(spec, it) - v) } ?: 0
    }

    /** Non-zero levels already present in [blob]; untouched controls stay absent. */
    @JvmOverloads
    fun currentValues(blob: FdtBlob, ds: FastChargeDataset = c17Dataset): Map<String, Int> = currentValues(fragIndex(blob.root), ds)

    private fun currentValues(index: FragIndex, ds: FastChargeDataset): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (c in ds.controls) { val lv = currentLevel(index, c, ds); if (lv > 0) out[c.id] = lv }
        return out
    }

    private fun opApplied(index: FragIndex, o: ReplicaStructOp): Boolean {
        val labels = o.label.split(',').filter { it.isNotEmpty() }.toSet()
        val frags = labelledFragments(index, labels)
        when (o.type) {
            ReplicaOpType.REMOVE_FRAGMENT -> return frags.isEmpty()
            ReplicaOpType.REMOVE_NODE -> {
                val cut = o.path.lastIndexOf('/')
                val parentRel = if (cut < 0) "" else o.path.substring(0, cut)
                val seg = if (cut < 0) o.path else o.path.substring(cut + 1)
                for (f in frags) {
                    val ov = f.child("__overlay__") ?: continue
                    val parent = resolveRel(ov, parentRel) ?: continue
                    if (findChildSegment(parent, seg) != null) return false
                }
                return true
            }
            ReplicaOpType.ADD_NODE -> {
                for (f in frags) {
                    val ov = f.child("__overlay__") ?: continue
                    val parent = resolveRel(ov, o.path) ?: continue
                    if (parent.child(o.name) != null) return true
                }
                return false
            }
            ReplicaOpType.ADD_PROP, ReplicaOpType.REPLACE_PROP -> {
                for (f in frags) {
                    val ov = f.child("__overlay__") ?: continue
                    val n = resolveRel(ov, o.path) ?: continue
                    val p = n.prop(o.name) ?: continue
                    return p.value.contentEquals(b64(o.valueB64))
                }
                return false
            }
            ReplicaOpType.REMOVE_PROP -> {
                for (f in frags) {
                    val ov = f.child("__overlay__") ?: continue
                    val n = resolveRel(ov, o.path) ?: continue
                    if (n.prop(o.name) != null) return false
                }
                return true
            }
        }
        return false
    }

    private fun toggleApplied(index: FragIndex, toggleId: String, ds: FastChargeDataset): Boolean {
        val ops = ds.structOpsByOwner[toggleId].orEmpty()
        return ops.isNotEmpty() && ops.all { opApplied(index, it) }
    }

    /** Snapshot of what the loaded image already contains → the modify page starts at its own state. */
    @JvmOverloads
    fun detectConfig(blob: FdtBlob, ds: FastChargeDataset = c17Dataset): FastChargeConfig {
        val index = fragIndex(blob.root)
        if (!isLayoutSupported(index, ds)) return FastChargeConfig()
        val values = currentValues(index, ds)
        val toggles = ds.toggles.mapNotNull { t -> if (toggleApplied(index, t.id, ds)) t.id to true else null }.toMap()
        return FastChargeConfig(values, toggles)
    }

    private fun findNodeForEdit(index: FragIndex, fp: Pair<String, String>, rel: String, propName: String): Pair<FdtNode, FdtNode>? =
        findFragWithNode(index, fp.first, fp.second, rel, propName)

    fun formatUnit(value: Long, unit: Int): String = when (unit) {
        1 -> "$value mA"
        2 -> "$value mV"
        3 -> if (value % 1000 == 0L) "${value / 1000} W" else String.format(Locale.US, "%.1f W", value / 1000.0)
        4 -> "$value%"
        5 -> String.format(Locale.US, "%.1f℃", value / 10.0)
        else -> value.toString()
    }

    private fun u32List(b: ByteArray): LongArray {
        require(b.size % 4 == 0) { "not u32 array (${b.size} bytes)" }
        return LongArray(b.size / 4) { b.beU32(it * 4) }
    }

    private fun toU32Bytes(a: LongArray): ByteArray {
        val out = ByteArray(a.size * 4)
        for (i in a.indices) System.arraycopy(u32Bytes(a[i]), 0, out, i * 4, 4)
        return out
    }

    /** Intermediate values keep baseline byte length; r>=1 returns exact target bytes. */
    private fun interpolateBytes(base: ByteArray, target: ByteArray, r: Double, stride: Int): ByteArray {
        if (r >= 1.0 - 1e-9) return target.copyOf()
        if (r <= 0.0 || base.isEmpty() || target.isEmpty() || base.size % 4 != 0 || target.size % 4 != 0) return base.copyOf()
        if (stride == 5 && base.size % 20 == 0 && target.size % 20 == 0) {
            val bn = base.size / 20; val tn = target.size / 20
            val bu = u32List(base); val tu = u32List(target)
            val out = LongArray(bn * 5)
            for (j in 0 until bn) {
                val pos = if (tn <= 1 || bn <= 1) 0.0 else j.toDouble() * (tn - 1) / (bn - 1)
                val lo = pos.toInt().coerceIn(0, tn - 1); val hi = minOf(lo + 1, tn - 1); val f = pos - lo
                for (col in 0 until 5) {
                    if (col == 3) { out[j * 5 + col] = if (j == bn - 1) 1L else 0L; continue }
                    val bv = bu[j * 5 + col].toDouble()
                    val tv = (tu[lo * 5 + col] + (tu[hi * 5 + col] - tu[lo * 5 + col]) * f)
                    val nv = Math.round(bv + (tv - bv) * r).coerceIn(0L, 0xffffffffL)
                    out[j * 5 + col] = nv
                }
            }
            return toU32Bytes(out)
        }
        val bu = u32List(base); val tu = u32List(target); val out = LongArray(bu.size)
        for (i in bu.indices) {
            val pos = if (tu.size <= 1 || bu.size <= 1) 0.0 else i.toDouble() * (tu.size - 1) / (bu.size - 1)
            val lo = pos.toInt().coerceIn(0, tu.size - 1); val hi = minOf(lo + 1, tu.size - 1); val f = pos - lo
            val tv = tu[lo] + (tu[hi] - tu[lo]) * f
            out[i] = Math.round(bu[i] + (tv - bu[i]) * r).coerceIn(0L, 0xffffffffL)
        }
        return toU32Bytes(out)
    }

    private fun checkArrayShape(name: String, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        if (bytes.size % 4 != 0) throw IllegalArgumentException("$name 不是 4 字节对齐数组")
        if (name in BOUNDARY_EXACT || (!name.startsWith("strategy_temp_") && (name.endsWith("temp_range") || name.endsWith("strategy_temp")))) {
            val a = bytes.u32s()
            for (i in 1 until a.size) if (a[i] <= a[i - 1]) throw IllegalArgumentException("$name 温度/区间边界必须严格递增")
        }
    }

    /** Apply config to [blob] using [ds]; validation of all active controls happens before first mutation. */
    @JvmOverloads
    fun apply(blob: FdtBlob, config: FastChargeConfig, changes: MutableList<Change>, ds: FastChargeDataset = c17Dataset): Int {
        val index = fragIndex(blob.root)
        val controlById = ds.controls.associateBy { it.id }
        val toggleById = ds.toggles.associateBy { it.id }
        val ratios = HashMap<String, Double>()
        for ((id, level) in config.values) {
            if (!isValidControlLevel(id, level, ds)) throw IllegalArgumentException("未知快充参数或档位越界：$id=$level")
            ratios[id] = level.toDouble() / MAX_LEVEL
        }
        for ((id, on) in config.toggles) if (on && !isValidToggle(id, ds)) throw IllegalArgumentException("未知配套开关：$id")
        for (id in config.restoreToggles) if (!isValidToggle(id, ds)) throw IllegalArgumentException("未知配套开关：$id")

        var changedCount = 0
        val moduleName = "快充"
        val detailCounts = HashMap<String, Int>()
        val previousLevels = HashMap<String, Int>()
        // Group prop edits by owner so each active slider computed once.
        val byOwner = LinkedHashMap<String, MutableList<ReplicaPropEdit>>()
        for (e in ds.propEdits) if (config.values.containsKey(e.owner)) byOwner.getOrPut(e.owner) { ArrayList() }.add(e)

        // Pre-pass: resolve every target and pre-compute every next value + shape BEFORE mutating.
        val plannedWrites = ArrayList<Triple<String, FdtProperty, ByteArray>>()
        for ((owner, list) in byOwner) {
            val r = ratios[owner] ?: continue
            val spec = controlById.getValue(owner)
            previousLevels[owner] = currentLevel(index, spec, ds)
            for (e in list) {
                val (_, node) = findFragWithNode(index, e.frag, e.label, e.path, e.name)
                    ?: throw IllegalArgumentException("镜像中找不到目标字段：${e.path} ${e.name}")
                val p = node.prop(e.name)!!
                val base = b64(e.baseB64)
                val target = b64(e.targetB64)
                // Never write into an array shape that matches neither this profile's factory nor
                // its product endpoint (cross-version guard against foreign tables).
                if (p.value.size != base.size && p.value.size != target.size) {
                    throw IllegalArgumentException(
                        "属性数组长度与当前版本 Profile 不匹配，已拒绝写入：${e.name}（当前 ${p.value.size}B，本版本原厂/端点为 ${base.size}/${target.size}B）",
                    )
                }
                val next = interpolateBytes(base, target, r, e.stride)
                checkArrayShape(e.name, next)
                if (!p.value.contentEquals(next)) plannedWrites.add(Triple(owner, p, next))
            }
        }
        for ((owner, prop, next) in plannedWrites) {
            prop.value = next
            detailCounts[owner] = (detailCounts[owner] ?: 0) + 1
            changedCount++
        }

        val activeToggles = config.toggles.filterValues { it }.keys
        val restoreToggles = config.restoreToggles.toSet()
        var structuralTouched = false
        if (activeToggles.isNotEmpty()) {
            val ops = activeToggles.flatMap { ds.structOpsByOwner[it].orEmpty() }
            val typeOrder = mapOf(
                ReplicaOpType.REMOVE_FRAGMENT to 0, ReplicaOpType.REMOVE_NODE to 1,
                ReplicaOpType.ADD_NODE to 2, ReplicaOpType.ADD_PROP to 3, ReplicaOpType.REPLACE_PROP to 3,
                ReplicaOpType.REMOVE_PROP to 4,
            )
            val sorted = ops.sortedWith(compareBy<ReplicaStructOp> { typeOrder[it.type] ?: 9 }.thenBy { if (it.type == ReplicaOpType.ADD_NODE) it.path.count { c -> c == '/' } else -it.path.length })
            for (o in sorted) {
                var mutated = false
                when (o.type) {
                    ReplicaOpType.REMOVE_FRAGMENT -> {
                        val frag = findFragWithNode(index, o.frag, o.label, "", null)?.first
                        if (frag != null) { blob.root.children.remove(frag); mutated = true }
                    }
                    ReplicaOpType.REMOVE_NODE -> {
                        val cut = o.path.lastIndexOf('/')
                        val parentRel = if (cut < 0) "" else o.path.substring(0, cut)
                        val seg = if (cut < 0) o.path else o.path.substring(cut + 1)
                        val fow = findFragWithNode(index, o.frag, o.label, parentRel, null, seg)
                        if (fow != null) mutated = removeChildSegment(fow.second, seg)
                    }
                    ReplicaOpType.ADD_NODE -> {
                        val fow = findFragWithNode(index, o.frag, o.label, o.path, null)
                            ?: throw IllegalArgumentException("新增节点父路径不存在：${o.path}")
                        if (fow.second.child(o.name) == null) { fow.second.children.add(FdtNode(o.name)); mutated = true }
                    }
                    ReplicaOpType.ADD_PROP -> {
                        val (_, n) = findFragWithNode(index, o.frag, o.label, o.path, null)
                            ?: throw IllegalArgumentException("新增属性节点不存在：${o.path}")
                        val value = b64(o.valueB64)
                        val existing = n.prop(o.name)
                        // An existing property is never overwritten: re-applying the endpoint is a no-op.
                        if (existing == null) { n.props.add(FdtProperty(o.name, value.copyOf())); mutated = true }
                    }
                    ReplicaOpType.REPLACE_PROP -> {
                        val (_, n) = findFragWithNode(index, o.frag, o.label, o.path, o.name)
                            ?: throw IllegalArgumentException("替换属性目标不存在：${o.path} ${o.name}")
                        val p = n.prop(o.name)!!
                        val value = b64(o.valueB64)
                        if (!p.value.contentEquals(value)) { p.value = value.copyOf(); mutated = true }
                    }
                    ReplicaOpType.REMOVE_PROP -> {
                        val fow = findFragWithNode(index, o.frag, o.label, o.path, null)
                        if (fow != null) mutated = fow.second.props.removeAll { it.name == o.name }
                    }
                }
                if (mutated) detailCounts[o.owner] = (detailCounts[o.owner] ?: 0) + 1
            }
            structuralTouched = true
        }
        if (restoreToggles.isNotEmpty()) {
            restoreStructure(blob.root, restoreToggles, detailCounts, ds)
            structuralTouched = true
        }
        if (structuralTouched) {
            cleanMetadata(blob.root)
            validateMetadata(blob.root)
        }
        for ((id, level) in config.values) {
            val count = detailCounts[id] ?: 0
            if (count > 0) {
                val from = levelLabel(previousLevels[id] ?: 0)
                changes.add(Change(moduleName, "/fastcharge/$id", "level:$id", from, "${levelLabel(level)}（$count 项）"))
            }
        }
        for (tid in activeToggles) {
            val t = toggleById.getValue(tid)
            val count = detailCounts[tid] ?: 0
            if (count > 0) changes.add(Change(moduleName, "/struct/$tid", "struct:$tid", "(原厂)", "${t.label}（$count 项）"))
        }
        for (tid in restoreToggles) {
            val t = toggleById.getValue(tid)
            val count = detailCounts[tid] ?: 0
            if (count > 0) changes.add(Change(moduleName, "/struct/$tid", "restore:$tid", "(已应用)", "恢复原厂·${t.label}（$count 项）"))
        }
        return changedCount + (activeToggles + restoreToggles).count { (detailCounts[it] ?: 0) > 0 }
    }

    // ---- Structural restore (turn a baseline-applied switch back to factory) ---------------

    private fun buildStockNode(sn: ReplicaStockNode, renameTo: String? = null): FdtNode {
        val n = FdtNode(renameTo ?: sn.name)
        for (p in sn.props) n.props.add(FdtProperty(p.name, b64(p.valueB64).copyOf()))
        for (c in sn.children) n.children.add(buildStockNode(c))
        return n
    }

    /** Target labels of a fragment, read from __fixups__ (e.g. "/fragment@43:target:0" -> modem_pas). */
    private fun fragmentTargetLabels(root: FdtNode, fragName: String): Set<String> {
        val fx = root.child("__fixups__") ?: return emptySet()
        val prefix = "/$fragName:target:"
        val out = HashSet<String>()
        for (p in fx.props) {
            val text = p.value.decodeToString().trimEnd('\u0000')
            for (entry in text.split('\u0000')) if (entry.startsWith(prefix)) out.add(p.name)
        }
        return out
    }

    /** Overlay parent resolved under any fragment, matched uniquely by a surviving sibling anchor. */
    private fun locateOverlayParent(root: FdtNode, parentRel: String, siblingAnchor: String): FdtNode? {
        var found: FdtNode? = null
        for (frag in root.children) {
            val ov = frag.child("__overlay__") ?: continue
            val par = resolveRel(ov, parentRel) ?: continue
            if (findChildSegment(par, siblingAnchor) != null) {
                if (found != null) return found // keep first; anchors are chosen unique
                found = par
            }
        }
        return found
    }

    /** Node at [path] under any fragment, matched uniquely by a surviving property anchor. */
    private fun locateNodeForProp(root: FdtNode, path: String, propAnchor: String): FdtNode? {
        var found: FdtNode? = null
        for (frag in root.children) {
            val ov = frag.child("__overlay__") ?: continue
            val n = resolveRel(ov, path) ?: continue
            if (n.prop(propAnchor) != null) {
                if (found != null) return found
                found = n
            }
        }
        return found
    }

    private fun parseNeighborAnchor(anchor: String): Pair<Set<String>, Set<String>> {
        if (!anchor.startsWith("prev:") || !anchor.contains("|next:")) return emptySet<String>() to emptySet()
        val prevPart = anchor.substringAfter("prev:").substringBefore("|next:")
        val nextPart = anchor.substringAfter("|next:")
        fun toSet(s: String) = s.split(',').filter { it.isNotEmpty() }.toSet()
        return toSet(prevPart) to toSet(nextPart)
    }

    /**
     * Insertion index for a removed fragment: right before the first fragment matching [nextLabels]
     * (unique adjacency in the stock order), falling back to just after [prevLabels]. Target labels
     * survive fragment renumbering, unlike fragment@N names.
     */
    private fun insertFragmentByNeighbor(root: FdtNode, prevLabels: Set<String>, nextLabels: Set<String>): Int {
        if (nextLabels.isNotEmpty()) {
            val j = root.children.indexOfFirst { c ->
                c.child("__overlay__") != null && fragmentTargetLabels(root, c.name).any { it in nextLabels }
            }
            if (j >= 0) return j
        }
        if (prevLabels.isNotEmpty()) {
            for (i in root.children.indices.reversed()) {
                val c = root.children[i]
                if (c.child("__overlay__") == null) continue
                if (fragmentTargetLabels(root, c.name).any { it in prevLabels }) return i + 1
            }
        }
        return root.children.size
    }

    /**
     * Turn every switch in [restoreToggles] back to the factory structure from the embedded
     * recipes. ADD_* ops are undone by removing what they added; REMOVE_* ops are rebuilt from the
     * captured factory node/property bytes at their original positions; pruned fixups/symbols/
     * local_fixups are re-inserted. Idempotent: a second call mutates nothing.
     */
    private fun restoreStructure(root: FdtNode, restoreToggles: Set<String>, detailCounts: MutableMap<String, Int>, ds: FastChargeDataset) {
        for (owner in restoreToggles) {
            val ops = ds.structOps.filter { it.owner == owner }
            var count = 0
            // 1) Undo ADD_* (remove the node/property the ON state had added).
            for (o in ops) when (o.type) {
                ReplicaOpType.ADD_PROP -> {
                    val n = locateNodeForProp(root, o.path, o.name) ?: continue
                    if (n.props.removeAll { it.name == o.name }) count++
                }
                ReplicaOpType.ADD_NODE -> {
                    val par = locateOverlayParent(root, o.path, o.name) ?: continue
                    val victim = par.children.firstOrNull { it.name == o.name }
                    if (victim != null) { par.children.remove(victim); count++ }
                }
                ReplicaOpType.REPLACE_PROP -> {
                    val r = o.restore ?: continue
                    val bytes = r.propB64?.let { b64(it) } ?: continue
                    val n = locateNodeForProp(root, o.path, o.name) ?: continue
                    val p = n.prop(o.name) ?: continue
                    if (!p.value.contentEquals(bytes)) { p.value = bytes.copyOf(); count++ }
                }
                else -> {}
            }
            // Maps a stock fragment name to the name actually present (renumbering-safe metadata).
            val fragNameMap = HashMap<String, String>()
            // Reassign phandles when the target image already uses the stock values (a rebuilt
            // third-party image reuses 0x42/0x43 for other nodes). Only real references are the
            // __local_fixups__ offsets in the restored fragment, which are rebased below.
            val usedPhandles = HashSet<Long>()
            collectPhandles(root, usedPhandles)
            val phandleMap = HashMap<Long, Long>()
            var nextPhandle = (usedPhandles.maxOrNull() ?: 0L) + 1L
            // 2) Rebuild removed nodes at their original sibling index (ascending).
            val nodeRestores = ops.filter { it.type == ReplicaOpType.REMOVE_NODE && it.restore?.node != null }
                .sortedBy { it.restore!!.index }
            for (o in nodeRestores) {
                val r = o.restore!!
                val cut = o.path.lastIndexOf('/')
                val parentRel = if (cut < 0) "" else o.path.substring(0, cut)
                val seg = if (cut < 0) o.path else o.path.substring(cut + 1)
                val par = locateOverlayParent(root, parentRel, r.anchor) ?: continue
                fragmentNameOfOverlay(root, par)?.let { fragNameMap[o.frag] = it }
                if (findChildSegment(par, seg) == null) {
                    val built = buildStockNode(r.node!!)
                    val ph = built.prop("phandle")
                    if (ph != null && ph.value.size == 4) {
                        val old = ph.value.beU32()
                        if (old in usedPhandles) {
                            val nw = nextPhandle++
                            ph.value = u32Bytes(nw)
                            phandleMap[old] = nw
                            usedPhandles.add(nw)
                        } else {
                            usedPhandles.add(old)
                        }
                    }
                    par.children.add(r.index.coerceIn(0, par.children.size), built); count++
                }
            }
            // 3) Re-add removed properties at their original property index (ascending).
            val propRestores = ops.filter { it.type == ReplicaOpType.REMOVE_PROP && it.restore?.propB64 != null }
                .sortedBy { it.restore!!.index }
            for (o in propRestores) {
                val r = o.restore!!
                val n = locateNodeForProp(root, o.path, r.anchor) ?: continue
                if (n.prop(o.name) == null) {
                    n.props.add(r.index.coerceIn(0, n.props.size), FdtProperty(o.name, b64(r.propB64!!).copyOf())); count++
                }
            }
            // 4) Re-insert removed fragments (identified by their own target labels).
            for (o in ops) {
                if (o.type != ReplicaOpType.REMOVE_FRAGMENT) continue
                val r = o.restore ?: continue
                val ownLabels = o.label.split(',').filter { it.isNotEmpty() }.toSet()
                val stockNode = r.node ?: continue
                val stockName = stockNode.name
                val existing = root.children.firstOrNull { frag ->
                    frag.child("__overlay__") != null && ownLabels.isNotEmpty() &&
                        fragmentTargetLabels(root, frag.name).any { it in ownLabels }
                }
                if (existing != null) { fragNameMap[stockName] = existing.name; continue }
                val (prevLabels, nextLabels) = parseNeighborAnchor(r.anchor)
                val at = insertFragmentByNeighbor(root, prevLabels, nextLabels)
                // A source that renumbered its fragments (e.g. a third-party finished image) may
                // already occupy the stock name; then use a fresh unique name and rebase the
                // restored fixups/symbols/local_fixups onto it so they still resolve.
                val taken = root.children.any { it.name == stockName }
                val newName = if (!taken) stockName else uniqueFragmentName(root)
                val builtFrag = buildStockNode(stockNode, newName)
                remapLocalPhandles(builtFrag, r.localFixup, phandleMap)
                root.children.add(at.coerceIn(0, root.children.size), builtFrag); count++
                fragNameMap[stockName] = newName
            }
            // 5) Re-add metadata (fixups/symbols/local_fixups) pruned with this owner's removals.
            applyOwnerMetadata(root, ops, fragNameMap)
            if (count > 0) detailCounts[owner] = (detailCounts[owner] ?: 0) + 1
        }
    }

    private fun fragmentNameOfOverlay(root: FdtNode, overlay: FdtNode): String? =
        root.children.firstOrNull { it.child("__overlay__") === overlay }?.name

    private fun uniqueFragmentName(root: FdtNode): String {
        var max = 0
        val re = Regex("^fragment@(\\d+)$")
        for (c in root.children) re.find(c.name)?.groupValues?.get(1)?.toIntOrNull()?.let { if (it > max) max = it }
        var n = max + 1
        while (root.children.any { it.name == "fragment@$n" }) n++
        return "fragment@$n"
    }

    private fun collectPhandles(node: FdtNode, out: MutableSet<Long>) {
        for (p in node.props) if ((p.name == "phandle" || p.name == "linux,phandle") && p.value.size == 4) out.add(p.value.beU32())
        for (c in node.children) collectPhandles(c, out)
    }

    /**
     * Rewrites the phandle cells flagged by the captured __local_fixups__ subtree so a reassigned
     * region phandle still points at the restored node. The fixup offsets themselves are unchanged.
     */
    private fun remapLocalPhandles(target: FdtNode, lfSpec: ReplicaStockNode?, map: Map<Long, Long>) {
        if (map.isEmpty() || lfSpec == null) return
        val lf = buildStockNode(lfSpec)
        fun rec(t: FdtNode, l: FdtNode) {
            for (lp in l.props) {
                val tp = t.prop(lp.name) ?: continue
                if (lp.value.size % 4 != 0) continue
                var arr = tp.value.copyOf(); var changed = false
                for (off in lp.value.u32s().map { it.toInt() }) {
                    if (off < 0 || off + 4 > arr.size) continue
                    val nv = map[arr.beU32(off)] ?: continue
                    System.arraycopy(u32Bytes(nv), 0, arr, off, 4); changed = true
                }
                if (changed) tp.value = arr
            }
            for (lc in l.children) {
                val tc = t.child(lc.name) ?: continue
                rec(tc, lc)
            }
        }
        rec(target, lf)
    }

    private fun rebaseEntry(entry: String, nameMap: Map<String, String>): String {
        for ((stock, actual) in nameMap) {
            val pre = "/$stock"
            if (entry == pre || entry.startsWith("$pre/") || entry.startsWith("$pre:")) {
                return "/$actual" + entry.substring(pre.length)
            }
        }
        return entry
    }

    /** Rewrites fragment@N path prefixes in a fixups/symbols value after a rename. */
    private fun rebaseMetaValue(value: ByteArray, nameMap: Map<String, String>): ByteArray {
        if (nameMap.isEmpty()) return value.copyOf()
        val text = value.decodeToString().trimEnd('\u0000')
        val entries = text.split('\u0000').filter { it.isNotEmpty() }
        if (entries.isEmpty()) return value.copyOf()
        return (entries.map { rebaseEntry(it, nameMap) }.joinToString("\u0000") + "\u0000").toByteArray(Charsets.US_ASCII)
    }

    private fun applyOwnerMetadata(root: FdtNode, ops: List<ReplicaStructOp>, nameMap: Map<String, String>) {
        val carriers = ops.mapNotNull { it.restore }.filter {
            it.fixups.isNotEmpty() || it.symbols.isNotEmpty() || it.localFixup != null
        }
        if (carriers.isEmpty()) return
        val fx = root.child("__fixups__")
        val sy = root.child("__symbols__")
        val lf = root.child("__local_fixups__")
        for (r in carriers) {
            if (fx != null) for (m in r.fixups) mergeMetaProp(fx, m, rebaseMetaValue(b64(m.valueB64), nameMap))
            if (sy != null) for (m in r.symbols) mergeMetaProp(sy, m, rebaseMetaValue(b64(m.valueB64), nameMap))
            val fix = r.localFixup
            if (lf != null && fix != null) {
                val actualName = nameMap[fix.name] ?: fix.name
                if (lf.child(actualName) == null) {
                    lf.children.add(r.localFixupIndex.coerceIn(0, lf.children.size), buildStockNode(fix, actualName))
                }
            }
        }
    }

    private fun mergeMetaProp(container: FdtNode, m: ReplicaMetaProp, value: ByteArray) {
        val existing = container.prop(m.name)
        if (existing == null) {
            container.props.add(m.index.coerceIn(0, container.props.size), FdtProperty(m.name, value.copyOf()))
        } else {
            val orig = value.decodeToString().trimEnd('\u0000').split('\u0000').filter { it.isNotEmpty() }
            val cur = existing.value.decodeToString().trimEnd('\u0000').split('\u0000').filter { it.isNotEmpty() }.toMutableList()
            var changed = false
            for (e in orig) if (e !in cur) { cur.add(e); changed = true }
            if (changed) existing.value = (cur.joinToString("\u0000") + "\u0000").toByteArray(Charsets.US_ASCII)
        }
    }

    private fun findNodeByPath(root: FdtNode, pathStr: String): FdtNode? {
        var cur: FdtNode? = root
        for (part in pathStr.split('/')) {
            if (part.isEmpty()) continue
            cur = cur?.children?.firstOrNull { it.name == part } ?: return null
        }
        return cur
    }

    private fun cleanMetadata(root: FdtNode) {
        root.child("__symbols__")?.props?.removeAll { p ->
            findNodeByPath(root, p.value.decodeToString().trimEnd('\u0000')) == null
        }
        root.child("__fixups__")?.let { fx ->
            val keep = ArrayList<FdtProperty>()
            for (p in fx.props) {
                val list = p.value.decodeToString().trimEnd('\u0000').split('\u0000').filter { it.isNotEmpty() }.filter { entry ->
                    val c = entry.split(':')
                    val node = findNodeByPath(root, c[0]) ?: return@filter false
                    if (c.size >= 3) {
                        val targetProp = node.prop(c[1]) ?: return@filter false
                        val off = c[2].toIntOrNull() ?: return@filter false
                        if (off < 0 || off + 4 > targetProp.value.size) return@filter false
                    } else if (c.size == 2 && node.prop(c[1]) == null) return@filter false
                    true
                }
                if (list.isNotEmpty()) {
                    val bytes = (list.joinToString("\u0000") + "\u0000").toByteArray(Charsets.US_ASCII)
                    keep.add(FdtProperty(p.name, bytes))
                }
            }
            fx.props.clear(); fx.props.addAll(keep)
        }
        root.child("__local_fixups__")?.let { cleanLocal(it, "", root) }
    }

    private fun cleanLocal(node: FdtNode, path: String, root: FdtNode): Boolean {
        val target = if (path.isEmpty()) root else findNodeByPath(root, path) ?: return false
        node.props.removeAll { p ->
            val tp = target.prop(p.name) ?: return@removeAll true
            if (p.value.size % 4 != 0) return@removeAll true
            p.value.u32s().any { off -> off < 0 || off + 4 > tp.value.size.toLong() }
        }
        val iter = node.children.iterator()
        while (iter.hasNext()) {
            val c = iter.next()
            val cp = if (path.isEmpty()) "/${c.name}" else "$path/${c.name}"
            if (!cleanLocal(c, cp, root)) iter.remove()
        }
        return path.isEmpty() || node.props.isNotEmpty() || node.children.isNotEmpty()
    }

    private fun validateMetadata(root: FdtNode) {
        root.child("__symbols__")?.props?.forEach { p ->
            if (findNodeByPath(root, p.value.decodeToString().trimEnd('\u0000')) == null) throw IllegalStateException("符号引用悬空：${p.name}")
        }
    }
}
