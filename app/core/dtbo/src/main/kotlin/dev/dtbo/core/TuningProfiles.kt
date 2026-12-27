package dev.dtbo.core

/** Base-lineage of a DTBO overlay set (which official OTA family it derives from). */
enum class Lineage(val label: String) {
    SUN_C16_16_10_500("c16"),
    SUN_C17_300("c17"),
    UNKNOWN("未识别"),
}

enum class Confidence(val label: String) { HIGH("高"), MEDIUM("中"), UNKNOWN("低") }

data class ImageAssessment(
    val lineage: Lineage,
    val confidence: Confidence,
    val isSunFamily: Boolean,
    val hasJzmodTag: Boolean,
    val sourceLabel: String,
    val evidence: List<String>,
    val warnings: List<String>,
)

/** A complete tuning recipe bound to one base lineage. */
data class TuningProfile(
    val lineage: Lineage,
    val displayName: String,
    val dataset: FastChargeDataset,
    /** Only profiles whose official stock ships `oplus,panel_backlight_check_disable` restore it on 120Hz. */
    val restoreBacklightCheckOnDefault: Boolean,
    /** When runtime batteryType is unknown, only touch default charger nodes (no sibling profile/deep_uv edits). */
    val restrictUnknownBatteryToDefault: Boolean,
)

object TuningProfiles {
    val C16_PROFILE: TuningProfile by lazy { buildC16Profile() }

    val C17_PROFILE: TuningProfile by lazy {
        TuningProfile(
            lineage = Lineage.SUN_C17_300,
            displayName = Lineage.SUN_C17_300.label,
            dataset = FastChargeEditor.c17Dataset,
            restoreBacklightCheckOnDefault = true,
            restrictUnknownBatteryToDefault = false,
        )
    }

    fun forLineage(lineage: Lineage?): TuningProfile? = when (lineage) {
        Lineage.SUN_C16_16_10_500 -> C16_PROFILE
        Lineage.SUN_C17_300 -> C17_PROFILE
        else -> null
    }

    /** Stateless label lookup across all profiles for change-preview labels. */
    fun findControlLabel(id: String): String? =
        forLineage(Lineage.SUN_C17_300)?.dataset?.controls?.firstOrNull { it.id == id }?.label
            ?: C16_PROFILE.dataset.controls.firstOrNull { it.id == id }?.label

    fun findToggleLabel(id: String): String? =
        forLineage(Lineage.SUN_C17_300)?.dataset?.toggles?.firstOrNull { it.id == id }?.label
            ?: C16_PROFILE.dataset.toggles.firstOrNull { it.id == id }?.label

    private fun buildC16Profile(): TuningProfile {
        val c16Controls = ReplicaC16ProductData.controls
        val c16Ids = c16Controls.map { it.id }.toSet()
        // Reuse the c17 purpose groups filtered to controls that exist in c16 (u_core_arr has no
        // difference between official 16.10.500 and its product endpoint, so it is not in c16's
        // dataset), and attach the new vb_offset control to the deep-discharge / voltage group.
        val baseGroups = FastChargeEditor.groups.mapNotNull { g ->
            val kept = g.controlIds.filter { it in c16Ids }
            if (kept.size >= 2) g.copy(controlIds = kept) else null
        }.toMutableList()
        val already = baseGroups.flatMap { it.controlIds }.toSet()
        val missing = c16Controls.map { it.id }.filter { it !in already }
        require(missing == listOf("w_vb_offset")) { "未预期的新增控件归组：$missing" }
        val idx = baseGroups.indexOfFirst { it.id == "battery_deep" }
        require(idx >= 0) { "缺少 battery_deep 分组" }
        val g = baseGroups[idx]
        baseGroups[idx] = g.copy(
            controlIds = g.controlIds + "w_vb_offset",
            hint = "电流上限 / 限流比例 / 电压策略 / 电量计补偿",
        )
        val ds = FastChargeDataset(
            controls = c16Controls,
            toggles = ReplicaC16ProductData.toggles,
            groups = baseGroups,
            propEdits = ReplicaC16ProductData.propEdits,
            structOps = ReplicaC16ProductData.structOps,
        )
        return TuningProfile(
            lineage = Lineage.SUN_C16_16_10_500,
            displayName = Lineage.SUN_C16_16_10_500.label,
            dataset = ds,
            restoreBacklightCheckOnDefault = false,
            restrictUnknownBatteryToDefault = true,
        )
    }
}

/** Structural equality of parsed trees (node names, child order, property names & exact bytes). */
fun fdtTreesEqual(a: FdtNode, b: FdtNode): Boolean {
    if (a.name != b.name) return false
    if (a.props.size != b.props.size) return false
    for (i in a.props.indices) {
        val pa = a.props[i]; val pb = b.props[i]
        if (pa.name != pb.name || !pa.value.contentEquals(pb.value)) return false
    }
    if (a.children.size != b.children.size) return false
    for (i in a.children.indices) if (!fdtTreesEqual(a.children[i], b.children[i])) return false
    return true
}

