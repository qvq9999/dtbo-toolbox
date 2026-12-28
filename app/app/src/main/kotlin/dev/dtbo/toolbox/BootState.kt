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
    val bootconfigSlot: String?,
) {
    // Properties are useful for the overview but cannot authorize a partition write.
    val permitsWrite: Boolean get() = source == "bootconfig" && isUnlockedOrange && bootconfigSlot != null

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
    // Each property lookup starts a shell. Read only as far as the first usable source.
    val deviceState = cfg["androidboot.vbmeta.device_state"]?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        ?: propValue("ro.boot.vbmeta.device_state").lowercase().takeIf { it == "locked" || it == "unlocked" }
        ?: when (propValue("ro.boot.flash.locked")) {
            "1" -> "locked"
            "0" -> "unlocked"
            else -> "unknown"
        }
    // Only the unlock state and active slot determine the source shown on the flash page.
    // Project and entry hints are optional and used solely for selecting a tree in the editor.
    val fields = listOf("verifiedbootstate", "vbmeta.device_state", "slot_suffix")
    val source = when (fields.count { !cfg["androidboot.$it"].isNullOrBlank() }) {
        fields.size -> "bootconfig"
        0 -> "prop"
        else -> "bootconfig + prop"
    }
    return BootState(
        verifiedBootState = verified,
        deviceState = deviceState,
        dtboIdx = pick("androidboot.dtbo_idx", "ro.boot.dtbo_idx"),
        prjname = pick("androidboot.prjname", "ro.boot.prjname"),
        slotSuffix = pick("androidboot.slot_suffix", "ro.boot.slot_suffix"),
        source = source,
        bootconfigSlot = activeSlotFrom(cfg["androidboot.slot_suffix"]),
    )
}
