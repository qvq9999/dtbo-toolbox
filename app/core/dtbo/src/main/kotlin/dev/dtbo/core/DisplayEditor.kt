package dev.dtbo.core

/**
 * Experimental refresh-rate editing for firmware-verified panel profiles.
 *
 * Both workspace DTBO generations use the same kernel schema (a panel node with
 * `qcom,mdss-dsi-display-timings/timing@*` children), but different panel names:
 *  - Sun / c17-300 (6 entries): AB849 P1 A0022 (runtime panel).
 *  - Older volcano/Prado layout (10 entries): AA613 P3 A0034 and P7 A0034.
 *
 * When [autoDiscover] is enabled, the runtime panel is used only if that exact panel node exists
 * in the selected DTBO entry. For a foreign/offline image without the runtime panel, only the
 * explicitly whitelisted profiles present in that entry are selected. Every other panel remains
 * byte-for-byte untouched.
 *
 * c17 / AB849: the 144 Hz profile is added as a complete clone of the native `timing@sa_fhd_120`
 * child (commands, PHY timings and property order copied byte-for-byte). Only framerate, pixel
 * clock, the ADFR max-fps entry and the new unique cell-index differ. The native 120 Hz timings
 * stay untouched and remain the fallback; an image that already carries a 144 Hz timing is left
 * unchanged instead of stacking another profile. This additive layout follows the statically
 * inspected third-party c17 image, which uses an independent `timing@sa_fhd_144` node.
 *
 * Older AA613 panels keep the original in-place behaviour (only existing 120 Hz timing children
 * are edited, clock scaled by target/120). Panel command/PHY tables are never rewritten. This is
 * an experimental firmware edit, not a guarantee that the DDIC or panel hardware accepts 144 Hz.
 */
object DisplayEditor {
    const val PANEL_AB849_A0022 = "qcom,mdss_dsi_panel_AB849_P_1_A0022_dsc_cmd"
    const val PANEL_AA613_P3_A0034 = "qcom,mdss_dsi_panel_AA613_P_3_A0034_dsc_vid"
    const val PANEL_AA613_P7_A0034 = "qcom,mdss_dsi_panel_AA613_P_7_A0034_dsc_vid"
    private const val BASE_HZ = 120
    private const val TIMINGS = "qcom,mdss-dsi-display-timings"
    private const val AB849_144_TIMING = "timing@sa_fhd_144"
    private const val AB849_TEMPLATE_TIMING = "timing@sa_fhd_120"

    /**
     * Clock factor observed for the additive 144 Hz timing in the finished c17 image:
     * 1,349,683,200 / 1,113,600,000 = 1.212 (not the legacy 1.2 used for AA613).
     */
    private const val AB849_144_CLOCK_SCALE = 1.212

    /** Whitelisted full node names mapped to the hardware profile shown in the tuning page. */
    private val WHITELIST = linkedMapOf(
        PANEL_AB849_A0022 to "AB849 P1 A0022",
        PANEL_AA613_P3_A0034 to "AA613 P3 A0034",
        PANEL_AA613_P7_A0034 to "AA613 P7 A0034",
    )

    fun isWhitelisted(panelName: String?): Boolean = panelName != null && panelName in WHITELIST
    fun profileFor(panelName: String?): String? = WHITELIST[panelName]

    /** The rich panel node (with display-timings children), ignoring the __local_fixups__ mirror. */
    fun activePanel(blob: FdtBlob, panelName: String): FdtNode? =
        blob.root.walk().map { it.second }.filter { it.name == panelName }
            .maxByOrNull { it.child(TIMINGS)?.children?.size ?: 0 }
            ?.takeIf { it.child(TIMINGS) != null }

    private fun has120(panel: FdtNode): Boolean =
        panel.child(TIMINGS)?.children?.any {
            it.prop("qcom,mdss-dsi-panel-framerate")?.value?.takeIf { v -> v.size == 4 }?.beU32() == BASE_HZ.toLong()
        } == true

    /** Whitelisted panel profiles that actually occur in [blob] and contain a native 120 Hz timing. */
    fun supportedPanels(blob: FdtBlob): List<String> {
        val found = LinkedHashSet<String>()
        for ((_, node) in blob.root.walk()) {
            if (node.name in WHITELIST && node.child(TIMINGS) != null && has120(node)) found.add(node.name)
        }
        return found.toList()
    }

    /**
     * [targets] are the exact panel nodes that may be edited. [profiles] are their short hardware
     * labels. [usedFallback] means the runtime panel was absent and targets came from the DTBO.
     */
    data class RefreshSupport(
        val panelName: String?, val found: Boolean, val has120: Boolean, val whitelisted: Boolean,
        val targets: List<String> = emptyList(), val profiles: List<String> = emptyList(),
        val usedFallback: Boolean = false,
    )