/**
 * Data-driven base-lineage classifier. Never uses the third-party `model` tag to decide the
 * version and never relies on removable toggles' targets. Multiple structural witnesses that
 * neither official nor third-party charging recipes touch are combined per entry, then voted
 * across the whole image; mixed/ambiguous evidence yields UNKNOWN instead of guessing.
 */
object ImageLineageDetector {
    private val SUN_PROJECTS = setOf(0x605fL, 0x605eL, 0x6018L)

    fun assess(image: DtboImage, blobs: List<FdtBlob>? = null): ImageAssessment {
        val evidence = ArrayList<String>()
        val warnings = ArrayList<String>()
        var total = 0
        var pureC16 = 0
        var pureC17 = 0
        var hasJzmod = false
        var c16WitnessHits = 0
        var c17WitnessHits = 0
        val allProjects = HashSet<Long>()
        var modelSample = ""

        for (i in image.entries.indices) {
            val blob = blobs?.getOrNull(i) ?: runCatching {
                FdtBlob.parse(image.entries[i].dtBytes, keepOriginal = false)
            }.getOrNull()
            if (blob == null) continue
            total++
            val root = blob.root
            val model = root.stringProp("model").orEmpty()
            if (modelSample.isEmpty()) modelSample = model
            if (model.contains("jzmod_dtb")) hasJzmod = true
            val pj = root.prop("oplus,project-id")
            if (pj != null && pj.value.size % 4 == 0) allProjects.addAll(pj.value.u32s())

            var hasChgQuirks = false
            var hasRetention = false
            var hasAbnormalCur = false
            var hasChgRecovery = false
            var hasMmConfig = false
            var hasQcCheck = false
            for (n in root.nodes()) {
                when (n.name) {
                    "oplus,chg_quirks" -> hasChgQuirks = true
                    "oplus,retention_charge" -> hasRetention = true
                    "oplus,vooc" -> if (n.prop("oplus,abnormal_adapter_current") != null) hasAbnormalCur = true
                    "oplus,chg_recovery" -> if (n.child("chg_state_keep") != null) hasChgRecovery = true
                    "oplus,mm_config" -> hasMmConfig = true
                    "oplus,wired" -> if (n.prop("oplus,qc-curr-check-support") != null) hasQcCheck = true
                }
            }
            val c16Score = (if (hasChgQuirks) 2 else 0) + (if (hasRetention) 1 else 0) + (if (hasAbnormalCur) 2 else 0)
            val c17Score = (if (hasChgRecovery) 3 else 0) + (if (hasMmConfig) 2 else 0) + (if (hasQcCheck) 1 else 0)
            if (c16Score > 0) c16WitnessHits++
            if (c17Score > 0) c17WitnessHits++
            if (c16Score >= 4 && c17Score == 0) pureC16++
            if (c17Score >= 4 && c16Score == 0) pureC17++
        }

        val isSunProject = allProjects.any { it in SUN_PROJECTS }
        val isSunFamily = isSunProject || modelSample.contains("Sun")
        val sourceLabel = if (hasJzmod) "第三方修改版（model 带 jzmod_dtb 标记）" else "无第三方标记（官方原版或自改镜像）"
        evidence.add("项目集合 ${allProjects.sorted().joinToString { "0x%x".format(it) }}")
        evidence.add("结构见证命中：C16 特征 $c16WitnessHits/$total 条，C17 特征 $c17WitnessHits/$total 条")

        if (total == 0) {
            warnings.add("无法解析镜像条目")
            return ImageAssessment(Lineage.UNKNOWN, Confidence.UNKNOWN, false, hasJzmod, sourceLabel, evidence, warnings)
        }

        if (pureC16 * 10 >= total * 8 && pureC16 > pureC17) {
            if (pureC16 != total) warnings.add("部分条目($pureC16/$total)呈现纯 16 系统特征，请确认底包未被混刷")
            return ImageAssessment(Lineage.SUN_C16_16_10_500, Confidence.HIGH, true, hasJzmod, sourceLabel, evidence, warnings)
        }
        if (pureC17 * 10 >= total * 8 && pureC17 > pureC16) {
            if (pureC17 != total) warnings.add("部分条目($pureC17/$total)呈现纯 C17 系统特征，请确认底包未被混刷")
            return ImageAssessment(Lineage.SUN_C17_300, Confidence.HIGH, true, hasJzmod, sourceLabel, evidence, warnings)
        }

        if (isSunFamily) {
            warnings.add("Sun 平台但版本结构特征混杂或未匹配，快充默认锁定；如确认系统代次可在上方手动选择标尺")
            return ImageAssessment(Lineage.UNKNOWN, Confidence.MEDIUM, true, hasJzmod, sourceLabel, evidence, warnings)
        }
        warnings.add("项目号不属于本机 Sun 系列（0x6018/0x605e/0x605f），不按本机快充配方写入")
        return ImageAssessment(Lineage.UNKNOWN, Confidence.UNKNOWN, false, hasJzmod, sourceLabel, evidence, warnings)
    }
}
