package dev.dtbo.toolbox

/** Concise release notes compared with the initial public 0.1.0 release. */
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
                "修改页新增「快充自定义」：有线 / UFCS / PPS / 电池四页，共 50 个独立调节项与 5 个配套结构开关，覆盖充电电流/电压、策略曲线、电量计与配套结构",
                "修改页「屏幕超频」升级：120Hz 为默认官方时序，新增 144 / 165 / 175Hz 第三方扩展档位；仅适配 AB849 P1 A0022，移除旧 AA613 适配",
                "新增应用内更新检查与更新日志：Gitee 优先、GitHub 兜底，校验 SHA-256 与 APK 签名后手动安装；新版本首次打开弹窗展示一次，设置页可随时回看",
                "新增 Gitee 镜像入口，设置页以 GitHub / Gitee 短链接直达仓库",
            ),
            optimizations = listOf(
                "快充调节项与关机阈值改为每项 4 档离散调节，拖动中只更新显示、松手后提交一次，解决滑动卡顿",
                "关机阈值改为 4 档（基线 → 2800 mV），按实际落点同步默认节点与运行时电池深度放电阈值，不再克隆其它电池变体",
                "快充全部调到高档并打开开关后，目标条目非 phandle overlay 内容与参考镜像逐项对齐",
                "刷写页未选择镜像时右上角状态改为「未选择镜像」",
                "关于卡片紧凑排序，更新与更新日志弹窗改为居中 COUI 卡片；清理过时 profile 克隆与无效字段",
            ),
        ),
        ReleaseNotes(
            version = "0.1.0",
            code = 1,
            date = "2026-12-24",
            features = listOf(
                "公开首版：风驰 HMBird 节点、2800–3060 mV 关机阈值、AB849 144Hz 屏幕实验",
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
