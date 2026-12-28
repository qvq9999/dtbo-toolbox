package dev.dtbo.toolbox

import android.content.Context
import android.provider.Settings
import androidx.core.content.edit
import dev.dtbo.core.DtboImage
import dev.dtbo.core.FdtBlob
import dev.dtbo.core.beU32

internal const val FLASH_GATE_MESSAGE = "需 bootconfig 确认 orange、unlocked 和当前槽位"

internal fun checkDtboSignatureMetadata(image: ByteArray, info: AvbSigner.AvbInfo) {
    val footer = requireNotNull(DtboImage.findAvbFooter(image)) { "缺少 AVB footer" }
    val end = image.size.toLong() - 64
    require(info.partitionName == "dtbo" && info.partitionSize == image.size.toLong()) { "AVB 分区或长度不匹配" }
    require(info.algorithm.matches(Regex("SHA(256|512)_RSA(2048|4096|8192)"))) { "缺少受支持的 AVB 签名" }
    require(footer.originalImageSize in image.beU32(4)..end &&
        footer.originalImageSize == info.originalImageSize && info.hashImageSize == footer.originalImageSize &&
        footer.vbmetaOffset in footer.originalImageSize..end && footer.vbmetaSize in 1..(end - footer.vbmetaOffset)
    ) { "AVB 描述符未覆盖完整 DTBO 或长度异常" }
}

/** Validate the container and each tree without requiring an editor profile or AVB footer. */
internal fun validateFlashDtbo(image: ByteArray): Int {
    val dtbo = DtboImage.parse(image, keepTrailing = false)
    dtbo.entries.forEach { FdtBlob.parse(it.dtBytes, keepOriginal = false) }
    return dtbo.entries.size
}

/** Overwrite the entire slot, including any stale tail from a previous, larger image. */
internal fun prepareDtboForPartition(image: ByteArray, partitionSize: Int): ByteArray {
    require(image.size <= partitionSize) { "镜像大小 ${image.size} 字节超过目标分区 $partitionSize 字节，拒绝写入" }
    validateFlashDtbo(image)
    return if (image.size == partitionSize) image else image.copyOf(partitionSize)
}

internal data class PendingReboot(val slot: String, val backup: String?)

internal fun pendingReboot(slot: String?, recordedBoot: Int, currentBoot: Int, backup: String?): PendingReboot? {
    val valid = activeSlotFrom(slot) ?: return null
    if (recordedBoot >= 0 && currentBoot >= 0 && recordedBoot != currentBoot) return null
    return PendingReboot(valid, backup)
}

internal object FlashHistory {
    private fun boot(context: Context) = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)
    private fun prefs(context: Context) = context.getSharedPreferences("dtbo_flash", Context.MODE_PRIVATE)

    fun read(context: Context): PendingReboot? {
        val p = prefs(context)
        val slot = p.getString("slot", null) ?: return null
        val result = pendingReboot(slot, p.getInt("boot", -1), boot(context), p.getString("backup", null))
        if (result == null) p.edit { clear() }
        return result
    }

    @android.annotation.SuppressLint("UseKtx") // Caller needs commit's success value.
    fun record(context: Context, slot: String, backup: String?): Boolean {
        val count = boot(context)
        if (count < 0) return false
        return prefs(context).edit().putString("slot", slot).putInt("boot", count)
            .putString("backup", backup).commit()
    }
}
