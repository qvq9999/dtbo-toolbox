package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.util.TimeZone

class SignedImageNamingTest {
    @Test
    fun signedImageUsesLocalGenerationDateAndMinute() {
        val instant = Instant.parse("2026-12-23T14:56:00Z")
        val name = SignedImageNaming.fileName(instant.toEpochMilli(), TimeZone.getTimeZone("Asia/Shanghai"))
        assertEquals("dtbo_mod_261223-2256.img", name)
    }

    @Test
    fun signedImageUsesRequestedTimezoneAcrossDateBoundary() {
        val instant = Instant.parse("2026-12-23T16:05:00Z")
        val name = SignedImageNaming.fileName(instant.toEpochMilli(), TimeZone.getTimeZone("Asia/Shanghai"))
        assertEquals("dtbo_mod_261224-0005.img", name)
    }
}
