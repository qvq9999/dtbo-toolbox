package dev.dtbo.core

import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.test.Test

class DeviceDumpTest {
    @Test
    fun dumpRealDeviceEntry() {
        val f = File("../../../analysis/device/real-dtbo-a.img")
        assumeTrue("real c17 fixture absent: $f", f.exists())
        val img = DtboImage.parse(f.readBytes())
        println("DEVICE_DUMP entries=${img.entries.size} page=${img.pageSize} footer=${DtboImage.findAvbFooter(f.readBytes())}")
        for (i in img.entries.indices) {
            val b = FdtBlob.parse(img.entries[i].dtBytes)
            println("ENTRY #$i project=${b.root.prop("oplus,project-id")?.value?.beU32()?.let { "0x%x".format(it) }} hw=${b.root.prop("oplus,hw-id")?.value?.u32s()?.joinToString(" ") { "0x%x".format(it) }} hmbird=${b.root.walk().any { (_, n) -> n.name == "oplus,hmbird" }}")
        }
        val idx = 2
        val b = FdtBlob.parse(img.entries[idx].dtBytes)
        val panelName = "qcom,mdss_dsi_panel_AB849_P_1_A0022_dsc_cmd"
        val panelMatches = b.root.walk().filter { (_, n) -> n.name == panelName }.toList()
        println("PANEL_MATCHES " + panelMatches.joinToString(" | ") { (path, n) -> "$path props=${n.props.size} timings=${n.child("qcom,mdss-dsi-display-timings")?.children?.size}" })
        val panel = panelMatches.maxByOrNull { it.second.child("qcom,mdss-dsi-display-timings")?.children?.size ?: 0 }?.second
        println("PANEL_IN_ENTRY_$idx found=${panel != null}")
        if (panel != null) {
            println("PANEL_PROPS_COUNT ${panel.props.size} names=${panel.props.joinToString(",") { it.name }.take(1500)}")
            for (p in panel.props) {
                if (p.name.contains("fps") || p.name.contains("refresh") || p.name.contains("qsync") || p.name.contains("adfr") || p.name.contains("clockrate") || p.name.contains("lcd") || p.name.contains("oplus,dsi-panel") || p.name.contains("panel-name")) println("PANEL_PROP ${p.name} = ${if (p.value.size <= 32) p.value.u32s().joinToString() { "0x%x".format(it) }.ifEmpty { p.value.decodeToString().trimEnd('\u0000') } else "blob(${p.value.size})"}")
            }
            val timings = panel.child("qcom,mdss-dsi-display-timings")
            println("TIMINGS_NODE ${timings?.name} children=${timings?.children?.joinToString(",") { it.name }}")
            for (t in timings?.children ?: emptyList()) {
                println("TIMING ${t.name}")
                println("TIMING_${t.name}_ALL " + t.props.joinToString(" ; ") { p -> p.name + "=" + (if (p.value.size <= 4) p.value.u32s().joinToString("") { "0x%x".format(it) } else "blob(${p.value.size})") })
                for (p in t.props) {
                    val v = if (p.value.size == 4) "0x%x (%d)".format(p.value.beU32(), p.value.beU32()) else if (p.value.size <= 16 && p.value.all { it == 0.toByte() || it in 32..126 }) p.value.decodeToString().trimEnd('\u0000') else "blob(${p.value.size})"
                    if (p.name.contains("fps") || p.name.contains("framerate") || p.name.contains("clockrate") || p.name.contains("transfer-time") || p.name.contains("qsync") || p.name.contains("adfr") || p.name.contains("cell-index") || p.name.contains("min-fps") || p.name.contains("panel-width") || p.name.contains("porch") || p.name.contains("pulse-width") || p.name.contains("panel-height") || p.name.contains("compression") || p.name.contains("timing-switch") || p.name.contains("phy-timings") || p.name.contains("dsc-")) println("  ${p.name} = $v")
                }
            }
        }
        // display fragments/mapping
        for ((path, n) in b.root.walk()) {
            for (p in n.props) {
                if ((p.name.contains("display-fps") || p.name.contains("modem_lte_dsc") || p.name.contains("modem_nr_scg") || p.name.contains("display_cdev")) && p.value.size < 400) println("MAP $path :: ${p.name} = ${p.value.decodeToString().take(220)}")
            }
        }
    }
}
