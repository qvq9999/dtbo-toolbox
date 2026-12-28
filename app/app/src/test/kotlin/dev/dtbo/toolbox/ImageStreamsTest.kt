package dev.dtbo.toolbox

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ImageStreamsTest {
    @Test fun knownAndStreamingReadsHonorTheExactLimit() {
        for (size in listOf(0, 12, 8192, 8193, 524288, 524289)) {
            val bytes = ByteArray(size) { it.toByte() }
            for (expected in listOf(null, size.toLong())) {
                assertArrayEquals(bytes, readBounded(bytes.inputStream(), expected, 524289))
            }
        }
    }

    @Test fun overflowAndTruncationAreNeverAccepted() {
        val bytes = ByteArray(16)
        assertThrows(IOException::class.java) { readBounded(bytes.inputStream(), limit = 15) }
        assertThrows(IOException::class.java) { readBounded(bytes.inputStream(), 17L, 17) }
        assertThrows(IOException::class.java) { readBounded(bytes.inputStream(), 15L, 17) }
        assertThrows(IOException::class.java) { readBounded(bytes.inputStream(), Long.MAX_VALUE, 17) }
    }
}
