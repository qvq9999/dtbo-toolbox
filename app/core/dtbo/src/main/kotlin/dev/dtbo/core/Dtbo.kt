package dev.dtbo.core

import java.util.zip.CRC32

class DtboException(message: String) : Exception(message)

data class DtboEntry(
    val index: Int,
    val dtSize: Int,
    val dtOffset: Int,
    val id: Long,
    val rev: Long,
    val custom: ByteArray,
    var dtBytes: ByteArray,
)

data class AvbFooter(
    val versionMajor: Long, val versionMinor: Long, val originalImageSize: Long,
    val vbmetaOffset: Long, val vbmetaSize: Long,
) {
    val originalImageSizeInt: Int get() = if (originalImageSize in 0..Int.MAX_VALUE) originalImageSize.toInt() else -1
}

class DtboImage(
    val headerSize: Int,
    val entrySize: Int,
    val pageSize: Int,
    val headerVersion: Long,
    val entries: MutableList<DtboEntry>,
    /** Bytes physically after total_size (e.g. AVB footer / padding); kept for inspection. */
    val trailing: ByteArray,
    val sourceSize: Int,
    val sourceSha256: String,
) {
    fun serialize(pageSize: Int = this.pageSize): ByteArray {
        val dataStart = FdtBlob.align(headerSize + entries.size * entrySize, pageSize)
        var cursor = dataStart
        val offsets = IntArray(entries.size)
        for (i in entries.indices) {
            offsets[i] = cursor
            cursor = FdtBlob.align(cursor + entries[i].dtBytes.size, pageSize)
        }
        val total = cursor
        val out = ByteArray(total)
        fun w32(off: Int, v: Long) {
            out[off] = ((v ushr 24) and 0xff).toByte(); out[off + 1] = ((v ushr 16) and 0xff).toByte()
            out[off + 2] = ((v ushr 8) and 0xff).toByte(); out[off + 3] = (v and 0xff).toByte()
        }
        w32(0, DTBO_MAGIC.toLong()); w32(4, total.toLong()); w32(8, headerSize.toLong()); w32(12, entrySize.toLong())
        w32(16, entries.size.toLong()); w32(20, headerSize.toLong()); w32(24, pageSize.toLong()); w32(28, headerVersion)
        for (i in entries.indices) {
            val e = entries[i]; val o = headerSize + i * entrySize
            w32(o, e.dtBytes.size.toLong()); w32(o + 4, offsets[i].toLong()); w32(o + 8, e.id); w32(o + 12, e.rev)
            System.arraycopy(e.custom, 0, out, o + 16, 16)
            System.arraycopy(e.dtBytes, 0, out, offsets[i], e.dtBytes.size)
        }
        return out
    }

    companion object {
        const val DTBO_MAGIC = 0xd7b7ab1e.toInt()
        val AVB_MAGIC = "AVBf".encodeToByteArray()

        fun parse(bytes: ByteArray, sha256: String = ""): DtboImage {
            if (bytes.size < 32) throw DtboException("image too small")
            if (bytes.beU32(0).toInt() != DTBO_MAGIC) throw DtboException("not a DTBO image (magic 0x${bytes.beU32(0).toInt().toUInt().toString(16)})")
            val total = bytes.beU32(4); val headerSize = bytes.beU32(8); val entrySize = bytes.beU32(12)
            val count = bytes.beU32(16); val entryOff = bytes.beU32(20); val pageSize = bytes.beU32(24); val version = bytes.beU32(28)
            if (headerSize != 32L || entrySize != 32L) throw DtboException("unsupported header/entry size $headerSize/$entrySize")
            if (total > bytes.size.toLong() || total < 32) throw DtboException("total_size $total exceeds buffer ${bytes.size}")
            if (count < 1 || count > 512) throw DtboException("unreasonable entry count $count")
            if (pageSize == 0L || pageSize > 1_048_576 || pageSize and (pageSize - 1) != 0L) throw DtboException("bad page_size $pageSize")
            if (entryOff + count * entrySize > total) throw DtboException("entry table out of range")
            val entries = ArrayList<DtboEntry>()
            for (i in 0 until count.toInt()) {
                val o = (entryOff + i * entrySize).toInt()
                val dtSize = bytes.beU32(o); val dtOff = bytes.beU32(o + 4)
                if (dtSize > Int.MAX_VALUE || dtOff + dtSize > total) throw DtboException("entry $i out of range")
                val dt = bytes.copyOfRange(dtOff.toInt(), (dtOff + dtSize).toInt())
                val h = FdtBlob.parseHeader(dt)
                // dt_size normally equals the FDT totalsize; tolerate vendor padding after the blob.
                if (h.totalsize > dtSize.toInt()) throw DtboException("entry $i FDT totalsize ${h.totalsize} exceeds dt_size $dtSize")
                entries.add(DtboEntry(i, dtSize.toInt(), dtOff.toInt(), bytes.beU32(o + 8), bytes.beU32(o + 12), bytes.copyOfRange(o + 16, o + 32), dt))
            }
            val tail = bytes.copyOfRange(total.toInt(), bytes.size)
            return DtboImage(headerSize.toInt(), entrySize.toInt(), pageSize.toInt(), version, entries, tail, bytes.size, sha256)
        }

        /** Locate the AVB footer at the end of a raw partition image (magic "AVBf" in the last 64 bytes). */
        fun findAvbFooter(raw: ByteArray): AvbFooter? {
            if (raw.size < 64) return null
            val o = raw.size - 64
            for (i in 0 until 4) if (raw[o + i] != AVB_MAGIC[i]) return null
            return AvbFooter(
                raw.beU32(o + 4), raw.beU32(o + 8), raw.beU64(o + 12), raw.beU64(o + 20), raw.beU64(o + 28),
            )
        }
    }
}

fun sha256Hex(bytes: ByteArray): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

fun crc32Hex(bytes: ByteArray): String {
    val c = CRC32(); c.update(bytes); return "%08x".format(c.value)
}
