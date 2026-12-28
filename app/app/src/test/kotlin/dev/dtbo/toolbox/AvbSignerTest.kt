package dev.dtbo.toolbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AvbSignerTest {
    // Captured from the workspace avbtool on the RMX5010 / c17 dtbo_a partition.
    private val infoText = """
        Footer version:           1.0
        Image size:               25165824 bytes
        Original image size:      7354734 bytes
        VBMeta offset:            7356416
        VBMeta size:              2240 bytes
        --
        Minimum libavb version:   1.0
        Header Block:             256 bytes
        Authentication Block:     576 bytes
        Auxiliary Block:          1408 bytes
        Public key (sha1):        2597c218aae470a130f61162feaae70afd97f011
        Algorithm:                SHA256_RSA4096
        Rollback Index:           0
        Flags:                    0
        Rollback Index Location:  0
        Release String:           'avbtool 1.3.0'
        Descriptors:
            Hash descriptor:
              Image Size:            7354734 bytes
              Hash Algorithm:        sha256
              Partition Name:        dtbo
              Salt:                  4e9944b16d6970c8ef00ef8d40487f64
              Digest:                e1ebffec6b9f088b756f993e3c00e5c142905d8c47308a7e25e39b724970e5f4
              Flags:                 0
            Prop: com.android.build.dtbo.fingerprint -> 'qti/sun/sun:15/AP3A.240617.008/1796654480915:user/release-keys'
    """.trimIndent()

    @Test
    fun rejectsMissingDigestAndAmbiguousDescriptors() {
        for (bad in listOf(infoText.replace("Digest:", "Missing:"), infoText + "\n    Hash descriptor:")) {
            org.junit.Assert.assertThrows(AvbSigner.SignException::class.java) { AvbSigner.parseInfo(bad) }
        }
    }

    @Test
    fun parsesOriginalAvbMetadata() {
        val info = AvbSigner.parseInfo(infoText)
        assertEquals(25165824L, info.partitionSize)
        assertEquals(7354734L, info.originalImageSize)
        assertEquals("dtbo", info.partitionName)
        assertEquals("sha256", info.hashAlgorithm)
        assertEquals("4e9944b16d6970c8ef00ef8d40487f64", info.saltHex)
        assertEquals("SHA256_RSA4096", info.algorithm)
        assertEquals(0L, info.rollbackIndex)
        assertEquals("avbtool 1.3.0", info.release)
        assertEquals(
            listOf("com.android.build.dtbo.fingerprint:qti/sun/sun:15/AP3A.240617.008/1796654480915:user/release-keys"),
            info.props,
        )
    }

    @Test
    fun addHashFooterArgumentsMirrorWorkspaceScript() {
        val info = AvbSigner.parseInfo(infoText)
        assertEquals(
            listOf(
                "add_hash_footer",
                "--image", "/work/dtbo_signed.img",
                "--partition_size", "25165824",
                "--salt", "4e9944b16d6970c8ef00ef8d40487f64",
                "--partition_name", "dtbo",
                "--hash_algorithm", "sha256",
                "--algorithm", "SHA256_RSA4096",
                "--rollback_index", "0",
                "--key", "/work/testkey_rsa4096.pem",
                "--prop", "com.android.build.dtbo.fingerprint:qti/sun/sun:15/AP3A.240617.008/1796654480915:user/release-keys",
                "--internal_release_string", "avbtool 1.3.0",
            ),
            AvbSigner.addHashFooterArgs(info, "/work/dtbo_signed.img", "/work/testkey_rsa4096.pem"),
        )
    }

    @Test
    fun multiplePropsArePreservedInOrder() {
        val withExtra = infoText.replace(
            "Prop: com.android.build.dtbo.fingerprint",
            "Prop: com.example.first -> 'alpha'\n    Prop: com.android.build.dtbo.fingerprint",
        )
        val info = AvbSigner.parseInfo(withExtra)
        assertEquals(listOf("com.example.first:alpha", info.props[1]), info.props)
        val args = AvbSigner.addHashFooterArgs(info, "/work/dtbo_signed.img", "/work/testkey_rsa4096.pem")
        val propArgs = args.withIndex().filter { it.value == "--prop" }.map { args[it.index + 1] }
        assertEquals(info.props, propArgs)
    }

    @Test
    fun missingPropIsValidAndProducesNoPropArgument() {
        val withoutProp = infoText.lines().filterNot { it.trim().startsWith("Prop:") }.joinToString("\n")
        val info = AvbSigner.parseInfo(withoutProp)
        assertTrue(info.props.isEmpty())
        val args = AvbSigner.addHashFooterArgs(info, "/work/dtbo_signed.img", "/work/testkey_rsa4096.pem")
        assertTrue("--prop" !in args)
    }
}
