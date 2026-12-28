package dev.dtbo.toolbox

import dev.dtbo.core.sha256Hex
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class UpdateCheckerTest {
    @Test fun ignoreOnlyAffectsAutomaticChecksOfTheSameVersion() {
        org.junit.Assert.assertTrue(shouldSuppressUpdate("v2", "v2", false))
        org.junit.Assert.assertFalse(shouldSuppressUpdate("v2", "v2", true))
        org.junit.Assert.assertFalse(shouldSuppressUpdate("v3", "v2", false))
    }

    private val data = ByteArray(160 * 1024) { it.toByte() }

    @Test
    fun streamsMultipleChunksAndReservesCompletionForVerification() = runBlocking {
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        val expected = sha256Hex(data)
        val actual = UpdateChecker.streamApk(data.inputStream(), output, data.size.toLong(), expected.uppercase()) {
            progress.add(it)
        }
        assertArrayEquals(data, output.toByteArray())
        assertEquals(expected, actual)
        assertEquals(99, progress.last())
        assertEquals(progress.distinct().sorted(), progress)
    }

    @Test
    fun unknownLengthStillProducesDigestForExportReadback() = runBlocking {
        val output = ByteArrayOutputStream()
        val actual = UpdateChecker.streamApk(data.inputStream(), output, -1L, null) {
            error("No progress percentage is available for an unknown length")
        }
        assertEquals(sha256Hex(data), actual)
        assertArrayEquals(data, output.toByteArray())
    }

    @Test
    fun rejectsTruncationAndMismatchedChecksum() {
        assertThrows(IOException::class.java) {
            runBlocking {
                UpdateChecker.streamApk(data.inputStream(), ByteArrayOutputStream(), data.size + 1L, null) {}
            }
        }
        assertThrows(IOException::class.java) {
            runBlocking {
                UpdateChecker.streamApk(data.inputStream(), ByteArrayOutputStream(), -1L, "0".repeat(64)) {}
            }
        }
    }

    @Test
    fun enforcesSizeLimitWhenContentLengthIsMissing() {
        val stream = object : InputStream() {
            var remaining = 200 * 1024 * 1024 + 1
            override fun read(): Int = error("Expected buffered reads")
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (remaining == 0) return -1
                val count = minOf(remaining, length)
                remaining -= count
                return count
            }
        }
        assertThrows(IOException::class.java) {
            runBlocking {
                UpdateChecker.streamApk(stream, OutputStream.nullOutputStream(), -1L, null) {}
            }
        }
    }
}
