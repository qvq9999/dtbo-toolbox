package dev.dtbo.toolbox

import kotlin.math.abs

// Use the same rounding as the picker. In particular 59.94 and 60 are separate choices.
private fun sameRate(a: Float, b: Float) = abs(a - b) <= 0.005f || formatRefreshRate(a) == formatRefreshRate(b)

internal fun DisplayModeOption.matchesMode(actual: DisplayModeOption?) =
    actual != null && width == actual.width && height == actual.height && sameRate(refreshRate, actual.refreshRate)

/** Only numeric values or an absent key are valid. Never replay arbitrary shell output. */
internal data class DisplaySettings(val values: List<String>, val preferred: String) {
    init {
        require(values.size == keys.size && values.all { it == "null" || number.matches(it) })
        require(preferred == "null" || mode.matches(preferred))
    }

    fun encode() = (values + preferred).joinToString("\n")

    val hasVendorSettings: Boolean get() = values.drop(2).any { it != "null" }

    fun writeCommand(user: Int, includeVendor: Boolean = true): String {
        require(user >= 0)
        val preference = if (preferred == "null") "cmd display clear-user-preferred-display-mode 0"
            else "cmd display set-user-preferred-display-mode $preferred 0"
        // Apply the policy selector before its limits. A policy change can reset the rate keys.
        // Keep the snapshot order unchanged for users upgrading from the previous preview.
        val order = if (includeVendor) listOf(4, 2, 3, 0, 1) else listOf(0, 1)
        val commands = order.map { index ->
            val key = keys[index]
            val value = values[index]
            val command = if (value == "null") "settings --user $user delete $key"
            else "settings --user $user put $key $value"
            "$command || failed=${KEY_ERROR + index}"
        }
        // Continue recovery after a failure. Report the last failed field without exposing shell output.
        return commands.joinToString("; ", "failed=0; $preference || failed=$PREFERENCE_ERROR; ", "; exit \$failed")
    }

    fun equivalent(other: DisplaySettings): Boolean {
        fun equal(a: String, b: String) = a == b || (a != "null" && b != "null" && a.toDouble() == b.toDouble())
        val a = preferred.split(' ')
        val b = other.preferred.split(' ')
        return a.size == b.size && a.zip(b).all { equal(it.first, it.second) } &&
            values.zip(other.values).all { equal(it.first, it.second) }
    }

    /** A ROM need not store the optional OPlus hints. Restoration still checks all six fields. */
    fun mismatch(option: DisplayModeOption, allowRateOnly: Boolean = false): String? {
        val mode = preferred.split(' ')
        if (preferred == "null") {
            if (!allowRateOnly) return "系统未保存显示偏好"
        } else if (mode[0].toInt() != option.width || mode[1].toInt() != option.height ||
            !sameRate(mode[2].toFloat(), option.refreshRate)) {
            return "系统偏好回读为 ${mode[0]}×${mode[1]} · ${mode[2]}Hz"
        }
        for (i in 0..1) {
            val hz = values[i].toFloatOrNull()
            if (hz == null || !sameRate(hz, option.refreshRate)) {
                val label = if (i == 0) "最高" else "最低"
                return "系统${label}刷新率回读为 " + if (hz == null) "未设置" else formatRefreshRate(hz)
            }
        }
        return null
    }

    companion object {
        private val keys = listOf(
            "system peak_refresh_rate", "system min_refresh_rate",
            "secure oplus_customize_peak_refresh_rate", "secure oplus_customize_min_refresh_rate",
            "secure oplus_customize_screen_refresh_rate",
        )
        private const val PREFERENCE_ERROR = 40
        private const val KEY_ERROR = 41
        fun writeFailure(exit: Int): String {
            val field = when (exit) {
                PREFERENCE_ERROR -> "显示偏好"
                in KEY_ERROR until KEY_ERROR + keys.size -> keys[exit - KEY_ERROR].substringAfter(' ')
                else -> return "显示设置写入失败（退出码 $exit）"
            }
            return "$field 写入失败"
        }

        private val number = Regex("""-?[0-9]{1,9}(?:\.[0-9]{1,9})?""")
        private val mode = Regex("""[0-9]{1,6} [0-9]{1,6} [0-9]{1,6}(?:\.[0-9]{1,9})?""")

        fun target(option: DisplayModeOption): DisplaySettings {
            val rate = option.refreshRate.toString().removeSuffix(".0")
            return DisplaySettings(listOf(rate, rate, rate, rate, "0"), "${option.width} ${option.height} $rate")
        }

        fun readCommand(user: Int): String {
            require(user >= 0)
            return keys.joinToString(" && ") { "settings --user $user get $it" } +
                " && cmd display get-user-preferred-display-mode 0"
        }

        fun decode(text: String): DisplaySettings {
            val lines = text.trim().lines().map { it.trim() }
            val preferred = lines.last().removePrefix("User preferred display mode:").trim()
                .replace(Regex("""[ \t]+"""), " ")
            return DisplaySettings(lines.dropLast(1), preferred)
        }
    }
}

