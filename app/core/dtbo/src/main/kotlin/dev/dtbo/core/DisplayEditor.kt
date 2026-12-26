package dev.dtbo.core

import java.util.Base64

/**
 * Refresh-rate timing options. Only the AB849 P1 A0022 panel is whitelisted;
 * legacy AA613 and all other panels are read-only/refused.
 *
 * 120 Hz (and targetHz=0) keeps the official stock timing unchanged. Third-party options
 * 144 / 165 / 175 build cumulative timing sets from the stock source nodes (keeping commands,
 * PHY timings and property order) with the extended endpoint overrides; 175 produces the
 * complete five-timing layout.
 */
object DisplayEditor {
const val PANEL_AB849_A0022 = "qcom,mdss_dsi_panel_AB849_P_1_A0022_dsc_cmd"
    private const val BASE_HZ = 120
    private const val MAX_HZ = 175
    private const val TIMINGS = "qcom,mdss-dsi-display-timings"

    private val WHITELIST = linkedMapOf(PANEL_AB849_A0022 to "AB849 P1 A0022")
    /**
     * Vendor-validated fps→clockrate anchors. Custom 121..175Hz values interpolate between these
     * (not a single ratio: 144 is ×1.212, 165 ×1.375, 175 is capped at 1.6GHz).
     */
    private val CLOCK_ANCHORS = listOf(
        120 to 1_123_622_400L, 144 to 1_349_683_200L,
        165 to 1_531_200_000L, 175 to 1_600_000_000L,
    )
    private val b64Cache = HashMap<String, ByteArray>()

    /** Stock source timing anchors: normalize current (possibly tuned) source before cloning. */
    private val SOURCE_BASELINE = mapOf(
        "timing@sa_fhd_120" to listOf(
            "qcom,mdss-dsi-panel-framerate" to u32Bytes(120),
            "qcom,mdss-dsi-panel-clockrate" to u32Bytes(1_113_600_000L),
            "cell-index" to u32Bytes(1),
            "qcom,mdss-dsi-h-sync-skew" to u32Bytes(0),
        ),
        "timing@sa_fhd_60" to listOf(
            "qcom,mdss-dsi-panel-framerate" to u32Bytes(60),
            "qcom,mdss-dsi-panel-clockrate" to u32Bytes(1_113_600_000L),
            "cell-index" to u32Bytes(0),
            "qcom,mdss-dsi-h-sync-skew" to u32Bytes(1),
            "oplus,apollo-panel-async-bl-delay" to u32Bytes(9000),
            "oplus,apollo-panel-vsync-width" to u32Bytes(9000),
        ),
    )

    fun isWhitelisted(panelName: String?): Boolean = panelName != null && panelName in WHITELIST
    fun profileFor(panelName: String?): String? = WHITELIST[panelName]

    fun activePanel(blob: FdtBlob, panelName: String): FdtNode? =
        blob.root.walk().map { it.second }.filter { it.name == panelName }
            .maxByOrNull { it.child(TIMINGS)?.children?.size ?: 0 }
            ?.takeIf { it.child(TIMINGS) != null }

    private fun has120(panel: FdtNode): Boolean =
        panel.child(TIMINGS)?.children?.any {
            it.prop("qcom,mdss-dsi-panel-framerate")?.value?.takeIf { v -> v.size == 4 }?.beU32() == BASE_HZ.toLong()
        } == true

    /**
     * Highest timing fps already present in the whitelisted active panel. 0 means the official
     * 120Hz default (or an unsupported panel), 144/165/175 mean the image already carries that
     * third-party extension set and the modify page must preselect it.
     */
    fun currentRefreshHz(blob: FdtBlob, panelName: String?): Int {
        if (panelName == null || !isWhitelisted(panelName)) return 0
        val panel = activePanel(blob, panelName) ?: return 0
        if (!has120(panel)) return 0
        val top = panel.child(TIMINGS)?.children
            ?.mapNotNull { it.prop("qcom,mdss-dsi-panel-framerate")?.value?.takeIf { v -> v.size == 4 }?.beU32() }
            ?.maxOrNull() ?: return 0
        // Any extension timing above 120Hz (including a custom value like 170) preselects.
        return top.toInt().takeIf { it in (BASE_HZ + 1)..MAX_HZ } ?: 0
    }

