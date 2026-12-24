package dev.dtbo.toolbox

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Names generated signed images by local generation time: dtbo_mod_YYMMDD-HHmm.img. */
internal object SignedImageNaming {
    fun fileName(nowMillis: Long = System.currentTimeMillis(), timeZone: TimeZone = TimeZone.getDefault()): String {
        val format = SimpleDateFormat("yyMMdd-HHmm", Locale.US)
        format.timeZone = timeZone
        return "dtbo_mod_${format.format(Date(nowMillis))}.img"
    }
}
