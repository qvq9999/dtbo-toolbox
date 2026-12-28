package dev.dtbo.core

/**
 * Minimal, dependency-free Flattened Device Tree (FDT v17) reader/editor/writer.
 * Values are kept as raw bytes so binary properties (cells, strings, byte arrays) survive
 * a parse -> edit -> serialize round trip without any DTS decompilation.
 */
class FdtException(message: String) : Exception(message)

class FdtProperty(val name: String, var value: ByteArray)

class FdtNode(val name: String) {
    val props: MutableList<FdtProperty> = ArrayList()
    val children: MutableList<FdtNode> = ArrayList()

    fun prop(name: String): FdtProperty? = props.firstOrNull { it.name == name }
    fun child(name: String): FdtNode? = children.firstOrNull { it.name == name }

    fun stringProp(name: String): String? {
        val p = prop(name) ?: return null
        return p.value.decodeToString().trimEnd('\u0000')
    }

    fun childNames(): List<String> = children.map { it.name }

    /** DFS over this node and descendants; path is like "/fragment@15/__overlay__/...". */
    fun walk(path: String = if (this@FdtNode.name.isEmpty()) "/" else "/" + this@FdtNode.name): Sequence<Pair<String, FdtNode>> = sequence {
        yield(path to this@FdtNode)
        for (c in children) yieldAll(c.walk(if (path == "/") "/${c.name}" else "$path/${c.name}"))
    }

    /** Same pre-order as walk(), without allocating paths for node-only queries. */
    internal fun nodes(): Sequence<FdtNode> = sequence {
        val pending = ArrayDeque<FdtNode>()
        pending.addLast(this@FdtNode)
        while (pending.isNotEmpty()) {
            val node = pending.removeLast()
            yield(node)
            for (i in node.children.lastIndex downTo 0) pending.addLast(node.children[i])
        }
    }

    fun deepCopy(): FdtNode {
        val n = FdtNode(name)
        for (p in props) n.props.add(FdtProperty(p.name, p.value.copyOf()))
        for (c in children) n.children.add(c.deepCopy())
        return n
    }
}

data class FdtHeader(
    val totalsize: Int,
    val offStruct: Int,
    val offStrings: Int,
    val offMemRsvmap: Int,
    val version: Int,
    val lastCompVersion: Int,
    val bootCpuidPhys: Int,
    val sizeStrings: Int,
    val sizeStruct: Int,
)

