package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The device-detection probes are merged into one shell; verify the pure script/parsing helpers. */
class DeviceProbeTest {
    @Test
    fun parsesEveryMarkerInOrder() {
        val text = "@@PART=yes\n" +
            "@@CMDLINE=console=ttyMSM0 msm_drm.dsi_display0=dsi_ab849_36_02_0a_vid PcbVersion-0x10\n" +
            "@@BT=AB849\n" +
            "@@UV=2985\n"
        val r = parseDeviceProbeRaw(text)
        assertTrue(r.hasPart)
        assertEquals(
            "console=ttyMSM0 msm_drm.dsi_display0=dsi_ab849_36_02_0a_vid PcbVersion-0x10",
            r.cmdline,
        )
        assertEquals("AB849", r.batteryType)
        assertEquals("2985", r.vbatUv)
    }

    @Test
    fun missingMarkersLeaveEmptyValues() {
        val r = parseDeviceProbeRaw("garbage line\n@@PART=no\n")
        assertFalse(r.hasPart)
        assertEquals("", r.cmdline)
        assertEquals("", r.batteryType)
        assertEquals("", r.vbatUv)
    }

    @Test
    fun scriptCarriesEveryMarkerAndSkipsBatteryWhenNotRoot() {
        val full = deviceProbeScript("/dev/block/by-name/dtbo_a", includeBattery = true)
        for (marker in listOf("@@PART=", "@@CMDLINE=", "@@BT=", "@@UV=")) {
            assertTrue("script missing $marker", full.contains(marker))
        }
        assertTrue(full.contains("'/dev/block/by-name/dtbo_a'"))

        val noBattery = deviceProbeScript("/dev/block/by-name/dtbo_b", includeBattery = false)
        assertTrue(noBattery.contains("@@PART="))
        assertTrue(noBattery.contains("@@CMDLINE="))
        assertFalse(noBattery.contains("@@BT="))
        assertFalse(noBattery.contains("@@UV="))
    }

    @Test
    fun mergedCmdlineFeedsPanelAndPcbParsers() {
        val text = "@@PART=yes\n" +
            "@@CMDLINE=androidboot.slot_suffix=_a msm_drm.dsi_display0=dsi_ab849_36_02_0a_vid:cfg PcbVersion-0x2a\n" +
            "@@BT=\n@@UV=\n"
        val r = parseDeviceProbeRaw(text)
        val panel = Regex("(?:^|\\s)msm_drm\\.dsi_display0=([^:\\s]+)").find(r.cmdline)?.groupValues?.get(1)
        assertEquals("dsi_ab849_36_02_0a_vid", panel)
        val pcb = Regex("PcbVersion-0x([0-9a-fA-F]+)").find(r.cmdline)?.groupValues?.get(1)?.toLongOrNull(16)
        assertEquals(0x2aL, pcb)
        assertEquals("", r.batteryType)
        assertNull(r.vbatUv.toIntOrNull())
    }
}
