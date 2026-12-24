# 工作区两代 DTBO 适配与字段识别报告

日期：2026-12-23

## 1. 结论

软件现在能按**导入文件自身的内核数据**识别并编辑两套样本，而不是一律拿当前手机的 `panelName` 和 `dtbo_idx` 套上去：

| 项目 | c17-300 / Sun | 旧版 / volcano-Prado |
|---|---|---|
| 真实二进制 | `analysis/device/real-dtbo-a.img` | `dtbo700.img` |
| 文本参考 | `references/c17-300版本/dts` | `references/out/dts` |
| SHA-256 | `9162096d9489324261627a8954f4457e3734003d982890fcec977c0b391c7353` | `fc9e63cebe4301b8b4e48b8db06dbb660d5b473c2ba3b9ddca1f3eae08403647` |
| DTBO 条目 | 6 | 10 |
| 平台/型号 | `Sun MTP,pista` | `volcano MTP, Prado` 系列 |
| `oplus,project-id` | `0x605f`、`0x605e`、`0x6018`（每项两套硬件变体） | `0x6507`、`0x6505 0x6506`（多 cell）、`0x64d3` |
| 已适配显示节点 | `qcom,mdss_dsi_panel_AB849_P_1_A0022_dsc_cmd` | `qcom,mdss_dsi_panel_AA613_P_3_A0034_dsc_vid`、`qcom,mdss_dsi_panel_AA613_P_7_A0034_dsc_vid` |
| 样本实际目标 | 项目 `0x6018=24600` 命中 #2/#4，按 `ro.boot.dtbo_idx=2` 取 **#2** | 运行环境项目 `0x6018` 不在镜像中；#2 是带已验证显示节点的 Prado `0x64d3` 条目，离线编辑取 **#2** |

**兼容性边界**：旧版不是 RMX5010 的同项目固件。它的项目号、平台、面板（AA613，而当前手机 cmdline 为 AB849）都不同，镜像内没有任何 `0x6018` 条目。因此它在软件里可用于离线查看、修改字段、重签和导出，但不能当作当前手机可直接启动的兼容包刷入；真实超频效果也未通过刷机/硬件测试。

## 2. 自动目标识别

核心实现：`app/core/dtbo/src/main/kotlin/dev/dtbo/core/DtboCompatibility.kt`。

每个条目读取：

- `oplus,project-id`：按大端 u32 数组读取，支持一个条目声明多个项目，例如旧版 #1 的 `[0x6505, 0x6506]`。
- `oplus,hw-id`、`qcom,msm-id`、`qcom,board-id`、`model`。
- `DisplayInspector.panels(blob)` 的全部真实面板节点，以及 `DisplayEditor.supportedPanels(blob)` 中“已适配且确有原生 120Hz timing”的节点。

选择顺序：

1. **本机当前槽分区**：直接采用 bootloader 给出的有效 `ro.boot.dtbo_idx`，同时记录项目/面板是否一致。
2. **外部镜像**：若本机项目号在条目的 project-id 列表里，优先取 `dtbo_idx` 指向且命中的条目，否则取命中项。
3. 项目不匹配时，先找包含本机运行时同名面板的条目。
4. 仍无匹配时，只在**该导入镜像**中找含已验证显示 profile 的条目；若 bootloader 索引指向的条目确有 profile（旧版 #2），保留该索引；否则取首个可调条目。原因文本明确显示“离线镜像…本机项目不在此镜像，仅修改该文件”。

这修正了两个问题：旧版 `project-id` 多 cell 以前读不到；外部镜像条目 #2 被直接当作运行分区 #2 并只报“不一致”。

## 3. 显示字段适配

核心实现：`app/core/dtbo/src/main/kotlin/dev/dtbo/core/DisplayEditor.kt`。

两代都使用 `qcom,mdss-dsi-display-timings/timing@*/` 子节点。`autoDiscover` 只由 App 的扫描/计划路径启用：

- 若所选条目存在运行时同名面板（c17 的 AB849），只处理它；存在但不在白名单则拒绝，不改别的面板。
- 若运行时面板不在该条目（导入旧版时的 AB849），从该条目实际节点中选已适配 profile（AA613 P3/P7）。
- 严格 API 默认仍按精确面板名，不影响原有调用/测试。

