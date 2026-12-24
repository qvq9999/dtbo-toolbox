package dev.dtbo.toolbox

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudResetTest {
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
