package dev.dtbo.core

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
    val originalImageSize: Long,
    val vbmetaOffset: Long, val vbmetaSize: Long,
)

class DtboImage(
    val headerSize: Int,
    val entrySize: Int,
    val pageSize: Int,
    val headerVersion: Long,
    val entries: MutableList<DtboEntry>,
    /** Bytes after total_size (e.g. AVB footer / padding), empty if keepTrailing is false. */
    val trailing: ByteArray,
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
        if (total !in 1..(64 * 1024 * 1024)) throw DtboException("serialized DTBO exceeds 64 MiB")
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

        @JvmOverloads
        fun parse(bytes: ByteArray, keepTrailing: Boolean = true): DtboImage {
            if (bytes.size < 32) throw DtboException("image too small")
            if (bytes.beU32(0).toInt() != DTBO_MAGIC) throw DtboException("not a DTBO image (magic 0x${bytes.beU32(0).toInt().toUInt().toString(16)})")
            val total = bytes.beU32(4); val headerSize = bytes.beU32(8); val entrySize = bytes.beU32(12)
            val count = bytes.beU32(16); val entryOff = bytes.beU32(20); val pageSize = bytes.beU32(24); val version = bytes.beU32(28)
            if (headerSize != 32L || entrySize != 32L) throw DtboException("unsupported header/entry size $headerSize/$entrySize")
            if (total > bytes.size.toLong() || total < 32) throw DtboException("total_size $total exceeds buffer ${bytes.size}")
            if (count < 1 || count > 512) throw DtboException("unreasonable entry count $count")
            if (pageSize == 0L || pageSize > 1_048_576 || pageSize and (pageSize - 1) != 0L) throw DtboException("bad page_size $pageSize")
            if (entryOff < headerSize || entryOff + count * entrySize > total) throw DtboException("entry table out of range")
            val entries = ArrayList<DtboEntry>()
            var expandedBytes = 0L
            for (i in 0 until count.toInt()) {
                val o = (entryOff + i * entrySize).toInt()
                val dtSize = bytes.beU32(o); val dtOff = bytes.beU32(o + 4)
                expandedBytes += dtSize
                if (expandedBytes > maxOf(total, 64L * 1024 * 1024)) throw DtboException("expanded DTBO exceeds limit")
                if (dtSize > Int.MAX_VALUE || dtOff + dtSize > total) throw DtboException("entry $i out of range")
                val dt = bytes.copyOfRange(dtOff.toInt(), (dtOff + dtSize).toInt())
                val h = FdtBlob.parseHeader(dt)
                // dt_size normally equals the FDT totalsize; tolerate vendor padding after the blob.
                if (h.totalsize > dtSize.toInt()) throw DtboException("entry $i FDT totalsize ${h.totalsize} exceeds dt_size $dtSize")
                entries.add(DtboEntry(i, dtSize.toInt(), dtOff.toInt(), bytes.beU32(o + 8), bytes.beU32(o + 12), bytes.copyOfRange(o + 16, o + 32), dt))
            }
            val tail = if (keepTrailing) bytes.copyOfRange(total.toInt(), bytes.size) else ByteArray(0)
            return DtboImage(headerSize.toInt(), entrySize.toInt(), pageSize.toInt(), version, entries, tail)
        }

        /** Locate the AVB footer at the end of a raw partition image (magic "AVBf" in the last 64 bytes). */
        fun findAvbFooter(raw: ByteArray): AvbFooter? {
            if (raw.size < 64) return null
            val o = raw.size - 64
            for (i in 0 until 4) if (raw[o + i] != AVB_MAGIC[i]) return null
        return AvbFooter(raw.beU64(o + 12), raw.beU64(o + 20), raw.beU64(o + 28))
    }
}
}

fun sha256Hex(bytes: ByteArray): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
