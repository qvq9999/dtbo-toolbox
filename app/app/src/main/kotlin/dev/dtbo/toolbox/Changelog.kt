package dev.dtbo.toolbox

/** Short release notes shown once on first launch of a new version and in Settings > 更新日志. */
object Changelog {
    data class ReleaseNotes(
        val version: String,
        val code: Int,
        val date: String,
        val features: List<String>,
        val optimizations: List<String>,
    )

    val history: List<ReleaseNotes> = listOf(
        ReleaseNotes(
            version = "0.2.0",
            code = 2,
            date = "2026-12-24",
            features = listOf(
                "新增快充自定义",
                "新增屏幕超频 144 / 165 / 175Hz 档位",
                "新增应用内更新与更新日志",
                "新增 Gitee 镜像入口",
            ),
            optimizations = listOf(
                "优化滑动调节流畅度",
                "优化关机阈值同步逻辑",
                "优化关于卡片与弹窗样式",
                "清理过时代码",
            ),
        ),
        ReleaseNotes(
            version = "0.1.0",
            code = 1,
            date = "2026-12-24",
            features = listOf(
                "公开首版：风驰 HMBird、关机阈值、屏幕超频、AVB 重签与刷写、云控预设",
            ),
            optimizations = listOf(
                "按运行时标识自动识别目标 DTBO 条目",
            ),
        ),
    )

    val latest: ReleaseNotes get() = history.first()
}
