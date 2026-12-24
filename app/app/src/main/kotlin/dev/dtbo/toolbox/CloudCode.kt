package dev.dtbo.toolbox

/** Shared validation for the cloud project code used by the UI, cache rewrite and LSPosed hook. */
object CloudCode {
    const val DEFAULT = "24831"
    private val REGEX = Regex("^[0-9]{5,6}$")

    fun isValid(value: String): Boolean = REGEX.matches(value.trim())

    fun sanitize(value: String?): String = value?.trim()?.takeIf { isValid(it) } ?: DEFAULT
}
