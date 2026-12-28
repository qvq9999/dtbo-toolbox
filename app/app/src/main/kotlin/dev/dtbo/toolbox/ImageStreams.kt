package dev.dtbo.toolbox

import java.io.IOException
import java.io.InputStream

internal const val MAX_IMAGE_BYTES = 64 * 1024 * 1024

/** Allocate once for a known size. For unknown lengths avoid repeatedly doubling a large array. */
internal fun readBounded(input: InputStream, expected: Long? = null, limit: Int = MAX_IMAGE_BYTES): ByteArray {
    require(limit > 0)
    fun tooLarge(): Nothing = throw IOException("数据超过 ${limit / 1024 / 1024} MiB 上限")
    if (expected != null && expected > limit) tooLarge()
    val parts = mutableListOf<ByteArray>()
    var total = 0
    var nextSize = expected?.takeIf { it > 0 }?.toInt() ?: 8192
    while (total < limit) {
        val part = ByteArray(minOf(nextSize, limit - total))
        var used = 0
        while (used < part.size) {
            val n = input.read(part, used, part.size - used)
            if (n < 0) break
            if (n == 0) throw IOException("数据流未返回内容")
            used += n
        }
        if (used > 0) parts.add(part)
        total += used
        if (used < part.size) break
        nextSize = 256 * 1024
    }
    if (total == limit && input.read() != -1) tooLarge()
    if (expected != null && total.toLong() != expected) throw IOException("读取时文件长度变化")
    if (parts.size == 1 && parts.first().size == total) return parts.first()
    val bytes = ByteArray(total)
    var pos = 0
    for (part in parts) {
        val n = minOf(part.size, total - pos)
        part.copyInto(bytes, pos, 0, n)
        pos += n
    }
    return bytes
}
