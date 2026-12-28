package dev.dtbo.toolbox

import android.content.Context
import dev.dtbo.core.DtboImage
import java.io.File

/**
 * Runs the bundled avbtool (AArch64) on-device to add a real AVB hash footer and sign it with
 * the public AOSP testkey, reusing the original DTBO's AVB metadata (partition size/name,
 * salt, hash algorithm, rollback index, release string, build fingerprint prop).
 *
 * This mirrors `references/dtbo_flash.sh` menu_option_5:
 *   export PATH="$BIN_DIR:$PATH"
 *   export LD_LIBRARY_PATH="$BIN_DIR/avbtool:$LD_LIBRARY_PATH"
 *   avbtool add_hash_footer --image ... --partition_size ... --salt ...
 *       --partition_name ... --hash_algorithm ... --algorithm ...
 *       --rollback_index ... --key "$BIN_DIR/testkey_rsa4096.pem"
 *       --prop ... --internal_release_string ...
 * The workspace script and the bundled assets are the single source of truth; no alternative
 * signing tool or re-implemented AVB writer is used here.
 */
object AvbSigner {
    data class AvbInfo(
        val partitionSize: Long, val originalImageSize: Long, val partitionName: String,
        val hashAlgorithm: String, val saltHex: String, val algorithm: String,
        val rollbackIndex: Long, val release: String, val props: List<String>,
        val hashImageSize: Long,
    )

    class SignException(message: String) : Exception(message)

    /** Parses `avbtool info_image` output with the same field choices as dtbo_flash.sh. */
    internal fun parseInfo(t: String): AvbInfo {
        fun need(pattern: String, group: Int = 1): String {
            val m = Regex(pattern, RegexOption.MULTILINE).find(t) ?: throw SignException("AVB 信息缺少字段：$pattern")
            return m.groupValues[group].trim()
        }
        // dtbo_flash.sh keeps each AVB property as "<key>:<value>" (for example
        // com.android.build.dtbo.fingerprint:qti/sun/sun:15/...). avbtool splits --prop
        // on the first colon, so dropping the key here silently corrupts the footer.
        val props = Regex("Prop:\\s+(\\S+)\\s+->\\s+'([^']*)'", RegexOption.MULTILINE)
            .findAll(t)
            .map { "${it.groupValues[1]}:${it.groupValues[2]}" }
            .toList()
        val descriptors = Regex("""(?m)^\s*Hash descriptor:\s*$""").findAll(t).count()
        if (descriptors != 1) throw SignException("需要唯一的 DTBO 哈希描述符")
        val hashAlgorithm = need("""^\s+Hash Algorithm:\s+(\S+)""")
        val digest = need("""^\s+Digest:[ \t]+([0-9a-fA-F]+)[ \t]*$""")
        if (hashAlgorithm !in setOf("sha256", "sha512") || digest.length != if (hashAlgorithm == "sha256") 64 else 128) {
            throw SignException("AVB 哈希描述符不完整")
        }
        return AvbInfo(
            partitionSize = need("^Image size:\\s*(\\d+)").toLong(),
            originalImageSize = need("^Original image size:\\s*(\\d+)").toLong(),
            partitionName = need("Partition Name:\\s+(\\S+)"),
            hashAlgorithm = hashAlgorithm,
            saltHex = need("Salt:\\s+([0-9a-fA-F]+)"),
            algorithm = need("^Algorithm:\\s+(\\S+)"),
            rollbackIndex = need("^Rollback Index:\\s*(-?\\d+)").toLong(),
            release = need("Release String:\\s+'([^']*)'"),
            props = props,
            hashImageSize = need("^\\s+Image Size:\\s+(\\d+)").toLong(),
        )
    }

    /**
     * Exact argument sequence of dtbo_flash.sh menu_option_5's
     * `avbtool add_hash_footer` invocation (lines 579-589).
     */
    internal fun addHashFooterArgs(info: AvbInfo, imagePath: String, keyPath: String): List<String> = buildList {
        addAll(listOf(
            "add_hash_footer",
            "--image", imagePath,
            "--partition_size", info.partitionSize.toString(),
            "--salt", info.saltHex,
            "--partition_name", info.partitionName,
            "--hash_algorithm", info.hashAlgorithm,
            "--algorithm", info.algorithm,
            "--rollback_index", info.rollbackIndex.toString(),
            "--key", keyPath,
        ))
        // --prop is optional and repeatable. Preserve every descriptor in original order, and
        // keep zero properties as zero rather than rejecting a valid AVB image.
        for (prop in info.props) {
            add("--prop")
            add(prop)
        }
        addAll(listOf("--internal_release_string", info.release))
    }

