package dev.dtbo.core

/**
 * Semantic equivalence of two overlay entries of the same project, ignoring only the hardware
 * variant identity (`oplus,hw-id` / `model`) and phandle renumbering. Fragment numbers are
 * canonicalized by their `__fixups__` target labels, and every 4-byte cell that is a phandle is
 * resolved to the canonical path of its target node, so a structural reference shift never counts
 * as a parameter difference. Used as the guard for defaulting sibling-entry sync ON.
 */
object EntryEquivalence {
    private val IGNORED_ROOT_PROPS = setOf("oplus,hw-id", "model")
    private val METADATA_NODES = setOf("__fixups__", "__symbols__", "__local_fixups__")
    private val IGNORED_PROPS = setOf("phandle", "linux,phandle")

    fun equivalent(a: FdtBlob, b: FdtBlob): Boolean = canonicalProperties(a) == canonicalProperties(b)

    private fun canonicalProperties(blob: FdtBlob): Map<String, List<Pair<String, String>>> {
        val root = blob.root
        val labelsByFrag = HashMap<String, MutableSet<String>>()
        root.child("__fixups__")?.props?.forEach { p ->
            val text = p.value.decodeToString().trimEnd('\u0000')
            for (entry in text.split('\u0000')) {
                if (!entry.startsWith("/")) continue
                val colon = entry.indexOf(':', 1)
                if (colon <= 1 || !entry.startsWith("target:", colon + 1)) continue
                labelsByFrag.getOrPut(entry.substring(1, colon)) { HashSet() }.add(p.name)
            }
        }
        val props = LinkedHashMap<String, List<Pair<String, String>>>()
        val phandleToPath = HashMap<Long, String>()
        fun collect(node: FdtNode, path: String) {
            val list = ArrayList<Pair<String, String>>()
            for (p in node.props) {
                if (p.name in IGNORED_PROPS) continue
                if (path.isEmpty() && p.name in IGNORED_ROOT_PROPS) continue
                list.add(p.name to normalize(p.value, phandleToPath))
            }
            if (list.isNotEmpty()) props[path] = list
            val counts = HashMap<String, Int>()
            for (c in node.children) {
                if (path.isEmpty() && c.name in METADATA_NODES) continue
                val idx = counts[c.name] ?: 0
                counts[c.name] = idx + 1
                val seg = if (idx == 0) c.name else "${c.name}#$idx"
                val childPath = if (path.isEmpty()) seg else "$path/$seg"
                // Fragment identity by target labels (fragment@N itself is renumberable noise).
                val canonPath = if (path.isEmpty() && c.name.startsWith("fragment@")) {
                    val labels = labelsByFrag[c.name].orEmpty().sorted()
                    if (labels.isNotEmpty()) "frag(" + labels.joinToString(",") + ")" else childPath
                } else childPath
                collect(c, canonPath)
            }
        }
        // Canonical path of every node (so phandle targets resolve across fragment renumbering).
        fun canonicalPaths(node: FdtNode, path: String) {
            for (p in node.props) {
                if ((p.name == "phandle" || p.name == "linux,phandle") && p.value.size == 4) {
                    phandleToPath[p.value.beU32()] = path
                }
            }
            val counts = HashMap<String, Int>()
            for (c in node.children) {
                if (path.isEmpty() && c.name in METADATA_NODES) continue
                val idx = counts[c.name] ?: 0
                counts[c.name] = idx + 1
                val seg = if (idx == 0) c.name else "${c.name}#$idx"
                val cp = if (path.isEmpty() && c.name.startsWith("fragment@")) {
                    val labels = labelsByFrag[c.name].orEmpty().sorted()
                    if (labels.isNotEmpty()) "frag(" + labels.joinToString(",") + ")" else seg
                } else if (path.isEmpty()) seg else "$path/$seg"
                canonicalPaths(c, cp)
            }
        }
        canonicalPaths(root, "")
        collect(root, "")
        return props
    }

    private fun normalize(value: ByteArray, phandleToPath: Map<Long, String>): String {
        if (value.isNotEmpty() && value.size % 4 == 0) {
            val sb = StringBuilder()
            for (i in value.indices step 4) {
                if (i > 0) sb.append(',')
                val cell = value.beU32(i)
                val target = phandleToPath[cell]
                sb.append(if (target != null) "@$target" else "#$cell")
            }
            return "u32($sb)"
        }
        return "b64(" + java.util.Base64.getEncoder().encodeToString(value) + ")"
    }
}
