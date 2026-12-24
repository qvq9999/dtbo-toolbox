package dev.dtbo.toolbox

/** Persisted DTBO output destination. A null tree URI means the public Download collection. */
data class ExportLocation(
    val treeUri: String? = null,
    val label: String = DEFAULT_LABEL,
) {
    val isDefault: Boolean get() = treeUri.isNullOrBlank()
    val displayLabel: String get() = if (isDefault) DEFAULT_LABEL else label.ifBlank { CUSTOM_FALLBACK }

    companion object {
        const val DEFAULT_LABEL = "Download"
        const val CUSTOM_FALLBACK = "自定义目录"
    }
}

object ExportNaming {
    fun sanitize(requestedName: String): String =
        requestedName.substringAfterLast('/').substringAfterLast('\\')
            .replace("\u0000", "").trim().ifEmpty { "dtbo_export.img" }

    fun unique(requestedName: String, existing: Set<String>): String {
        if (requestedName !in existing) return requestedName
        val dot = requestedName.lastIndexOf('.')
        val base = if (dot > 0) requestedName.substring(0, dot) else requestedName
        val extension = if (dot > 0) requestedName.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = "$base ($index)$extension"
            if (candidate !in existing) return candidate
            index++
        }
    }
}
