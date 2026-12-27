package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BootStateTest {
    private val realDeviceBootConfig = """
        androidboot.prjname = "24600"
        androidboot.dtbo_idx = "2"
        androidboot.verifiedbootstate = "orange"
        androidboot.vbmeta.device_state = "unlocked"
        androidboot.slot_suffix = "_a"
    """.trimIndent()

    private val spoofedProps = mapOf(
        "ro.boot.verifiedbootstate" to "green",
        "ro.boot.vbmeta.device_state" to "locked",
        "ro.boot.flash.locked" to "1",
        "ro.boot.prjname" to "24600",
        "ro.boot.dtbo_idx" to "2",
        "ro.boot.slot_suffix" to "_a",
    )

    @Test
    fun bootconfigWinsOverSpoofedRootProps() {
        val lookups = mutableListOf<String>()
        val state = bootStateFrom(realDeviceBootConfig) {
            lookups.add(it)
            spoofedProps[it] ?: "-"
        }
        assertTrue(lookups.isEmpty())
        assertEquals("orange", state.verifiedBootState)
        assertEquals("unlocked", state.deviceState)
        assertEquals("bootconfig", state.source)
        assertEquals("2", state.dtboIdx)
        assertEquals("24600", state.prjname)
        assertEquals("_a", state.slotSuffix)
        assertTrue(state.isUnlockedOrange)
    }

    @Test
    fun lockedBootconfigBlocksFlashingEvenIfPropsClaimOrange() {
        val cfg = """
            androidboot.verifiedbootstate = "green"
            androidboot.vbmeta.device_state = "locked"
        """.trimIndent()
        val props = mapOf(
            "ro.boot.verifiedbootstate" to "orange",
            "ro.boot.vbmeta.device_state" to "unlocked",
        )
        val state = bootStateFrom(cfg) { props[it] ?: "-" }
        assertFalse(state.isUnlockedOrange)
        assertEquals("bootconfig", state.source)
    }

    @Test
    fun missingBootconfigFallsBackToProps() {
        val props = mapOf(
            "ro.boot.verifiedbootstate" to "orange",
            "ro.boot.vbmeta.device_state" to "unlocked",
        )
        val state = bootStateFrom("") {
            check(it != "ro.boot.flash.locked") { "Valid device state already provided by vbmeta" }
            props[it] ?: "-"
        }
        assertEquals("prop", state.source)
        assertTrue(state.isUnlockedOrange)
    }

    @Test
    fun lockPropIsFallbackWhenDeviceStatePropMissing() {
        val props = mapOf(
            "ro.boot.verifiedbootstate" to "orange",
            "ro.boot.flash.locked" to "0",
        )
        val state = bootStateFrom("") { props[it] ?: "-" }
        assertEquals("unlocked", state.deviceState)
        assertTrue(state.isUnlockedOrange)
    }

    @Test
    fun activeSlotResolvesOnlyAOrBAndNeverFallsBackToA() {
        assertEquals("a", activeSlotFrom("_a"))
        assertEquals("b", activeSlotFrom(" b "))
        assertEquals("a", activeSlotFrom("a"))
        assertNull(activeSlotFrom(null))
        assertNull(activeSlotFrom(""))
        assertNull(activeSlotFrom("(无)"))
        assertNull(activeSlotFrom("_c"))
        assertNull(activeSlotFrom("slot_a"))
    }
}
