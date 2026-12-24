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
)

data class ReplicaToggle(val id: String, val tab: String, val label: String)

data class ReplicaPropEdit(
    val frag: String,
    val label: String,
    val path: String,
    val name: String,
    val targetB64: String,
    val stride: Int,
    val owner: String,
)

enum class ReplicaOpType { REMOVE_FRAGMENT, REMOVE_NODE, ADD_NODE, ADD_PROP, REMOVE_PROP }

data class ReplicaStructOp(
    val type: ReplicaOpType,
    val frag: String,
    val label: String,
    val path: String,
    val name: String,
    val valueB64: String,
    val owner: String,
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
 * adjustable with 4 discrete levels each (0 = untouched, 3 = maximum endpoint), plus 5
 * independent structural switches. Keys absent from [values] or set to 0 are untouched.
 */
data class FastChargeConfig(
    val values: Map<String, Int> = emptyMap(),
    val toggles: Map<String, Boolean> = emptyMap(),
) {
    val isTouched: Boolean get() = values.isNotEmpty() || toggles.values.any { it }

    companion object {
        /** Every control at maximum level and every structural switch on = full endpoint replica. */
        fun maxed(): FastChargeConfig = FastChargeConfig(
            values = ReplicaProductData.controls.associate { it.id to FastChargeEditor.MAX_LEVEL },
            toggles = ReplicaProductData.toggles.associate { it.id to true },
        )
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

    val controls: List<ReplicaControl> get() = ReplicaProductData.controls
    val toggles: List<ReplicaToggle> get() = ReplicaProductData.toggles
    val tabs: List<Pair<String, String>> = listOf("wired" to "有线", "ufcs" to "UFCS", "pps" to "PPS", "battery" to "电池")

    private val controlById = controls.associateBy { it.id }
    private val toggleById = toggles.associateBy { it.id }
    private val targetCache = HashMap<String, ByteArray>()
    private val propEdits: List<ReplicaPropEdit> get() = ReplicaProductData.propEdits
    private val structOps: List<ReplicaStructOp> get() = ReplicaProductData.structOps

    init {
        require(propEdits.all { it.owner in controlById }) { "存在未归组快充属性" }
        require(structOps.all { it.owner in toggleById }) { "存在未归组配套结构项" }
    }

    fun isValidControlLevel(id: String, level: Int): Boolean =
        controlById.containsKey(id) && level in 0..MAX_LEVEL

    fun isValidToggle(id: String): Boolean = toggleById.containsKey(id)

    fun toggleLabel(id: String): String? = toggleById[id]?.label

    fun levelLabel(level: Int): String = when (level) {
        0 -> "原厂"
        1 -> "低档"
        2 -> "中档"
        else -> "高档"
    }

    /** Display text for one generated control at a discrete level (0..MAX_LEVEL). */
    fun controlValueText(spec: ReplicaControl, level: Int): String {
        val label = levelLabel(level)
        val r = (level.coerceIn(0, MAX_LEVEL)).toDouble() / MAX_LEVEL
        val anchor = Math.round(spec.baseAnchor + (spec.targetAnchor - spec.baseAnchor) * r)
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

    fun isLayoutSupported(blob: FdtBlob): Boolean =
        propEdits.any { findNodeForEdit(blob.root, it.frag to it.label, it.path, it.name) != null }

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

    private fun fragTargetLabels(root: FdtNode, frag: FdtNode): Set<String> {
        val fx = root.child("__fixups__") ?: return emptySet()
        val prefix = "/${frag.name}:target:"
        val out = HashSet<String>()
        for (p in fx.props) {
            val text = p.value.decodeToString().trimEnd('\u0000')
            for (entry in text.split('\u0000')) if (entry.startsWith(prefix)) out.add(p.name)
        }
        return out
    }

    private fun findFragWithNode(root: FdtNode, fragName: String, label: String, rel: String, requireProp: String? = null): Pair<FdtNode, FdtNode>? {
        val labels = label.split(',').filter { it.isNotEmpty() }.toSet()
        val all = root.children.filter { it.child("__overlay__") != null }
        val ordered = ArrayList<FdtNode>()
        root.child(fragName)?.takeIf { it.child("__overlay__") != null }?.let { ordered.add(it) }
        for (f in all) if (f !in ordered && labels.any { it in fragTargetLabels(root, f) }) ordered.add(f)
        for (f in all) if (f !in ordered) ordered.add(f)
        for (f in ordered) {
            val ov = f.child("__overlay__") ?: continue
            val n = resolveRel(ov, rel) ?: continue
            if (requireProp != null && n.prop(requireProp) == null) continue
            if (f.name == fragName || labels.isEmpty() || labels.any { it in fragTargetLabels(root, f) }) return f to n
        }
        return null
    }

    private fun findNodeForEdit(root: FdtNode, fp: Pair<String, String>, rel: String, propName: String): Pair<FdtNode, FdtNode>? =
        findFragWithNode(root, fp.first, fp.second, rel, propName)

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

    /** Apply config to [blob]; validation of all active controls happens before first mutation. */
    fun apply(blob: FdtBlob, config: FastChargeConfig, changes: MutableList<Change>): Int {
        val ratios = HashMap<String, Double>()
        for ((id, level) in config.values) {
            if (!isValidControlLevel(id, level)) throw IllegalArgumentException("未知快充参数或档位越界：$id=$level")
            ratios[id] = level.toDouble() / MAX_LEVEL
        }
        for ((id, on) in config.toggles) if (on && !isValidToggle(id)) throw IllegalArgumentException("未知配套开关：$id")

        var changedCount = 0
        val moduleName = "快充"
        val detailCounts = HashMap<String, Int>()
        // Group prop edits by owner so each active slider computed once.
        val byOwner = LinkedHashMap<String, MutableList<ReplicaPropEdit>>()
        for (e in propEdits) if (config.values.containsKey(e.owner)) byOwner.getOrPut(e.owner) { ArrayList() }.add(e)
        for ((owner, list) in byOwner) {
            val r = ratios[owner] ?: continue
            if (r <= 0.0) continue
            for (e in list) {
                val (_, node) = findFragWithNode(blob.root, e.frag, e.label, e.path, e.name)
                    ?: throw IllegalArgumentException("镜像中找不到目标字段：${e.path} ${e.name}")
                val p = node.prop(e.name)!!
                val target = b64(e.targetB64)
                val next = interpolateBytes(p.value, target, r, e.stride)
                checkArrayShape(e.name, next)
                if (!p.value.contentEquals(next)) {
                    p.value = next
                    detailCounts[owner] = (detailCounts[owner] ?: 0) + 1
                    changedCount++
                }
            }
        }

        val activeToggles = config.toggles.filterValues { it }.keys
        if (activeToggles.isNotEmpty()) {
            val ops = structOps.filter { it.owner in activeToggles }
            val typeOrder = mapOf(
                ReplicaOpType.REMOVE_FRAGMENT to 0, ReplicaOpType.REMOVE_NODE to 1,
                ReplicaOpType.ADD_NODE to 2, ReplicaOpType.ADD_PROP to 3, ReplicaOpType.REMOVE_PROP to 4,
            )
            val sorted = ops.sortedWith(compareBy<ReplicaStructOp> { typeOrder[it.type] ?: 9 }.thenBy { if (it.type == ReplicaOpType.ADD_NODE) it.path.count { c -> c == '/' } else -it.path.length })
            for (o in sorted) {
                when (o.type) {
                    ReplicaOpType.REMOVE_FRAGMENT -> {
                        val frag = findFragWithNode(blob.root, o.frag, o.label, "", null)?.first
                            ?: blob.root.children.firstOrNull { it.name == o.frag && it.child("__overlay__") != null }
                        if (frag != null) blob.root.children.remove(frag)
                    }
                    ReplicaOpType.REMOVE_NODE -> {
                        val cut = o.path.lastIndexOf('/')
                        val parentRel = if (cut < 0) "" else o.path.substring(0, cut)
                        val seg = if (cut < 0) o.path else o.path.substring(cut + 1)
                        val fow = findFragWithNode(blob.root, o.frag, o.label, parentRel, null)
                        if (fow != null) removeChildSegment(fow.second, seg)
                    }
                    ReplicaOpType.ADD_NODE -> {
                        val fow = findFragWithNode(blob.root, o.frag, o.label, o.path, null)
                            ?: throw IllegalArgumentException("新增节点父路径不存在：${o.path}")
                        if (fow.second.child(o.name) == null) fow.second.children.add(FdtNode(o.name))
                    }
                    ReplicaOpType.ADD_PROP -> {
                        val (_, n) = findFragWithNode(blob.root, o.frag, o.label, o.path, null)
                            ?: throw IllegalArgumentException("新增属性节点不存在：${o.path}")
                        val value = b64(o.valueB64)
                        val existing = n.prop(o.name)
                        if (existing != null) existing.value = value.copyOf() else n.props.add(FdtProperty(o.name, value.copyOf()))
                    }
                    ReplicaOpType.REMOVE_PROP -> {
                        val fow = findFragWithNode(blob.root, o.frag, o.label, o.path, null)
                        fow?.second?.props?.removeAll { it.name == o.name }
                    }
                }
                detailCounts[o.owner] = (detailCounts[o.owner] ?: 0) + 1
            }
            cleanMetadata(blob.root)
            validateMetadata(blob.root)
        }
        for ((id, level) in config.values) {
            if (level <= 0) continue
            val count = detailCounts[id] ?: 0
            if (count > 0) changes.add(Change(moduleName, "/fastcharge/$id", "level:$id", "原厂", "${levelLabel(level)}（$count 项）"))
        }
        for (tid in activeToggles) {
            val t = toggleById.getValue(tid)
            changes.add(Change(moduleName, "/struct/$tid", "struct:$tid", "(原厂)", "${t.label}（${detailCounts[tid] ?: 0} 项）"))
        }
        return changedCount + activeToggles.size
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
