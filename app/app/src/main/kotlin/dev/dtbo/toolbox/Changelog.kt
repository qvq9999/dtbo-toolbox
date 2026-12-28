package dev.dtbo.toolbox

/** Short release notes shown only from Settings > 更新日志. */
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
            version = "0.5.3",
            code = 8,
            date = "2026-12-28",
            features = emptyList(),
            optimizations = listOf(
                "优化显示模式与刷新率测试界面外观",
                "优化运行稳定性",
            ),
        ),
        ReleaseNotes(
            version = "0.5.2",
            code = 7,
            date = "2026-12-27",
            features = emptyList(),
            optimizations = listOf(
                "优化软件运行稳定性与流畅性",
            ),
        ),
        ReleaseNotes(
            version = "0.5.1",
            code = 6,
            date = "2026-12-26",
            features = listOf(
                "云控页显示真实 LSPosed 连接状态：框架 / API、模块启用、com.oplus.cosa 作用域与 Hook 是否加载",
                "云控页显示当前实际使用的云控机型代码，并修正预设写入位置，非默认项目号也能真正生效",
            ),
            optimizations = emptyList(),
        ),
        ReleaseNotes(
            version = "0.5.0",
            code = 5,
            date = "2026-12-26",
            features = listOf(
                "新增 c16 / c17 底包识别：导入镜像按结构特征匹配对应版本的调整项，不再把另一版本的端点误判为已开启",
                "修改页支持手动指定底包、切换条目与同项目变体同步改写（变体语义等价时默认开启）",
                "新增 c16 专属调整项：电量计补偿偏移、移除满充保持时间限制、电量计功能表切换",
                "快充卡片区分镜像当前状态与本次改动，新增「撤销本次快充改动」与「还原官方原厂快充」",
            ),
            optimizations = listOf(
                "修改页导入与提交性能优化：复用已解析 FDT、去掉重复解析与整树深拷贝、优化序列化缓冲",
                "自动识别目标卡片精简布局，标尺与条目按钮改为等宽标签芯片",
                "默认 120Hz 不再向 c16 镜像补写 c17 才有的背光检查属性",
            ),
        ),
        ReleaseNotes(
            version = "0.4.0",
            code = 4,
            date = "2026-12-25",
            features = listOf(
                "快充配套结构开关支持关闭回退原厂：成品或已应用镜像关闭开关时，按内嵌原厂数据精确还原被删节点、属性与 modem_pas 片段",
                "总览新增「显示模式」：手动选择并系统级真实切换设备支持的刷新率与分辨率",
                "总览新增「刷新率测试」：风扇动效 + 实时显示设备当前真实 FPS",
                "屏幕超频新增「自定义刷新率」：支持 120–175 任意值输入（如 170Hz）",
            ),
            optimizations = listOf(
                "结构回退按原厂字节精确回填并保持幂等：还原 fixups / symbols / local_fixups，重编号镜像自动重定向、phandle 冲突自动改号",
                "刷新率测试窗口仅可通过显式关闭键退出，打开期间保持亮屏",
                "更新弹窗可完整显示更新日志，并隐藏 versionCode 技术行",
            ),
        ),
        ReleaseNotes(
            version = "0.3.0",
            code = 3,
            date = "2026-12-25",
            features = listOf(
                "屏幕超频支持原厂回退：成品或已超频镜像选择「默认」时，恢复原厂 60 / 120Hz 时序与背光检查属性",
            ),
            optimizations = listOf(
                "优化默认档回读：恢复后识别为原厂默认，可再次选择 144 / 165 / 175Hz 往返切换",
                "重复选择默认档保持幂等，原厂镜像选择默认不产生改动",
                "更新弹窗支持滚动查看完整发布说明，不再截断修复内容",
            ),
        ),
        ReleaseNotes(
            version = "0.2.0",
            code = 2,
            date = "2026-12-25",
            features = listOf(
                "新增快充自定义：有线 / UFCS / PPS / 电池四页 50 项独立调节与 5 项配套开关",
                "屏幕超频升级：120Hz 默认，新增 144 / 165 / 175Hz 扩展档位",
                "新增页面横向滑动切页与弹窗动效",
                "新增应用内检查更新、更新日志与 Gitee 镜像入口",
            ),
            optimizations = listOf(
                "快充按用途分组：支持整组同步、展开单项微调与松手提交",
                "优化关机阈值同步：按当前镜像阈值回填基线与档位",
                "优化结构项定位：按语义锚点匹配，兼容重编号镜像",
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
}