class FdtBlob(
    val root: FdtNode,
    val reserve: ByteArray,
    val version: Int = 17,
    val lastCompVersion: Int = 16,
    val bootCpuidPhys: Int = 0,
    val original: ByteArray? = null,
) {
    fun serialize(): ByteArray {
        val strings = LinkedHashMap<String, Int>()
        val stringsOut = java.io.ByteArrayOutputStream()
        fun intern(name: String): Int {
            val e = strings[name]
            if (e != null) return e
            val off = stringsOut.size()
            strings[name] = off
            stringsOut.write(name.encodeToByteArray())
            stringsOut.write(0)
            return off
        }

        val struct = java.io.ByteArrayOutputStream()
        fun be32(v: Int) {
            struct.write((v ushr 24) and 0xff)
            struct.write((v ushr 16) and 0xff)
            struct.write((v ushr 8) and 0xff)
            struct.write(v and 0xff)
        }
        fun pad4(n: Int) { repeat((4 - (n and 3)) and 3) { struct.write(0) } }

        fun emit(node: FdtNode) {
            be32(FDT_BEGIN_NODE)
            val nameBytes = node.name.encodeToByteArray()
            struct.write(nameBytes)
            struct.write(0)
            pad4(4 + nameBytes.size + 1)
            for (p in node.props) {
                be32(FDT_PROP)
                be32(p.value.size)
                be32(intern(p.name))
                struct.write(p.value)
                pad4(p.value.size)
            }
            for (c in node.children) emit(c)
            be32(FDT_END_NODE)
        }
        emit(root)
        be32(FDT_END)

        val structBytes = struct.toByteArray()
        val stringsBytes = stringsOut.toByteArray()
        var reserveBytes = reserve
        while (reserveBytes.size % 8 != 0) reserveBytes += 0
        val headerSize = 40
        val offRsv = headerSize
        val offStruct = align(offRsv + reserveBytes.size, 4)
        val offStrings = align(offStruct + structBytes.size, 1)
        val total = align(offStrings + stringsBytes.size, 4)
        val out = ByteArray(total)
        fun w32(off: Int, v: Int) {
            out[off] = ((v ushr 24) and 0xff).toByte(); out[off + 1] = ((v ushr 16) and 0xff).toByte()
            out[off + 2] = ((v ushr 8) and 0xff).toByte(); out[off + 3] = (v and 0xff).toByte()
        }
        w32(0, FDT_MAGIC); w32(4, total); w32(8, offStruct); w32(12, offStrings); w32(16, offRsv)
        w32(20, version); w32(24, lastCompVersion); w32(28, bootCpuidPhys)
        w32(32, stringsBytes.size); w32(36, structBytes.size)
        System.arraycopy(reserveBytes, 0, out, offRsv, reserveBytes.size)
        System.arraycopy(structBytes, 0, out, offStruct, structBytes.size)
        System.arraycopy(stringsBytes, 0, out, offStrings, stringsBytes.size)
        return out
    }

    companion object {
        const val FDT_MAGIC = 0xd00dfeed.toInt()
        const val FDT_BEGIN_NODE = 1
        const val FDT_END_NODE = 2
        const val FDT_PROP = 3
        const val FDT_NOP = 4
        const val FDT_END = 9

        fun align(v: Int, a: Int): Int = (v + a - 1) / a * a

        private fun readBe32(b: ByteArray, o: Int): Int =
            ((b[o].toInt() and 0xff) shl 24) or ((b[o + 1].toInt() and 0xff) shl 16) or
                ((b[o + 2].toInt() and 0xff) shl 8) or (b[o + 3].toInt() and 0xff)

        fun parseHeader(b: ByteArray): FdtHeader {
            if (b.size < 40) throw FdtException("FDT too small (${b.size} bytes)")
            if (readBe32(b, 0) != FDT_MAGIC) throw FdtException("bad FDT magic 0x${readBe32(b, 0).toUInt().toString(16)}")
            val h = FdtHeader(
                totalsize = readBe32(b, 4), offStruct = readBe32(b, 8), offStrings = readBe32(b, 12),
                offMemRsvmap = readBe32(b, 16), version = readBe32(b, 20), lastCompVersion = readBe32(b, 24),
                bootCpuidPhys = readBe32(b, 28), sizeStrings = readBe32(b, 32), sizeStruct = readBe32(b, 36),
            )
            if (h.version < 16) throw FdtException("unsupported FDT version ${h.version}")
            if (h.totalsize < 40 || h.totalsize > b.size) throw FdtException("FDT totalsize ${h.totalsize} exceeds buffer ${b.size}")
            if (h.offStruct < 40 || h.sizeStruct < 0 || h.offStruct > h.totalsize - h.sizeStruct) throw FdtException("struct block out of range")
            if (h.offStrings < 40 || h.sizeStrings < 0 || h.offStrings > h.totalsize - h.sizeStrings) throw FdtException("strings block out of range")
            return h
        }

        @JvmOverloads
        fun parse(bytes: ByteArray, keepOriginal: Boolean = true): FdtBlob {
            val h = parseHeader(bytes)
            val limit = h.totalsize
            var rsvEnd = h.offMemRsvmap
            if (h.offMemRsvmap >= 40 && h.offMemRsvmap < h.offStruct) {
                while (rsvEnd + 16 <= h.offStruct) {
                    var allZero = true
                    for (i in 0 until 16) if (bytes[rsvEnd + i].toInt() != 0) { allZero = false; break }
                    rsvEnd += 16
                    if (allZero) break
                }
            }
            val reserve = bytes.copyOfRange(h.offMemRsvmap, rsvEnd.coerceAtMost(h.offStruct))
            val stack = ArrayDeque<FdtNode>()
            var root: FdtNode? = null
            var p = h.offStruct
            val structEnd = h.offStruct + h.sizeStruct
            val names = HashMap<Int, String>()
            fun nameAt(off: Int): String = names.getOrPut(off) {
                var e = off
                while (e < limit && bytes[e].toInt() != 0) e++
                bytes.decodeToString(off, e)
            }
            while (p + 4 <= structEnd) {
                val token = readBe32(bytes, p); p += 4
                when (token) {
                    FDT_BEGIN_NODE -> {
                        var e = p; while (e < limit && bytes[e].toInt() != 0) e++
                        val name = bytes.decodeToString(p, e)
                        p = align(e + 1, 4)
                        val node = FdtNode(name)
                        if (stack.isEmpty()) { if (root == null) root = node else throw FdtException("multiple root nodes") }
                        else stack.last().children.add(node)
                        stack.addLast(node)
                    }
                    FDT_END_NODE -> { if (stack.isEmpty()) throw FdtException("unexpected END_NODE") ; stack.removeLast() }
                    FDT_PROP -> {
                        if (p + 8 > structEnd) throw FdtException("truncated property header")
                        val len = readBe32(bytes, p); val nameoff = readBe32(bytes, p + 4); p += 8
                        if (len < 0 || len > structEnd - p) throw FdtException("property length $len out of range")
                        if (nameoff < 0 || nameoff >= h.sizeStrings) throw FdtException("property nameoff $nameoff out of range")
                        val pname = nameAt(h.offStrings + nameoff)
                        val value = bytes.copyOfRange(p, p + len)
                        p = align(p + len, 4)
                        if (stack.isEmpty()) throw FdtException("property outside node")
                        stack.last().props.add(FdtProperty(pname, value))
                    }
                    FDT_NOP -> {}
                    FDT_END -> break
                    else -> throw FdtException("unknown FDT token 0x${token.toString(16)} at ${p - 4}")
                }
            }
            if (stack.isNotEmpty()) throw FdtException("unbalanced FDT nodes")
            val r = root ?: throw FdtException("no root node")
            val original = if (keepOriginal) bytes.copyOfRange(0, h.totalsize) else null
            return FdtBlob(r, reserve, h.version, h.lastCompVersion, h.bootCpuidPhys, original)
        }
    }
}

fun ByteArray.beU32(offset: Int = 0): Long =
    ((this[offset].toLong() and 0xff) shl 24) or ((this[offset + 1].toLong() and 0xff) shl 16) or
        ((this[offset + 2].toLong() and 0xff) shl 8) or (this[offset + 3].toLong() and 0xff)

fun ByteArray.beU64(offset: Int = 0): Long {
    var v = 0L
    for (i in 0 until 8) v = (v shl 8) or (this[offset + i].toLong() and 0xff)
    return v
}

fun ByteArray.u32s(): List<Long> {
    if (size % 4 != 0) return emptyList()
    return (0 until size / 4).map { beU32(it * 4) }
}

fun u32Bytes(v: Long): ByteArray = byteArrayOf(
    ((v ushr 24) and 0xff).toByte(), ((v ushr 16) and 0xff).toByte(), ((v ushr 8) and 0xff).toByte(), (v and 0xff).toByte(),
)