    fun scan(blob: FdtBlob, panelName: String?, autoDiscover: Boolean = false): RefreshSupport {
        if (panelName != null) {
            val panel = activePanel(blob, panelName)
            if (panel != null) {
                val has120 = has120(panel)
                val ok = isWhitelisted(panelName)
                return RefreshSupport(
                    panelName, true, has120, ok,
                    targets = if (ok && has120) listOf(panelName) else emptyList(),
                    profiles = listOf(profileFor(panelName) ?: panelName.removePrefix("qcom,mdss_dsi_")),
                )
            }
        }
        if (!autoDiscover) return RefreshSupport(panelName, false, false, false)

        val candidates = blob.root.walk().map { it.second }.filter { it.child(TIMINGS) != null }.distinctBy { it.name }.toList()
        val supported = candidates.filter { it.name in WHITELIST && has120(it) }.map { it.name }
        if (supported.isNotEmpty()) {
            return RefreshSupport(
                supported.first(), true, true, true,
                targets = supported, profiles = supported.mapNotNull { profileFor(it) }, usedFallback = true,
            )
        }
        val any120 = candidates.filter { has120(it) }.map { it.name }
        if (any120.isNotEmpty()) {
            return RefreshSupport(
                any120.first(), true, true, false, profiles = any120.take(3).map { profileFor(it) ?: it.removePrefix("qcom,mdss_dsi_") },
                usedFallback = true,
            )
        }
        return RefreshSupport(panelName, false, false, false, usedFallback = true)
    }

    private fun u32Prop(node: FdtNode, name: String): Long? =
        node.prop(name)?.value?.takeIf { it.size == 4 }?.beU32()

    /** First non-negative cell-index not used by any sibling timing. */
    private fun firstFreeCellIndex(timings: FdtNode): Long {
        val used = timings.children.mapNotNull { u32Prop(it, "cell-index") }.toSet()
        var candidate = 0L
        while (candidate in used) candidate++
        return candidate
    }

    /**
     * Add an independent 144 Hz timing to the AB849 panel instead of overwriting its native 120 Hz
     * timings. Validation happens before any mutation, so a missing/invalid template or ADFR table
     * leaves the blob and [changes] untouched. Returns 1 when the 144 Hz timing is present after
     * the call (newly cloned or already present), 0 when the template is unusable.
     */
    private fun addAb849144(blob: FdtBlob, panelName: String, changes: MutableList<Change>): Int {
        val panel = activePanel(blob, panelName) ?: return 0
        val timings = panel.child(TIMINGS) ?: return 0

        // Idempotency: the finished third-party image already ships timing@sa_fhd_144. Never add a
        // second 144 Hz profile on top of an existing one (whatever its node name is).
        if (timings.children.any { u32Prop(it, "qcom,mdss-dsi-panel-framerate") == 144L }) return 1
        // A non-144 node occupying the target name is a layout conflict, not something to overwrite.
        if (timings.child(AB849_144_TIMING) != null) return 0

        val template = timings.child(AB849_TEMPLATE_TIMING) ?: return 0
        if (u32Prop(template, "qcom,mdss-dsi-panel-framerate") != BASE_HZ.toLong()) return 0
        val clockProp = template.prop("qcom,mdss-dsi-panel-clockrate") ?: return 0
        if (clockProp.value.size != 4) return 0
        val oldClock = clockProp.value.beU32()
        if (oldClock !in 100_000_000L..3_000_000_000L) return 0
        if (template.prop("cell-index")?.value?.size != 4) return 0
        val newClock = Math.round(oldClock * AB849_144_CLOCK_SCALE)
        if (newClock !in 1L..0xffffffffL) return 0

        val mapProp = template.prop("oplus,adfr-min-fps-mapping-table")
        var oldMap: List<Long>? = null
        if (mapProp != null) {
            if (mapProp.value.size % 4 != 0 || mapProp.value.isEmpty()) return 0
            oldMap = mapProp.value.u32s()
            if (oldMap.firstOrNull() != BASE_HZ.toLong()) return 0
        }
        val newMap = oldMap?.toMutableList()?.also { it[0] = 144L }
        val newCell = firstFreeCellIndex(timings)
        if (newCell > 0xffffffffL) return 0

        // Clone only after every check passed: properties keep their template order and every
        // unmodified byte (DSI command/state tables, PHY timings, porches, ...) is copied as-is.
        val copied = template.deepCopy()
        val clone = FdtNode(AB849_144_TIMING)
        clone.props.addAll(copied.props)
        clone.children.addAll(copied.children)
        clone.prop("qcom,mdss-dsi-panel-framerate")!!.value = u32Bytes(144L)
        clone.prop("qcom,mdss-dsi-panel-clockrate")!!.value = u32Bytes(newClock)
        clone.prop("cell-index")!!.value = u32Bytes(newCell)
        if (mapProp != null && newMap != null) {
            clone.prop(mapProp.name)!!.value = newMap.flatMap { u32Bytes(it).asIterable() }.toByteArray()
        }
        timings.children.add(clone)

        val shortPath = "/panel_AB849_P_1_A0022_dsc_cmd/$AB849_144_TIMING"
        changes.add(Change("屏幕超频", shortPath, "qcom,mdss-dsi-panel-framerate", "(无)", "144 Hz"))
        changes.add(Change("屏幕超频", shortPath, "qcom,mdss-dsi-panel-clockrate", "(无)", "0x%x".format(newClock)))
        changes.add(Change("屏幕超频", shortPath, "cell-index", "(无)", newCell.toString()))
        if (mapProp != null && newMap != null) {
            changes.add(Change("屏幕超频", shortPath, mapProp.name, "(无)", newMap.joinToString(" ")))
        }
        return 1
    }

