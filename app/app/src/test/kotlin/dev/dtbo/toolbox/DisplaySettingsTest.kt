package dev.dtbo.toolbox

import org.junit.Assert.*
import org.junit.Test

class DisplaySettingsTest {
    private val original = "120.0\nnull\n120\n60\n1\nUser preferred display mode: null"
    private val target = DisplayModeOption(1, 1080, 2400, 120f)
    private val before = DisplaySettings.decode(original)
    private val requested = DisplaySettings.target(target)
    private val slow = target.copy(modeId = 2, refreshRate = 60f)
    private fun result(out: String = "", code: Int = 0) = ShellResult(code, out.toByteArray(), "")

    // Simulate the SettingsProvider independently from the mode reported by the default display.
    private inner class Device(val initial: DisplaySettings = before, oplus: Boolean = false) {
        var saved: String? = null
        var settings = initial
        var reads = 0
        var elapsed = 0L
        val writes = mutableListOf<String>()
        var afterRead: (DisplaySettings) -> ShellResult = { result(it.encode()) }
        var reject: String? = null
        val transaction = DisplayTransaction(10, { command ->
            if (command == DisplaySettings.readCommand(10)) {
                reads++
                afterRead(settings)
            } else {
                check(saved == initial.encode()) { "write before snapshot" }
                writes += command
                if (command == reject) result(code = 1) else {
                    settings = when (command) {
                        requested.writeCommand(10, false) ->
                            requested.copy(values = requested.values.take(2) + settings.values.drop(2))
                        requested.writeCommand(10) -> requested
                        initial.writeCommand(10) -> initial
                        else -> error("unexpected write")
                    }
                    result()
                }
            }
        }, { saved }, { saved = it; true }, oplus, pause = { elapsed += it })
    }

    @Test fun restoreAbsentValuesWithoutChangingOtherUsers() {
        val snapshot = DisplaySettings.decode(original)
        assertEquals(snapshot, DisplaySettings.decode(snapshot.encode()))
        val command = snapshot.writeCommand(10)
        assertTrue(command.contains("settings --user 10 delete system min_refresh_rate"))
        assertTrue(command.contains("cmd display clear-user-preferred-display-mode 0"))
        assertTrue(DisplaySettings.decode(original.replace("mode: null", "mode: 1080 2400 59.94"))
            .writeCommand(10).contains("set-user-preferred-display-mode 1080 2400 59.94 0"))
        assertTrue(snapshot.equivalent(DisplaySettings.decode(original.replace("120.0", "120"))))
        for (bad in listOf("", original.replace("60", "invalid"), original + " extra", original.drop(5))) {
            assertThrows(IllegalArgumentException::class.java) { DisplaySettings.decode(bad) }
        }
    }

    @Test fun failureToCaptureOrPersistPreventsAnyWrite() {
        for (read in listOf(result("error", 1), result(original))) {
            val transaction = DisplayTransaction(0, { assertEquals(DisplaySettings.readCommand(0), it); read }, { null }, { false })
            assertTrue(transaction.change(target) { target }.contains("未切换"))
        }
        val device = Device()
        assertTrue(device.transaction.change(target) { null }.contains("未切换"))
        assertNull(device.saved)
        assertTrue(device.writes.isEmpty())
    }

    @Test fun standardPathPreservesVendorPolicyAndWaitsForBothReadbacks() {
        val device = Device()
        device.afterRead = {
            when (device.reads) {
                2 -> result(code = 1)
                3 -> result(original)
                else -> result(it.encode())
            }
        }
        val feedback = device.transaction.change(target) { if (device.elapsed < 1100) slow else target }
        assertTrue(feedback, feedback.startsWith("已切换"))
        assertEquals(before.encode(), device.saved)
        assertEquals(before.values.drop(2), device.settings.values.drop(2))
        assertFalse(device.writes.single().contains("oplus_"))
        assertTrue(device.reads >= 5)
    }