    fun supportedPanels(blob: FdtBlob): List<String> {
        val found = LinkedHashSet<String>()
        for ((_, node) in blob.root.walk()) {
            if (node.name in WHITELIST && node.child(TIMINGS) != null && has120(node)) found.add(node.name)
        }
        return found.toList()
    }

    data class RefreshSupport(
        val panelName: String?, val found: Boolean, val has120: Boolean, val whitelisted: Boolean,
        val targets: List<String> = emptyList(), val profiles: List<String> = emptyList(),
        val usedFallback: Boolean = false,
    )

    fun scan(blob: FdtBlob, panelName: String?, autoDiscover: Boolean = false): RefreshSupport {
        if (panelName != null) {
            val panel = activePanel(blob, panelName)
            if (panel != null) {
                val has120 = has120(panel); val ok = isWhitelisted(panelName)
                return RefreshSupport(
                    panelName, true, has120, ok,
                    targets = if (ok && has120) listOf(panelName) else emptyList(),
                    profiles = if (ok) listOf(profileFor(panelName) ?: "AB849 P1 A0022") else listOf(panelName),
                )
            }
        }
        if (!autoDiscover) return RefreshSupport(panelName, false, false, false)
        val supported = blob.root.walk().map { it.second }.filter { it.name in WHITELIST && it.child(TIMINGS) != null && has120(it) }.map { it.name }.distinct().toList()
        if (supported.isNotEmpty()) return RefreshSupport(
            supported.first(), true, true, true, targets = supported,
            profiles = supported.map { profileFor(it) ?: "AB849 P1 A0022" }, usedFallback = true,
        )
        val any = blob.root.walk().map { it.second }.filter { it.child(TIMINGS) != null }.map { it.name }.distinct().toList()
        if (any.isNotEmpty()) return RefreshSupport(any.first(), true, has120(activePanel(blob, any.first())!!), false, profiles = any.take(3), usedFallback = true)
        return RefreshSupport(panelName, false, false, false, usedFallback = true)
    }

    private fun b64(s: String): ByteArray = b64Cache.getOrPut(s) { Base64.getDecoder().decode(s) }

    private fun setProp(node: FdtNode, name: String, value: ByteArray) {
        val p = node.prop(name)
        if (p != null) p.value = value.copyOf() else node.props.add(FdtProperty(name, value.copyOf()))
    }

    private fun sameTiming(a: FdtNode, b: FdtNode): Boolean {
        if (a.name != b.name) return false
        val pa = a.props.filter { it.name != "phandle" }.associate { it.name to it.value }
        val pb = b.props.filter { it.name != "phandle" }.associate { it.name to it.value }
        if (pa.keys != pb.keys) return false
        return pa.all { (k, v) -> pb[k]!!.contentEquals(v) }
    }

    /** Piecewise-linear clockrate for an arbitrary fps, anchored on the vendor-validated points. */
    private fun clockForHz(hz: Int): Long {
        if (hz <= CLOCK_ANCHORS.first().first) return CLOCK_ANCHORS.first().second
        if (hz >= CLOCK_ANCHORS.last().first) return CLOCK_ANCHORS.last().second
        for (i in 1 until CLOCK_ANCHORS.size) {
            val (f0, c0) = CLOCK_ANCHORS[i - 1]
            val (f1, c1) = CLOCK_ANCHORS[i]
            if (hz <= f1) {
                val t = (hz - f0).toDouble() / (f1 - f0)
                return Math.round(c0 + (c1 - c0) * t)
            }
        }
        return CLOCK_ANCHORS.last().second
    }

    /**
     * Build a custom timing node by cloning the 120Hz source (keeping DSI commands / PHY / porch /
     * DSC), then overriding framerate, clockrate, ADFR mapping and h-sync-skew. cell-index is
     * assigned by the caller from the free set.
     */
    private fun buildCustomTiming(dt: FdtNode, hz: Int): FdtNode? {
        val src = dt.child("timing@sa_fhd_120") ?: return null
        val copied = src.deepCopy()
        val node = FdtNode("timing@sa_fhd_$hz")
        node.props.addAll(copied.props); node.children.addAll(copied.children)
        for ((nm, vb) in SOURCE_BASELINE["timing@sa_fhd_120"].orEmpty()) setProp(node, nm, vb)
        setProp(node, "qcom,mdss-dsi-panel-framerate", u32Bytes(hz.toLong()))
        setProp(node, "qcom,mdss-dsi-panel-clockrate", u32Bytes(clockForHz(hz)))
        val adfr = ByteArray(12)
        System.arraycopy(u32Bytes(hz.toLong()), 0, adfr, 0, 4)
        System.arraycopy(u32Bytes(10), 0, adfr, 4, 4)
        System.arraycopy(u32Bytes(1), 0, adfr, 8, 4)
        setProp(node, "oplus,adfr-min-fps-mapping-table", adfr)
        setProp(node, "qcom,mdss-dsi-h-sync-skew", u32Bytes(1))
        return node
    }

