package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudCodeTest {
    @Test
    fun acceptsOnlyFiveOrSixDigitProjectCodes() {
        assertTrue(CloudCode.isValid("24831"))
        assertTrue(CloudCode.isValid(" 248310 "))
        assertFalse(CloudCode.isValid("2483"))
        assertFalse(CloudCode.isValid("2483100"))
        assertFalse(CloudCode.isValid("RMX5010"))
        assertFalse(CloudCode.isValid(""))
    }

    @Test
    fun invalidStoredPreferenceFallsBackToDefault() {
        assertEquals(CloudCode.DEFAULT, CloudCode.sanitize(null))
        assertEquals(CloudCode.DEFAULT, CloudCode.sanitize("bad"))
        assertEquals("24851", CloudCode.sanitize(" 24851 "))
    }
}