    /**
     * Materializes the workspace script's `bin/` layout under app-private storage:
     *   bin/avbtool/avbtool + runtime libs, bin/testkey_rsa4096.pem, bin/openssl
     * A revision marker makes sure an interrupted/older extraction is replaced as a whole.
     */
    private fun ensureTools(context: Context): File {
        val dir = File(context.filesDir, "bin")
        val marker = File(dir, ".bundle_rev")
        if (marker.takeIf { it.isFile }?.readText() != BUNDLE_REV) {
            dir.deleteRecursively()
            val avbDir = File(dir, "avbtool").apply { mkdirs() }
            val names = context.assets.list("avb/avbtool") ?: emptyArray()
            if (names.isEmpty()) throw SignException("内置 avbtool 资源缺失")
            for (name in names) {
                context.assets.open("avb/avbtool/$name").use { input ->
                    File(avbDir, name).outputStream().use { input.copyTo(it) }
                }
            }
            val bin = File(avbDir, "avbtool")
            val key = File(dir, "testkey_rsa4096.pem")
            context.assets.open("avb/testkey_rsa4096.pem").use { input ->
                key.outputStream().use { input.copyTo(it) }
            }
            val openssl = File(dir, "openssl")
            context.assets.open("avb/bin/openssl").use { input -> openssl.outputStream().use { input.copyTo(it) } }
            openssl.setReadable(true, false)
            openssl.setExecutable(true, false)
            bin.setReadable(true, false)
            bin.setExecutable(true, false)
            for (f in avbDir.listFiles() ?: emptyArray()) f.setReadable(true, false)
            marker.writeText(BUNDLE_REV)
        }
        return dir
    }

    private const val BUNDLE_REV = "workspace-script-bin-v1"

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    /**
     * Runs avbtool in the root shell. Android's untrusted_app domain cannot execve files in
     * app_data_file, so the root domain is used both for signing and for raw partition writes.
     */
    private fun run(context: Context, args: List<String>, timeoutSec: Long = 180): ShellResult {
        val dir = ensureTools(context)
        val bin = File(dir, "avbtool/avbtool")
        val libDir = File(dir, "avbtool")
        val tmpDir = File(context.cacheDir, "avb_tmp").apply { mkdirs() }
        // Same environment contract as dtbo_flash.sh: bundled openssl is found through PATH,
        // avbtool's bundled Python/runtime libraries through LD_LIBRARY_PATH, and temp files
        // stay inside the app cache through TMPDIR.
        val path = dir.absolutePath + ":/system/bin:/vendor/bin"
        val cmd = "PATH=${shellQuote(path)} TMPDIR=${shellQuote(tmpDir.absolutePath)} LD_LIBRARY_PATH=${shellQuote(libDir.absolutePath)} " +
            shellQuote(bin.absolutePath) + " " + args.joinToString(" ") { shellQuote(it) } + " 2>&1"
        return Engine.su(cmd, timeoutSec)
    }

    /** Reads AVB metadata without imposing the signing-key algorithm restriction. */
    fun inspect(context: Context, rawImage: ByteArray): AvbInfo {
        val tmp = File(context.cacheDir, "avb_inspect_${System.nanoTime()}.img")
        try {
            tmp.writeBytes(rawImage)
            val r = run(context, listOf("info_image", "--image", tmp.absolutePath), 60)
            if (!r.ok) throw SignException("读取 AVB 信息失败：${r.text.takeLast(240)}")
            return parseInfo(r.text)
        } finally { tmp.delete() }
    }

    fun readInfo(context: Context, rawImage: ByteArray): AvbInfo {
        val info = inspect(context, rawImage)
        checkDtboSignatureMetadata(rawImage, info)
        if (info.algorithm != "SHA256_RSA4096") {
            throw SignException("原镜像算法 ${info.algorithm} 与内置 AOSP RSA4096 testkey 不匹配")
        }
        return info
    }

    /**
     * Verifies an already-signed image with avbtool's embedded-key verification. The staging file
     * must carry the partition name because verify_image locates hash-descriptor data by it.
     */
    fun verify(context: Context, info: AvbInfo, image: ByteArray) {
        val work = File(context.cacheDir, "avb_verify_${System.nanoTime()}").apply { mkdirs() }
        val safePartition = info.partitionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val staged = File(work, "$safePartition.img")
        try {
            staged.writeBytes(image)
            val r = run(context, listOf("verify_image", "--image", staged.absolutePath), 180)
            if (!r.ok) throw SignException("AVB 验签失败：${r.text.takeLast(320)}")
        } finally { work.deleteRecursively() }
    }

    /** Returns the full signed partition image (including AVB footer) padded to partition size. */
    fun signPatched(context: Context, info: AvbInfo, unsignedDtbo: ByteArray): ByteArray {
        val dir = ensureTools(context)
        val key = File(dir, "testkey_rsa4096.pem")
        val work = File(context.cacheDir, "avb_sign_${System.nanoTime()}").apply { mkdirs() }
        val img = File(work, "dtbo_signed.img")
        try {
            img.writeBytes(unsignedDtbo)
            // Parameter order and names are kept identical to dtbo_flash.sh menu_option_5.
            val args = addHashFooterArgs(info, img.absolutePath, key.absolutePath)
            val r = run(context, args, 240)
            if (!r.ok) throw SignException("AVB 重签失败：${r.text.takeLast(320)}")
            val bytes = img.readBytes()
            if (bytes.size.toLong() != info.partitionSize) {
                throw SignException("重签输出大小 ${bytes.size} 与分区大小 ${info.partitionSize} 不一致")
            }
            val footer = DtboImage.findAvbFooter(bytes) ?: throw SignException("重签输出末尾未找到 AVB footer")
            if (footer.vbmetaSize <= 0) throw SignException("重签输出 vbmeta 为空")
            // Do not report a signed artifact until the bundled avbtool can verify it again.
            verify(context, info, bytes)
            return bytes
        } finally { work.deleteRecursively() }
    }
}