    private fun applyAb849ProductMode(blob: FdtBlob, panelName: String, targetHz: Int, changes: MutableList<Change>): Int {
        val panel = activePanel(blob, panelName) ?: return 0
        val dt = panel.child(TIMINGS) ?: return 0

        // Build and validate all source nodes before any mutation.
        val builtAll = ArrayList<Pair<Int, FdtNode>>()
        for (spec in ReplicaProductData.displayTimings) {
            val src = dt.child(spec.sourceName) ?: dt.child(spec.targetName) ?: return 0
            val srcFps = src.prop("qcom,mdss-dsi-panel-framerate") ?: return 0
            val srcClk = src.prop("qcom,mdss-dsi-panel-clockrate") ?: return 0
            if (srcFps.value.size != 4 || srcClk.value.size != 4) return 0
            val copied = src.deepCopy()
            val node = FdtNode(spec.targetName)
            node.props.addAll(copied.props); node.children.addAll(copied.children)
            for ((nm, vb) in SOURCE_BASELINE[spec.sourceName].orEmpty()) setProp(node, nm, vb)
            if (spec.removed.isNotEmpty()) node.props.removeAll { it.name in spec.removed }
            for ((nm, vb) in spec.overrides) setProp(node, nm, b64(vb))
            val fps = node.prop("qcom,mdss-dsi-panel-framerate")?.value?.takeIf { it.size == 4 }?.beU32() ?: return 0
            if (fps != spec.fps.toLong()) return 0
            builtAll.add(spec.fps to node)
        }
        // Custom Hz (not a fixed vendor endpoint): build an interpolated timing and prepend it.
        val hasFixed = ReplicaProductData.displayTimings.any { it.fps == targetHz }
        val custom: FdtNode? = if (!hasFixed && targetHz in (BASE_HZ + 1)..MAX_HZ) buildCustomTiming(dt, targetHz) else null
        if (!hasFixed && custom == null) return 0
        val desired = ArrayList<FdtNode>()
        if (custom != null) desired.add(custom)
        desired.addAll(builtAll.filter { it.first <= targetHz }.map { it.second })
        if (custom != null) {
            val used = HashSet<Long>()
            for (n in desired) if (n !== custom) n.prop("cell-index")?.value?.takeIf { it.size == 4 }?.beU32()?.let { used.add(it) }
            var idx = 2L
            while (idx in used) idx++
            setProp(custom, "cell-index", u32Bytes(idx))
        }
        val variantNames = setOf(panel.name, panel.name + "_t0evt", panel.name + "_bigdc", panel.name + "_smalldc")
        val targetPanels = blob.root.walk().map { it.second }
            .filter { it.name in variantNames && it.child(TIMINGS) != null }.toList()

        val currentNames = dt.children.map { it.name }
        val desiredNames = desired.map { it.name }
        val timingsAlready = currentNames == desiredNames && dt.children.zip(desired).all { (a, b) -> sameTiming(a, b) }
        val backlightAlready = targetPanels.all { p -> ReplicaProductData.displayPanelPropRemovals.none { p.prop(it) != null } }
        if (timingsAlready && backlightAlready) return desired.size

        val oldNames = currentNames.joinToString(",")
        dt.children.clear(); dt.children.addAll(desired)
        var removedBacklight = 0
        for (p in targetPanels) {
            for (rp in ReplicaProductData.displayPanelPropRemovals) {
                if (p.prop(rp) != null) { p.props.removeAll { it.name == rp }; removedBacklight++ }
            }
        }
        changes.add(Change("屏幕超频", "/display/product_timings", "product_timing_set", oldNames, "${targetHz}Hz: " + desiredNames.joinToString(",")))
        if (removedBacklight > 0) changes.add(Change("屏幕超频", "/display/backlight_check", "oplus,panel_backlight_check_disable", "存在", "移除 $removedBacklight 处"))
        return desired.size
    }

