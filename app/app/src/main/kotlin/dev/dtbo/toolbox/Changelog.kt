package dev.dtbo.toolbox

/** Concise release notes shown on first launch of a new version and in Settings > 更新日志. */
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
                "新增应用内更新检查：Gitee 优先、GitHub 兜底，支持 SHA-256 与 APK 签名校验后手动安装",
                "新增历史更新日志：新版本首次打开自动展示，设置页可随时回看",
                "新增 Gitee 镜像仓库入口，设置页以 GitHub / Gitee 短链接直达",
                "新增快充自定义：有线 / UFCS / PPS / 电池四页共 50 个独立调节项与 5 个结构开关",
                "屏幕档位调整为 120Hz 默认与 144 / 165 / 175Hz 第三方扩展值",
            ),
            optimizations = listOf(
                "快充每项与关机阈值改为 4 档离散调节，拖动中只更新显示、松手后提交，避免滑动卡顿",
                "关机阈值按实际落点同步默认节点与运行时电池阈值，不克隆其它电池变体",
                "快充全部高档与结构开关启用后，目标条目非 phandle overlay 内容与参考成品逐项对齐",
                "刷写页未选择镜像时右上角显示「未选择镜像」",
                "关于卡片精简为紧凑布局，新增居中 COUI 更新弹窗；清理过时 profile 克隆与无效字段",
            ),
        ),
        ReleaseNotes(
            version = "0.1.0",
            code = 1,
            date = "2026-12-24",
            features = listOf(
                "公开首版：DTBO 解析、风驰 HMBird 节点、关机阈值与 AB849 144Hz 屏幕实验",
                "AVB testkey 重签、当前槽刷写与刷入前原版备份",
                "云控项目号预设与 LSPosed 机型伪装模块",
            ),
            optimizations = listOf(
                "按运行时 project-id / hw-id 与面板自动识别目标条目，非目标条目逐字节保留",
            ),
        ),
    )

    val latest: ReleaseNotes get() = history.first()
}