    @Test fun oplusFallbackChangesPolicyBeforeBoundsAndToleratesIgnoredVendorKeys() {
        val blank = DisplaySettings.decode("null\nnull\nnull\nnull\nnull\nnull")
        val device = Device(blank, oplus = true)
        device.afterRead = {
            if (device.writes.size == 2) result("120.0\n119.999\nnull\nnull\n1\nUser preferred display mode:  1080  2400\t119.999\r\n")
            else result(it.encode())
        }
        val feedback = device.transaction.change(target) {
            if (device.writes.size == 2 && device.elapsed >= 3500) target.copy(modeId = 3, refreshRate = 119.999f)
            else slow
        }
        assertTrue(feedback, feedback.startsWith("已切换"))
        assertEquals(2, device.writes.size)
        val command = device.writes.last()
        val policy = command.indexOf("settings --user 10 put secure oplus_customize_screen_refresh_rate 0")
        assertTrue(policy >= 0)
        assertTrue(command.indexOf("oplus_customize_peak_refresh_rate 120") > policy)
        assertTrue(command.indexOf("put system min_refresh_rate 120") > policy)
        assertTrue(command.contains("cmd display set-user-preferred-display-mode 1080 2400 120 0"))
        assertFalse(command.contains("SurfaceFlinger"))
        assertTrue(device.transaction.restore().startsWith("已恢复"))
        assertEquals(blank, device.settings)
    }

    @Test fun displayMustActuallySwitchAndStayThereEvenIfSettingsReadBackCorrectly() {
        val device = Device()
        var samples = 0
        val feedback = device.transaction.change(target) { if (++samples == 2) target else slow }
        assertTrue(feedback, feedback.contains(target.label) && feedback.contains(slow.label))
        assertTrue(feedback, feedback.contains("已恢复切换前"))
        assertNull(device.saved)
        assertEquals(before, device.settings)
    }

    @Test fun standardDeviceNeverWritesVendorPolicyDuringSwitchAndRejectsWrongResolution() {
        val device = Device(DisplaySettings.decode("60\n60\nnull\nnull\nnull\nnull"))
        val wrongSize = target.copy(width = 1264, height = 2780)
        val feedback = device.transaction.change(target) { wrongSize }
        assertTrue(feedback, feedback.contains(wrongSize.label))
        assertEquals(2, device.writes.size) // one attempt, then rollback
        assertFalse(device.writes.first().contains("oplus_"))
        assertNull(device.saved)
    }

    @Test fun modeIdentityUsesDimensionsAndRateAndKeepsAdjacentChoicesDistinct() {
        assertFalse(slow.matchesMode(slow.copy(refreshRate = 59.94f)))
        assertTrue(target.matchesMode(target.copy(modeId = 4, refreshRate = 119.999f)))
        assertFalse(target.matchesMode(null))
        assertNotNull(requested.copy(preferred = "1080 2400 90").mismatch(target))
        assertNotNull(requested.copy(preferred = "1264 2780 120").mismatch(target))
        assertNotNull(requested.copy(preferred = "null").mismatch(target))
    }

    @Test fun ignoredNullPreferenceOnlyAllowedForProvenSameSizeRateChange() {
        for (start in listOf(slow, slow.copy(width = 1264, height = 2780), target)) {
            val device = Device()
            device.afterRead = { result(it.copy(preferred = "null").encode()) }
            val feedback = device.transaction.change(target) { if (device.writes.isEmpty()) start else target }
            assertTrue(feedback, feedback.contains("系统未保存显示偏好"))
            assertEquals(feedback, start == slow, feedback.startsWith("已切换"))
            assertEquals(start == slow, device.saved != null)
        }
    }

    @Test fun cannotLoseAnExistingPreferenceOrAcceptAnUnconfirmedRate() {
        val initial = DisplaySettings.target(slow)
        for (originalSettings in listOf(initial, before)) {
            val device = Device(originalSettings)
            device.afterRead = {
                if (it == originalSettings) result(it.encode())
                else result(it.copy(preferred = "null").encode())
            }
            val feedback = device.transaction.change(target) { slow }
            assertTrue(feedback, feedback.contains("已恢复切换前"))
            assertEquals(originalSettings, device.settings)
        }
    }

