package dev.dtbo.toolbox

/**
 * Boot state evidence. Android stores the authoritative bootloader-provided values in
 * /proc/bootconfig (androidboot.*). ro.boot.* properties can be replaced by root modules that
 * hide unlocked boot state, so properties are only used as a fallback.
 */
data class BootState(
    val verifiedBootState: String,
    val deviceState: String,
    val dtboIdx: String,
    val prjname: String,
    val slotSuffix: String,
    val source: String,
) {
    val isUnlockedOrange: Boolean
        get() = verifiedBootState.equals("orange", ignoreCase = true) &&
            deviceState.equals("unlocked", ignoreCase = true)
}

/** Resolves only a real A/B suffix; unknown or missing values must never silently become slot A. */
internal fun activeSlotFrom(raw: String?): String? =
    raw?.trim()?.removePrefix("_")?.lowercase()?.takeIf { it == "a" || it == "b" }

internal fun parseBootConfigText(text: String): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        val eq = line.indexOf('=')
        if (eq <= 0) continue
        val key = line.substring(0, eq).trim()
        val value = line.substring(eq + 1).trim().removeSurrounding("\"")
        if (key.isNotEmpty()) out[key] = value
    }
    return out
}

internal fun bootStateFrom(bootConfigText: String, prop: (String) -> String): BootState {
    val cfg = parseBootConfigText(bootConfigText)
    fun propValue(name: String): String =
        prop(name).trim().takeUnless { it.isEmpty() || it == "-" } ?: ""

    fun pick(configKey: String, propName: String): String =
        cfg[configKey]?.trim()?.takeIf { it.isNotEmpty() } ?: propValue(propName)

    val verified = pick("androidboot.verifiedbootstate", "ro.boot.verifiedbootstate")
        .lowercase().ifEmpty { "unknown" }
    val cfgDeviceState = cfg["androidboot.vbmeta.device_state"]?.trim()?.lowercase()
    val propDeviceState = propValue("ro.boot.vbmeta.device_state").lowercase()
    val lockProp = propValue("ro.boot.flash.locked")
    val deviceState = when {
        !cfgDeviceState.isNullOrEmpty() -> cfgDeviceState
        propDeviceState == "locked" || propDeviceState == "unlocked" -> propDeviceState
        lockProp == "1" -> "locked"
        lockProp == "0" -> "unlocked"
        else -> "unknown"
    }
    val fromBootConfig = !cfg["androidboot.verifiedbootstate"].isNullOrBlank() ||
        !cfg["androidboot.vbmeta.device_state"].isNullOrBlank()
    return BootState(
        verifiedBootState = verified,
        deviceState = deviceState,
        dtboIdx = pick("androidboot.dtbo_idx", "ro.boot.dtbo_idx"),
        prjname = pick("androidboot.prjname", "ro.boot.prjname"),
        slotSuffix = pick("androidboot.slot_suffix", "ro.boot.slot_suffix"),
        source = if (fromBootConfig) "bootconfig" else "prop",
    )
}