只编辑 fps=120 的 timing 子节点：

1. `qcom,mdss-dsi-panel-framerate`：120 → 144。
2. `qcom,mdss-dsi-panel-clockrate`（仅 u32 且范围合理）：按 144/120 缩放并四舍五入。
3. `oplus,adfr-min-fps-mapping-table`（仅当节点确实有该属性且首项为 120）：首项改 144，其余项原样保留。

不动 60/90 等非 120 timing，不改其它面板、DSC/PHY、面板命令表或电压/电流表。

### 3.1 c17：AB849 P1 A0022

- 主节点两个 120Hz timing：`timing@sa_fhd_120`、`timing@oa_fhd_120`；`timing@sa_fhd_60` 保持 60。
- 两个 120Hz timing：帧率 `120→144`，时钟 `0x42603000 (1,113,600,000) → 0x4fa6a000 (1,336,320,000)`。
- 真机 UI 点“超频 144Hz”后改动预览为 6 项：最高刷新率×2、面板像素时钟×2、ADFR 最高帧率×2。
- 其它 AB849 变体（t0evt/bigdc/smalldc 等）及 AA545/nt37801/模拟面板均未改。

### 3.2 旧版：AA613 P3/P7 A0034

- #2 条目实际含 `qcom,mdss_dsi_panel_AA613_P_3_A0034_dsc_vid`、`qcom,mdss_dsi_panel_AA613_P_7_A0034_dsc_vid`，各有一个 `timing@0`，原生帧率均 120。
- P3：时钟 `0x5192d000 (1,368,576,000) → 0x61e36000 (1,642,291,200)`。
- P7：时钟 `0x51ee5d80 (1,374,576,000) → 0x62513d00 (1,649,491,200)`。
- 两节点都没有 `oplus,adfr-min-fps-mapping-table`，因此只生成 4 项改动：最高刷新率×2、面板像素时钟×2；不伪造 ADFR。
- ft8726、vtdr6130、nt37801、模拟面板等其它节点保持原值。

## 4. 通用调校模块的真实二进制覆盖

`WorkspaceVersionTest.allGenericTuningModulesRecognizeBothGenerations` 直接解析两包 #2 条目并重建：

| 模块 | c17 真实镜像 #2 | 旧版 dtbo700 #2 |
|---|---|---|
| 风驰 HMBird | 定位 `&soc` 的 fragment@15/42，镜像中已存在，无需重复 | 定位 `&soc` 的 PMIC 日志锚点，可插入 `oplus,hmbird/version_type/type=HMBIRD_OGKI` |
| 热区识别 | 97 个 trip | 26 个 trip |
| 温控 +10°C | 21 个非保护 trip 改动 | 2 个可移动非保护 trip 改动（其余为保护/越界或不可移动） |
| 关机阈值属性 | 6 个 | 3 个（原值 2750/2650 mV） |
| 阈值降到 2600mV | 6 项下调 | 3 项下调 |
| 充电数组属性 | 16 组 | 8 组 |
| 电流上限 3000mA | 2 组下调 | 4 组下调 |
| 充电电压限幅 | 最高基准 4590mV，8 组下调 | 最高基准 4630mV，2 组下调 |
| 重建校验 | 仅 #2 变化，其余 5 条逐字节一致 | 仅 #2 变化，其余 9 条逐字节一致 |

## 5. 验证与产物

- 核心单测 14 项（CoreTest 9、DeviceDump 1、WorkspaceVersionTest 4）全部通过；App 单测 7 项全部通过，共 21 项。
- 真机（RMX5010，Android 17）安装最终包，先读当前槽确认 `AB849 P1 A0022`，点 144Hz 后 UI 显示 6 项改动；再以 `ACTION_VIEW` 导入 `dtbo700.img` 测试副本，自动目标显示离线镜像 #2 + AA613 P3/P7，点 144Hz 后显示 4 项改动。未执行真实写入。
- 最终 APK：`dist/DTBOToolbox-0.1.0-debug.apk`，32,593,057 字节，SHA-256 `0A3EC6C5E7210DFEA4BDB37D7A093A972F13B3E444AB1EE46A356DBE64140CCA`。
- 测试导入副本已删除，缓存会话已清，App 留在干净启动状态。原 `dtbo700.img`、`real-dtbo-a.img` 未修改。
