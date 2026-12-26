package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class CloudStatusTest {
    private fun heartbeat(
        bootId: String = "boot-1",
        pid: Int = 4242,
        hookCount: Int = 3,
        fake: String = "24831",
        error: String? = null,
    ) = CloudHeartbeat(
        bootId = bootId, pid = pid, timeMs = 1_700_000_000_000L, hookCount = hookCount,
        fakePrjname = fake, frameworkName = "LSPosed", frameworkVersion = "2.2.3",
        apiVersion = 102, processName = "com.oplus.cosa", error = error,
    )

    private fun probe(
        bootId: String = "boot-1",
        processes: List<CloudProcess> = listOf(CloudProcess(4242, "com.oplus.cosa")),
        cacheCode: String? = "24831",
        heartbeat: CloudHeartbeat? = heartbeat(),
        error: String? = null,
        rootAvailable: Boolean = true,
    ) = CloudLiveProbe(
        rootAvailable = rootAvailable, bootId = bootId, processes = processes,
        cacheCode = cacheCode, cacheFound = cacheCode != null,
        heartbeat = heartbeat, heartbeatFound = heartbeat != null, error = error,
    )

    @Test
    fun heartbeatRoundTripsThroughText() {
        val hb = heartbeat()
        assertEquals(hb, CloudHeartbeat.parse(hb.encode()))
    }

    @Test
    fun heartbeatKeepsErrorOnOneLineAndParses() {
        val hb = heartbeat(hookCount = 0, error = "HookFailedError: boom\nline2")
        val text = hb.encode()
        assertTrue(text.contains("err=HookFailedError: boom line2"))
        val parsed = CloudHeartbeat.parse(text)!!
        assertEquals(0, parsed.hookCount)
        assertEquals("HookFailedError: boom line2", parsed.error)
    }

    @Test
    fun malformedHeartbeatIsRejected() {
        assertNull(CloudHeartbeat.parse(null))
        assertNull(CloudHeartbeat.parse(""))
        assertNull(CloudHeartbeat.parse("v=99\npid=1"))
        assertNull(CloudHeartbeat.parse("v=1\nhooks=2"))
        assertNull(CloudHeartbeat.parse("v=1\npid=0"))
    }

    @Test
    fun probeOutputParsesProcessesCacheAndHeartbeat() {
        val cacheXml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n" +
            "<map>\n    <string name=\"ro.boot.prjname\">24821</string>\n</map>\n"
        val hb = heartbeat(fake = "24821")
        val out = buildString {
            appendLine("BOOT=boot-9")
            appendLine("LSPD=1")
            appendLine("PIDS_BEGIN")
            appendLine("P=111|com.oplus.cosa")
            appendLine("P=222|com.oplus.cosa:remote")
            appendLine("P=333|com.oplus.cosa.helper")
            appendLine("PIDS_END")
            appendLine("CACHE_PATH=/data/user/0/com.oplus.cosa/shared_prefs/prop_and_oplus_feature_sp.xml")
            appendLine("HB_PATH=/data/user/0/com.oplus.cosa/files/dtbo_cloud_status.txt")
            appendLine("CACHE_BEGIN")
            appendLine(Base64.getEncoder().encodeToString(cacheXml.toByteArray()))
            appendLine("CACHE_END")
            appendLine("HEARTBEAT_BEGIN")
            appendLine(Base64.getEncoder().encodeToString(hb.encode().toByteArray()))
            appendLine("HEARTBEAT_END")
        }
        val p = CloudProbeScript.parse(out)
        assertEquals("boot-9", p.bootId)
        assertTrue(p.lspdInstalled)
        assertEquals(listOf(111, 222, 333), p.processes.map { it.pid })
        assertEquals("24821", p.cacheCode)
        assertTrue(p.cacheFound)
        assertEquals(hb, p.heartbeat)
        assertTrue(p.heartbeatFound)
        assertNull(p.error)
    }

    @Test
    fun probeOutputWithoutSectionsMeansNotLoadedAndNoCache() {
        val p = CloudProbeScript.parse("BOOT=boot-1\nLSPD=0\nPIDS_BEGIN\nPIDS_END\nCACHE_BEGIN\nCACHE_END\nHEARTBEAT_BEGIN\nHEARTBEAT_END\n")
        assertNull(p.cacheCode)
        assertFalse(p.cacheFound)
        assertNull(p.heartbeat)
        assertFalse(p.heartbeatFound)
        assertEquals(CloudHookStatus.NOT_LOADED, p.hookStatus)
        assertTrue(p.processes.isEmpty())
    }

    @Test
    fun hookIsActiveOnlyWhenHeartbeatMatchesThisBootAndProcessIsAlive() {
        assertEquals(CloudHookStatus.ACTIVE, probe().hookStatus)
        assertEquals(CloudHookStatus.NOT_LOADED, probe(bootId = "boot-2").hookStatus)
        assertEquals(CloudHookStatus.NOT_RUNNING, probe(processes = emptyList()).hookStatus)
        assertEquals(CloudHookStatus.FAILED, probe(heartbeat = heartbeat(hookCount = 0)).hookStatus)
        assertEquals(CloudHookStatus.FAILED, probe(heartbeat = heartbeat(error = "boom")).hookStatus)
        assertEquals(CloudHookStatus.NOT_LOADED, probe(heartbeat = null).hookStatus)
        assertEquals(CloudHookStatus.UNKNOWN, probe(heartbeat = null, error = "需要 root").hookStatus)
    }

    @Test
    fun activeHookCodeIgnoresStaleHeartbeat() {
        assertEquals("24831", probe().activeHookCode)
        assertNull(probe(bootId = "boot-2").activeHookCode)
        assertNull(probe(processes = emptyList()).activeHookCode)
        assertNull(probe(heartbeat = heartbeat(hookCount = 0)).activeHookCode)
    }

    @Test
    fun summaryMatchesCacheAndHookOrReportsMismatch() {
        val same = summarizeCloud(probe(cacheCode = "24831"))
        assertEquals("24831", same.code)
        assertTrue(same.detail.contains("一致"))

        val diff = summarizeCloud(probe(cacheCode = "24821", heartbeat = heartbeat(fake = "24831")))
        assertEquals("24821", diff.code)
        assertTrue(diff.detail.contains("不一致"))

        val cacheOnly = summarizeCloud(probe(cacheCode = "24821", heartbeat = null))
        assertEquals("24821", cacheOnly.code)
        assertTrue(cacheOnly.detail.contains("尚未确认生效"))

        val hookOnly = summarizeCloud(probe(cacheCode = null))
        assertEquals("24831", hookOnly.code)
        assertTrue(hookOnly.detail.contains("仅 Hook 生效"))
    }

    @Test
    fun summaryUsesFrameworkTargetsWhenApi102ReportsThem() {
        val target = CloudTargetInfo(pid = 77, uid = 10001, processName = "com.oplus.cosa", state = "UP_TO_DATE", loadedVersionCode = 5)
        val p = probe(heartbeat = null, cacheCode = "24831")
        val s = summarizeCloud(p, listOf(target))
        assertEquals("24831", s.code)
        assertTrue(s.detail.contains("LSPosed 确认 Hook 进程已加载"))

        val noCache = summarizeCloud(probe(heartbeat = null, cacheCode = null), listOf(target))
        assertNull(noCache.code)
        assertTrue(noCache.detail.contains("Hook 进程已加载"))
    }

    @Test
    fun runningTargetsAreFilteredToCloudProcesses() {
        val info = LsposedServiceInfo(
            apiVersion = 102, frameworkName = "LSPosed", frameworkVersion = "2.2.3",
            frameworkVersionCode = 223, properties = 0, scope = listOf("com.oplus.cosa"),
            runningTargets = listOf(
                CloudTargetInfo(1, 10, "com.oplus.cosa", "UP_TO_DATE", 5),
                CloudTargetInfo(2, 10, "com.oplus.cosa:remote", "STALE", 5),
                CloudTargetInfo(3, 11, "com.oplus.cosa.other", "UP_TO_DATE", 5),
                CloudTargetInfo(4, 12, "com.other.app", "UP_TO_DATE", 5),
            ),
        )
        assertTrue(info.hasCloudScope)
        assertEquals(listOf(1, 2), info.cloudTargets.map { it.pid })
    }

    @Test
    fun scopeMustContainCloudPackage() {
        val info = LsposedServiceInfo(102, "LSPosed", "2.2.3", 1, 0, listOf("com.other"))
        assertFalse(info.hasCloudScope)
        assertTrue(info.cloudTargets.isEmpty())
    }

    @Test
    fun readsProjectCodeFromFeatureCacheXml() {
        assertEquals("24831", CloudReset.readCode("<map><string name=\"ro.boot.prjname\">24831</string></map>"))
        assertEquals("24831", CloudReset.readCode("<map><string name=\"ro.boot.prjname\"> 24831 </string></map>"))
        assertNull(CloudReset.readCode("<map><string name=\"other\">x</string></map>"))
        assertNull(CloudReset.readCode(""))
        assertNull(CloudReset.readCode(null))
    }

    @Test
    fun modelLabelsPreferPresetNames() {
        assertEquals("一加 15 · 24831", CloudModels.label("24831"))
        assertEquals("24999", CloudModels.label(" 24999 "))
        assertEquals("—", CloudModels.label(null))
        assertEquals("一加 Ace 6", CloudModels.preset("24851")?.name)
    }

    @Test
    fun probeScriptQuotesCandidatesAndCoversBothStorageAreas() {
        val script = CloudProbeScript.build(listOf("/data/user/0/com.oplus.cosa", "/data/user_de/0/com.oplus.cosa"))
        assertTrue(script.contains("'/data/user/0/com.oplus.cosa'"))
        assertTrue(script.contains("'/data/user_de/0/com.oplus.cosa'"))
        assertTrue(script.contains("prop_and_oplus_feature_sp.xml"))
        assertTrue(script.contains("dtbo_cloud_status.txt"))
        assertTrue(script.contains("base64"))
        assertTrue(script.contains("/proc/sys/kernel/random/boot_id"))
    }

    @Test
    fun cloudPathsIncludeCanonicalCandidates() {
        val ce = CloudPaths.ceCandidates("/data/user/0/com.oplus.cosa", 0)
        assertTrue(ce.contains("/data/user/0/com.oplus.cosa"))
        assertTrue(ce.contains("/data/data/com.oplus.cosa"))
        assertTrue(ce.contains("/data_mirror/data_ce/default/0/com.oplus.cosa"))
        val de = CloudPaths.deCandidates(10)
        assertEquals(listOf("/data/user_de/10/com.oplus.cosa", "/data_mirror/data_de/default/10/com.oplus.cosa"), de)
    }
}
