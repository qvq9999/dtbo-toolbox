package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudResetTest {
    @get:Rule val cache = TemporaryFolder()

    private fun result(text: String = "", exit: Int = 0) = ShellResult(exit, text.toByteArray(), "")
    private val steps = mutableListOf<String>()
    private val old = "<map><string name='ro.boot.prjname'>24500</string><boolean name='keep' value='true'/></map>"
    private var written = ""

    /** Simulate a secondary user's package. No Android shell command is executed. */
    private fun reset(
        stop: ShellResult = result(), read: ShellResult = result(old),
        clear: ShellResult = result("Success\n"), write: ShellResult = result(), readback: String? = null,
    ): CloudReset.Result {
        val dir = "/data/user/10/com.oplus.cosa"
        val pref = "$dir/shared_prefs/prop_and_oplus_feature_sp.xml"
        return CloudReset.reset(10, 1_010_123, "24831", cache.root) { cmd, _ ->
            assertFalse(cmd.contains("/data/user/0/") || cmd.contains("/data/data/"))
            when {
                cmd == "am force-stop --user 10 com.oplus.cosa" -> { steps += "stop"; stop }
                cmd.startsWith("if [ -d ") -> result(dir)
                cmd.startsWith("if [ -e ") -> result(if (read.exit == 42) "" else pref)
                "exit 42" in cmd -> { steps += "read"; read }
                cmd == "pm clear --user 10 com.oplus.cosa" -> {
                    assertTrue(cache.root.listFiles()!!.isEmpty())
                    steps += "clear"
                    clear
                }
                "mv -f" in cmd -> {
                    steps += "write"
                    val staged = cache.root.listFiles()!!.single()
                    assertTrue(cmd.contains(staged.absolutePath) && cmd.endsWith("'$pref'"))
                    assertTrue(cmd.contains("chown 1010123:1010123") && cmd.contains("restorecon"))
                    written = staged.readText()
                    write
                }
                cmd.endsWith("cat '$pref'") -> { steps += "verify"; result(readback ?: written) }
                else -> error("Unexpected cloud reset operation")
            }
        }
    }

    @Test fun stopsClearsThenWritesAndVerifiesEditedPreferences() {
        assertTrue(reset().ok)
        assertEquals(listOf("stop", "read", "clear", "write", "verify"), steps)
        assertEquals("24831", CloudReset.readCode(written))
        assertTrue("keep" in written)
        assertTrue(cache.root.listFiles()!!.isEmpty())
    }

    @Test fun missingPreferenceIsCreatedOnlyAfterClear() {
        assertTrue(reset(read = result(exit = 42)).ok)
        assertEquals(listOf("stop", "read", "clear", "write", "verify"), steps)
        assertEquals("24831", CloudReset.readCode(written))
    }

    @Test fun failedStopOrUnreadableSourceCannotClearData() {
        assertFalse(reset(stop = result(exit = 1)).ok)
        assertEquals(listOf("stop"), steps)
        for (read in listOf(result(exit = 1), result("<broken/>"))) {
            steps.clear()
            assertFalse(reset(read = read).ok)
            assertEquals(listOf("stop", "read"), steps)
        }
    }

    @Test fun unsuccessfulOrUnconfirmedClearNeverWrites() {
        for (clear in listOf(result("Success", 1), result("Failed"), result())) {
            steps.clear()
            assertFalse(reset(clear = clear).ok)
            assertEquals(listOf("stop", "read", "clear"), steps)
            assertTrue(cache.root.listFiles()!!.isEmpty())
        }
    }

    @Test fun writeAndReadbackFailuresAreReportedAfterClear() {
        val failure = reset(write = result(exit = 1))
        assertFalse(failure.ok)
        assertTrue("已清空" in failure.message)
        assertEquals("write", steps.last())
        assertTrue(cache.root.listFiles()!!.isEmpty())
        assertFalse(reset(readback = old).ok)
        assertEquals("verify", steps.last())
    }

    @Test fun rejectsWrongUserOrInvalidCodeBeforeRunningAnyCommand() {
        for ((uid, code) in listOf(10123 to "24831", 1_010_123 to "bad")) {
            assertThrows(IllegalArgumentException::class.java) {
                CloudReset.reset(10, uid, code, cache.root) { _, _ -> error("Unexpected operation") }
            }
        }
    }

    @Test fun keepsOtherTypesAndRejectsCorruptOrAmbiguousPreferences() {
        val entry = "<string name='ro.boot.prjname'>24500</string>"
        val src = "<map><set name='keep'><string>A &amp; B</string></set>$entry</map>"
        val xml = CloudReset.buildXml(src, "24831")
        assertTrue(xml.contains("A &amp; B"))
        assertTrue(CloudReset.readCode(xml) == "24831")
        assertTrue(CloudReset.readCode(CloudReset.buildXml("<map />", "24831")) == "24831")
        for (bad in listOf("<broken/>", "<map>$entry$entry</map>", "<!DOCTYPE map><map/>", "<map><int name='ro.boot.prjname' value='1'/></map>")) {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { CloudReset.buildXml(bad, "24831") }
        }
        assertFalse(CloudPaths.ceCandidates(null, 10).any { it.startsWith("/data/data/") })
    }

    @Test
    fun buildsFreshFeatureCacheForCustomCode() {
        val xml = CloudReset.buildXml(null, "24999")
        assertTrue(xml.contains("<string name=\"ro.boot.prjname\">24999</string>"))
    }

    @Test
    fun replacesExistingProjectCodeAndKeepsOtherPreferences() {
        val original = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <string name="ro.boot.prjname">24600</string>
                <boolean name="keep_me" value="true" />
            </map>
        """.trimIndent()
        val xml = CloudReset.buildXml(original, "24831")
        assertTrue(xml.contains("<string name=\"ro.boot.prjname\">24831</string>"))
        assertFalse(xml.contains(">24600<"))
        assertTrue(xml.contains("keep_me"))
    }

    @Test
    fun appendsCodeWhenMapHadNoProjectEntry() {
        val original = "<map>\n    <string name=\"other\">x</string>\n</map>"
        val xml = CloudReset.buildXml(original, "24821")
        assertTrue(xml.contains("<string name=\"ro.boot.prjname\">24821</string>"))
        assertTrue(xml.contains("<string name=\"other\">x</string>"))
    }
}