    /**
     * Apply the experimental overclock to [targetHz] (only 144 is accepted today). Returns the
     * number of timing nodes changed across the resolved panel targets. With [autoDiscover] the
     * app can resolve an offline image whose panel differs from the running device; strict callers
     * keep the original exact-name behavior.
     */
    fun overclock(blob: FdtBlob, panelName: String?, targetHz: Int, changes: MutableList<Change>, autoDiscover: Boolean = false): Int {
        require(targetHz == 144 || targetHz == BASE_HZ) { "仅支持原厂 120Hz 或实验 144Hz" }
        if (targetHz == BASE_HZ) return 0
        val support = scan(blob, panelName, autoDiscover)
        if (!support.whitelisted) return 0
        if (support.targets.isNotEmpty() && support.targets.all { it == PANEL_AB849_A0022 }) {
            return addAb849144(blob, PANEL_AB849_A0022, changes)
        }
        val ratio = targetHz.toDouble() / BASE_HZ
        data class TimingEdit(
            val timing: FdtNode,
            val clock: FdtProperty,
            val oldClock: Long,
            val newClock: Long,
            val map: FdtProperty?,
            val oldMap: List<Long>?,
            val newMap: List<Long>?,
            val shortPath: String,
        )
        val edits = ArrayList<TimingEdit>()
        // Validate every target timing first. A missing/invalid clock or an unexpected ADFR table
        // aborts the whole overclock instead of writing fps=144 with an untouched clock/map.
        for (targetName in support.targets) {
            val panel = activePanel(blob, targetName) ?: continue
            val timings = panel.child(TIMINGS) ?: continue
            val shortPath = "/${targetName.removePrefix("qcom,mdss_dsi_")}"
            for (t in timings.children) {
                val fps = t.prop("qcom,mdss-dsi-panel-framerate") ?: continue
                if (fps.value.size != 4 || fps.value.beU32() != BASE_HZ.toLong()) continue
                val clockProp = t.prop("qcom,mdss-dsi-panel-clockrate") ?: return 0
                if (clockProp.value.size != 4) return 0
                val oldClock = clockProp.value.beU32()
                if (oldClock !in 100_000_000L..3_000_000_000L) return 0
                val newClock = Math.round(oldClock * ratio)
                if (newClock !in 1L..0xffffffffL) return 0
                val map = t.prop("oplus,adfr-min-fps-mapping-table")
                var oldMap: List<Long>? = null
                var newMap: List<Long>? = null
                if (map != null) {
                    if (map.value.size % 4 != 0 || map.value.isEmpty()) return 0
                    oldMap = map.value.u32s()
                    if (oldMap.firstOrNull() != BASE_HZ.toLong()) return 0
                    newMap = oldMap.toMutableList().also { it[0] = targetHz.toLong() }
                }
                edits.add(TimingEdit(t, clockProp, oldClock, newClock, map, oldMap, newMap, shortPath))
            }
        }
        for (edit in edits) {
            val t = edit.timing
            t.prop("qcom,mdss-dsi-panel-framerate")!!.value = u32Bytes(targetHz.toLong())
            changes.add(Change("屏幕超频", "${edit.shortPath}/${t.name}", "qcom,mdss-dsi-panel-framerate", "120 Hz", "$targetHz Hz"))
            edit.clock.value = u32Bytes(edit.newClock)
            changes.add(Change("屏幕超频", "${edit.shortPath}/${t.name}", "qcom,mdss-dsi-panel-clockrate", "0x%x".format(edit.oldClock), "0x%x".format(edit.newClock)))
            if (edit.map != null && edit.oldMap != null && edit.newMap != null) {
                edit.map.value = edit.newMap.flatMap { u32Bytes(it).asIterable() }.toByteArray()
                changes.add(Change("屏幕超频", "${edit.shortPath}/${t.name}", "oplus,adfr-min-fps-mapping-table", edit.oldMap.joinToString(" "), edit.newMap.joinToString(" ")))
            }
        }
        return edits.size
    }
}