    @Test fun overwrittenRatesAfterAnInitialMatchMustRollBack() {
        val device = Device()
        device.afterRead = {
            if (device.reads > 2 && it != before) result(it.copy(values = listOf("120", "60") + it.values.drop(2)).encode())
            else result(it.encode())
        }
        val feedback = device.transaction.change(target) { target }
        assertTrue(feedback, feedback.contains("最低刷新率") && feedback.contains("60Hz"))
        assertNull(device.saved)
        assertEquals(before, device.settings)
    }

    @Test fun failedCommandAndUnreadableSettingsDoNotTriggerMoreAttempts() {
        for (rejectWrite in listOf(true, false)) {
            val device = Device()
            if (rejectWrite) device.reject = requested.writeCommand(10, false)
            else device.afterRead = { if (it == before) result(it.encode()) else result("bad output") }
            val feedback = device.transaction.change(target) { check(device.writes.isEmpty()); slow }
            assertTrue(feedback, feedback.contains(if (rejectWrite) "写入失败" else "无法回读"))
            assertEquals(2, device.writes.size)
            assertNull(device.saved)
        }
    }

    @Test fun failedWriteIdentifiesTheSettingWithoutEchoingShellOutput() {
        val command = requested.writeCommand(10)
        val fields = listOf("peak_refresh_rate", "min_refresh_rate", "oplus_customize_peak_refresh_rate",
            "oplus_customize_min_refresh_rate", "oplus_customize_screen_refresh_rate")
        fields.forEachIndexed { i, field ->
            val code = 41 + i
            assertTrue(command.contains(" $field ${requested.values[i]} || failed=$code;"))
            assertTrue(DisplaySettings.writeFailure(code).startsWith(field))
        }
        assertTrue(DisplaySettings.writeFailure(40).contains("显示偏好"))
        assertTrue(DisplaySettings.writeFailure(-1).contains("退出码"))
    }

    @Test fun partialRollbackKeepsOriginalForRetryEvenIfOnlyVendorFieldDiffers() {
        val device = Device()
        device.afterRead = {
            if (device.writes.isNotEmpty() && it == before) result(it.copy(values = it.values.dropLast(1) + "0").encode())
            else result(it.encode())
        }
        val feedback = device.transaction.change(target) { if (device.writes.isEmpty()) slow else null }
        assertTrue(feedback, feedback.contains("请重试恢复"))
        assertEquals(before.encode(), device.saved)
        device.afterRead = { result(it.encode()) }
        assertTrue(device.transaction.restore().startsWith("已恢复"))
        assertNull(device.saved)
    }

    @Test fun multipleChangesKeepFirstSnapshotAndFailedRestoreCanBeRetried() {
        var saved: String? = null
        var current = DisplaySettings.decode(original)
        var failRestore = false
        val second = target.copy(refreshRate = 90f)
        val outcomes = listOf(current, DisplaySettings.target(target), DisplaySettings.target(second))
        val transaction = DisplayTransaction(0, { cmd ->
            if (cmd == DisplaySettings.readCommand(0)) result(current.encode()) else {
                assertNotNull(saved)
                val value = outcomes.single { it.writeCommand(0) == cmd || it.writeCommand(0, false) == cmd }
                if (failRestore && value == outcomes.first()) result(code = 1)
                else { current = value; result() }
            }
        }, { saved }, { saved = it; true }, pause = {})
        assertTrue(transaction.change(target) { target }.startsWith("已切换"))
        assertTrue(transaction.change(second) { target }.contains("已恢复"))
        assertEquals(DisplaySettings.target(target), current)
        assertTrue(transaction.change(second) { second }.startsWith("已切换"))
        assertEquals(DisplaySettings.decode(original).encode(), saved)
        failRestore = true
        assertTrue(transaction.restore().contains("重试"))
        assertNotNull(saved)
        failRestore = false
        assertTrue(transaction.restore().startsWith("已恢复"))
        assertNull(saved)
        assertEquals(DisplaySettings.decode(original), current)
    }
}