    private fun stockTimingNodes(): List<FdtNode> = ReplicaDisplayStockData.timings.map { spec ->
        FdtNode(spec.name).apply {
            for ((name, value) in spec.props) props.add(FdtProperty(name, b64(value).copyOf()))
        }
    }

    /** Reinsert the empty stock backlight-check property at its original position. */
    private fun restoreBacklightCheck(panel: FdtNode): Boolean {
        val name = ReplicaDisplayStockData.BACKLIGHT_CHECK_DISABLE
        if (panel.prop(name) != null) return false
        val prop = FdtProperty(name, ByteArray(0))
        val at = panel.props.indexOfFirst { it.name == ReplicaDisplayStockData.BACKLIGHT_CHECK_ANCHOR }
        if (at >= 0) panel.props.add(at, prop) else panel.props.add(prop)
        return true
    }

    /**
     * Restore the official AB849 P1 A0022 120Hz layout (timing@sa_fhd_60 / timing@sa_fhd_120 /
     * timing@oa_fhd_120) and the backlight-check property removed by the extension sets.
     * A stock image is already in this state (no-op); a product or previously overclocked image
     * gets real edits, so choosing "默认" actually removes the overclock instead of ignoring it.
     */
    @JvmOverloads
    fun restoreStock(
        blob: FdtBlob, panelName: String?, changes: MutableList<Change>, autoDiscover: Boolean = false,
        restoreBacklightProp: Boolean = true,
    ): Int {
        val support = scan(blob, panelName, autoDiscover)
        if (!support.whitelisted) return 0
        if (support.targets.isEmpty() || !support.targets.all { it == PANEL_AB849_A0022 }) return 0
        val panel = activePanel(blob, PANEL_AB849_A0022) ?: return 0
        val dt = panel.child(TIMINGS) ?: return 0
        val baseline = stockTimingNodes()
        if (baseline.isEmpty()) return 0
        val current = dt.children
        val timingsAlready = current.size == baseline.size && current.zip(baseline).all { (a, b) -> sameTiming(a, b) }
        val variantNames = setOf(panel.name, panel.name + "_t0evt", panel.name + "_bigdc", panel.name + "_smalldc")
        val targetPanels = blob.root.walk().map { it.second }
            .filter { it.name in variantNames && it.child(TIMINGS) != null }.toList()
        // Some lineages (e.g. official 16.10.500) never shipped this property; adding it there is not
        // restoring factory data. Only restore it on profiles where stock carries it.
        val missingBacklight = if (restoreBacklightProp) targetPanels.filter { it.prop(ReplicaDisplayStockData.BACKLIGHT_CHECK_DISABLE) == null } else emptyList()
        if (timingsAlready && missingBacklight.isEmpty()) return baseline.size

        val oldNames = current.joinToString(",") { it.name }
        if (!timingsAlready) {
            dt.children.clear()
            dt.children.addAll(baseline)
            changes.add(Change("屏幕超频", "/display/default_timings", "default_timing_set", oldNames, "原厂 120Hz: " + baseline.joinToString(",") { it.name }))
        }
        var restored = 0
        for (p in missingBacklight) if (restoreBacklightCheck(p)) restored++
        if (restored > 0) {
            changes.add(Change("屏幕超频", "/display/backlight_check", ReplicaDisplayStockData.BACKLIGHT_CHECK_DISABLE, "已移除", "恢复原厂属性（$restored 处）"))
        }
        return baseline.size
    }

    /** targetHz: 0/120 = official default untouched; 121..175 = extension sets (fixed or custom). */
    fun overclock(blob: FdtBlob, panelName: String?, targetHz: Int, changes: MutableList<Change>, autoDiscover: Boolean = false): Int {
        require(targetHz == 0 || targetHz in BASE_HZ..MAX_HZ) { "刷新率仅支持 0 或 120–175Hz" }
        if (targetHz == 0 || targetHz == BASE_HZ) return 0
        val support = scan(blob, panelName, autoDiscover)
        if (!support.whitelisted) return 0
        if (support.targets.isEmpty() || !support.targets.all { it == PANEL_AB849_A0022 }) return 0
        return applyAb849ProductMode(blob, PANEL_AB849_A0022, targetHz, changes)
    }
}