/** Invoked on an IO worker. Commit the first snapshot before changing any system preference. */
internal class DisplayTransaction(
    private val user: Int,
    private val run: (String) -> ShellResult,
    private val load: () -> String?,
    private val store: (String?) -> Boolean,
    private val oplus: Boolean = false,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) {
    private fun read(): DisplaySettings? {
        val result = run(DisplaySettings.readCommand(user))
        if (!result.ok) return null
        return runCatching { DisplaySettings.decode(result.text) }.getOrNull()
    }

    // Poll settings without reissuing writes. SettingsProvider and DisplayManager settle separately.
    private fun awaitSettings(matches: (DisplaySettings) -> Boolean): DisplaySettings? {
        var latest: DisplaySettings? = null
        repeat(3) { attempt ->
            if (attempt > 0) pause(300)
            latest = read()
            if (latest?.let(matches) == true) return latest
        }
        return latest
    }

    private fun restoreSnapshot(settings: DisplaySettings): Boolean {
        val changed = run(settings.writeCommand(user))
        return changed.ok && awaitSettings(settings::equivalent)?.let(settings::equivalent) == true
    }

    private sealed interface Outcome
    private data class Applied(val rateOnly: Boolean) : Outcome
    private data class Failed(val reason: String, val retry: Boolean = false) : Outcome

    private fun attempt(
        option: DisplayModeOption,
        includeVendor: Boolean,
        allowRateOnly: Boolean,
        polls: Int,
        current: () -> DisplayModeOption?,
    ): Outcome {
        val written = run(DisplaySettings.target(option).writeCommand(user, includeVendor))
        if (!written.ok) return Failed(DisplaySettings.writeFailure(written.exit))

        fun readback(): Outcome {
            val settings = awaitSettings { it.mismatch(option, allowRateOnly) == null }
                ?: return Failed("无法回读完整显示设置")
            val problem = settings.mismatch(option, allowRateOnly)
            return if (problem == null) Applied(settings.preferred == "null") else Failed(problem, retry = true)
        }
        val initial = readback()
        if (initial is Failed) return initial

        // Reject a transient match. Recheck the settings and the panel after two matching samples.
        var actual: DisplayModeOption? = null
        var consecutive = 0
        repeat(polls) {
            pause(250)
            actual = current()
            consecutive = if (option.matchesMode(actual)) consecutive + 1 else 0
            if (consecutive == 2) {
                val confirmed = readback()
                if (confirmed is Failed) return confirmed
                actual = current()
                if (option.matchesMode(actual)) return confirmed
                consecutive = 0
            }
        }
        val last = actual ?: return Failed("无法读取屏幕当前档位")
        val detail = if (option.matchesMode(last)) "屏幕未稳定在目标档位" else "屏幕实际为 ${last.label}"
        return Failed(detail, retry = true)
    }

    fun change(option: DisplayModeOption, current: () -> DisplayModeOption?): String {
        val previous = read() ?: return "无法读取完整显示设置，未切换，请检查 root 和系统支持"
        val saved = load()
        val first = saved == null
        if (saved != null && runCatching { DisplaySettings.decode(saved) }.isFailure) return "原设置记录异常，未切换"
        // Some builds retain no per-display preference for a rate-only change. Require proof of a
        // real transition at the same resolution, both rate bounds, and no previous preference.
        val start = current() ?: return "无法读取屏幕当前档位，未切换"
        val allowRateOnly = previous.preferred == "null" && start.width == option.width &&
            start.height == option.height && !option.matchesMode(start)
        if (first && !store(previous.encode())) {
            store(null)
            return "无法保存原显示设置，未切换"
        }
        val result = runCatching {
            val fallback = oplus || previous.hasVendorSettings
            val standard = attempt(option, includeVendor = false, allowRateOnly, if (fallback) 6 else 16, current)
            if (fallback && standard is Failed && standard.retry) {
                attempt(option, includeVendor = true, allowRateOnly, 16, current)
            } else standard
        }.getOrElse { Failed("读取或写入显示模式异常") }
        val failure = when (result) {
            is Applied -> return "已切换至 ${option.label}" + if (result.rateOnly) "（系统未保存显示偏好）" else ""
            is Failed -> result.reason
        }
        val restored = runCatching { restoreSnapshot(previous) }.getOrDefault(false)
        if (restored && first) store(null)
        val recovery = if (restored) "已恢复切换前的设置" else "恢复未通过回读，请重试恢复原设置"
        return "切换至 ${option.label} 失败，$failure。$recovery"
    }

    fun restore(): String {
        val saved = load() ?: return "没有保存的原设置"
        val original = runCatching { DisplaySettings.decode(saved) }.getOrNull() ?: return "原设置记录异常，未写入"
        if (!restoreSnapshot(original)) return "恢复未通过回读，请重试"
        return if (store(null)) "已恢复原显示设置" else "已恢复设置，清除记录失败"
    }
}
