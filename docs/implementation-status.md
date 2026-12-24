# DTBO 工具箱 v0.1.0（公开首版）— 实现与验证状态

> 最新版本：2026-12-24 **公开 0.1.0（versionCode 1）**  
> 安装包：`dist/DTBOToolbox-0.1.0-release.apk`（27,823,004 字节，SHA-256 `73325B3AC77DBABF310A82A2E8031CD7C23F0D215F7AFCD11D53EE3EA1004F99`）  
> 工作区整理：参考材料已统一归档到 `references/`；旧版 APK、调试 APK、临时截图/日志/UI dump 与构建缓存已清理。

## 0. 公开首版 0.1.0 更新：修改页命名、关于卡片与 GitHub README

- **版本重置为公开首版**：`versionName = "0.1.0"`、`versionCode = 1`。内部开发阶段曾迭代到 `0.4.0 (4)`，公开开源版按要求重新从 `0.1.0` 起版；`dist/` 仅保留当前公开 `DTBOToolbox-0.1.0-release.apk`，仍使用既有项目 Release 密钥签名（证书 SHA-256 `fc5fc9ad41782b6614e64a1a49f2ebae21717647f8a05d9fb3515b286f3f71ad`）。
- **调校页改名修改页**：底部导航标签与顶栏标题由“调校”改为“修改”，`TuningPage` 重命名为 `ModifyPage`；“当前调校结果 / 暂无调校改动 / 正在计算调校结果”等界面与状态提示同步改为“当前修改结果 / 暂无修改项 / 正在计算修改结果”等表述。
- **设置页“其他”改名“关于”**：卡片标题改为“关于”，副标题为“项目信息与 GitHub 仓库”；内容改为项目名、GitHub 仓库地址（`GITHUB_REPO_URL`）、适配机型 `真我 GT7 Pro（RMX5010）` 和版本号，不再显示兼容范围。GitHub 行改为可点击链接，点击通过 `Intent.ACTION_VIEW` 打开 `https://github.com/qvq9999/dtbo-toolbox`。设置页副标题同步为“保存位置 · 刷入 · 关于”。
- **GitHub README 与预览卡片**：新增根目录 `README.md`，包含项目介绍、预览卡片图 `docs/preview-card.png`（Pillow 绘制并检查）、四个功能预览卡片、核心功能说明、真我 GT7 Pro 专属适配警告、使用条件/AVB testkey 边界、构建测试说明与目录结构；新增 `.gitignore` 忽略 `keystore.properties`、`release-signing/`、`*.jks`、构建缓存与 `local.properties`，防止私钥入库。
- **开源构建签名兼容**：`app/build.gradle.kts` 在存在 `app/keystore.properties` 时使用项目 Release 密钥签名；无该文件的外部开发者仍可正常配置与构建，Release 生成未签名 APK，Debug 使用默认调试签名。
- **GitHub 仓库创建**：使用本机保存的 GitHub 令牌创建公开仓库 `qvq9999/dtbo-toolbox`，描述为“真我 GT7 Pro（RMX5010）DTBO 二进制解析、修改、AVB 重签与刷写工具”，主题包含 `android`、`dtbo`、`realme`、`avb`、`jetpack-compose`、`kotlin`。
- **测试与真机验证**：`:core:dtbo:test` + `:app:testDebugUnitTest` 共 42 项（39 通过、0 失败、3 跳过，跳过原因仍为旧版 `dtbo700.img` 夹具缺失）；`lintDebug` 0 error；`assembleDebug` 与 `assembleRelease` 成功，`apksigner verify --print-certs` 通过。手机安装公开 0.1.0（versionCode 1）后实测底部导航显示“总览 / 修改 / 云控 / 刷写 / 设置”，设置页“关于”卡片显示 GitHub 地址、`真我 GT7 Pro（RMX5010）` 与 `0.1.0 (1)`，无兼容范围行；点击 GitHub 行成功唤起系统“打开 GitHub”确认弹窗，测试后取消，未执行任何分区写入。

## 0A. v0.4.0 内部开发版历史：仅当前槽刷入、刷入卡片重排与设置底部精简

> 版本：0.4.0（versionCode 4）  
> 产物：`dist/DTBOToolbox-0.4.0-release.apk`（27,823,004 字节，SHA-256 `4369039B6D1C597873638AB68F05F4FE1D46D327C7BE44DEB738733782D1712E`）

- **移除槽位选择，始终刷当前活动槽**：删除 `AppState.targetSlot`、`updateTargetSlot()`、`confirmedFlashSlot` / `confirmedExternalSlot` 作为可选槽状态的用途以及 `KEY_BUNDLE_TARGET_SLOT`；刷入确认绑定运行时当前槽（`activeSlot`）与计划版本 / 外部镜像 SHA-256 及备份开关。`activeSlot` 仅接受 `_a/a` 或 `_b/b`（`activeSlotFrom`），无法识别时禁止刷入，不再回退到 A 槽。
- **Engine 统一派生目标分区并复核槽位**：`flashSignedToPartition(context, image, activeSlot, saveBackup)` 不再接收调用方分区路径，内部派生 `/dev/block/by-name/dtbo_<activeSlot>`；写入前重新读取 bootconfig 当前槽位，无法确认或与目标槽不一致均拒绝写入。`FlashResult` 增加 `backupLocation`，供成功后的刷写卡片显示实际备份路径。
- **刷入 DTBO 卡片重做**：删除 A/B 槽位按钮和长串技术状态注释；卡片右上角显示状态胶囊（`可刷入 / 待确认 / 处理中 / 已完成 / 不可刷入`），主体仅保留目标、来源、备份、外部镜像的大小/校验/摘要、必要的状态/结果与“选择 dtbo.img + 主操作按钮”。主按钮文案按状态切换为“重签并保存镜像 / 刷入所选镜像 / 确认写入当前槽 A / 当前设备不可刷入 / 重启设备”等。备份行在写入前显示当前策略与保存目录，成功后显示实际备份文件位置。
- **设置页底部不再显示状态消息**：删除底部 `settingsMessage` 文本块、`settingsMessage` / `settingsMessageIsError` 状态与 `setSettingsMessage()`；保存位置、缓存清理、开关切换结果只写入日志，不在设置页底部额外显示文字。
- **真机验证（RMX5010，Android 17）**：已安装 0.4.0（versionCode 4）。实测刷写页无“选择槽位”、A 槽/B 槽选择按钮，显示“目标：当前槽 A · dtbo_a”；备份行正确反映设置中的关闭状态（当前手机持久化值为关闭）；调校无改动时显示“不可刷入 / 暂无调校改动”。读取本机 DTBO（6 条目、25,165,824 字节）后刷写卡片来源与门禁状态正常。设置页开关切换开/关时底部均无状态文本，测试后恢复原来的关闭状态。**未执行实际分区写入或重启**。
- **构建验证**：`core:dtbo:test` + `app:testDebugUnitTest` 共 42 项（39 通过、0 失败、3 跳过，跳过原因仍为旧版 `dtbo700.img` 夹具缺失；新增 `activeSlotFrom` 严格槽位解析测试）；`:app:lintDebug` 0 error；`:app:assembleDebug` 与 `:app:assembleRelease` 成功。

## 0B. v0.3.0 内部开发版历史：云控收敛、刷写页命名与刷入前备份开关

> 版本：0.3.0（versionCode 3）  
> 产物：`dist/DTBOToolbox-0.3.0-release.apk`（27,823,004 字节，SHA-256 `44056A9107DFCE2C5F519ED886CF31CAD0D65BD194B6D8D21E6D21A2611FC4DF`）

- **云控页移除自定义机型代码**：删除输入卡片、`customPrjCode` 状态、`updateCustomPrjCode` / `saveCustomPrjname`、`CloudCode.normalizeInput` 与对应测试；云控页恢复为四个预设卡片 + 一键应用并重置云控，`CloudCode.isValid/sanitize` 仍用于预设校验、云控 XML 回写与 LSPosed 模块读取校验。
- **产物页改名刷写页**：底部导航标签与顶栏标题统一改为“刷写”，页面内部 `OutputPage` 重命名为 `FlashPage`；副标题为“当前槽 X · 刷写与备份”，设置页副标题同步为“保存位置 · 刷入 · 缓存”。
- **调校页改动预览精简**：移除卡片副标题说明、空状态提示、只读能力说明、签名信息注释、“其余 X 组未展开”提示与“重新计算”按钮（同时删除 `AppState.rebuildPlan`）；预览不再限制 18 组，全部改动分组展示，仅保留待写入设置、实际改动列表与“生成并导出修改版”按钮。
- **设置页新增“刷入前保存原版镜像”开关**：由 `AppSettings` 持久化到 `dtbo_settings/backup_before_flash`，默认开启。开启时 `Engine.flashSignedToPartition` 在写入前读取当前槽原版镜像、保存到配置的 DTBO 位置并回读 SHA-256 校验，失败则中止写入；关闭时跳过 `saveTargetBackup`，不自动保存原版镜像，`FlashResult.backupName` 为空，状态消息明确提示“未保存原版备份（设置已关闭）”。方案重签刷入与外部签名镜像刷入共用该开关；切换开关会重置已确认的刷入状态，并在确认提示中显示本次是否保存原版镜像。
- **设置页其他卡片优化**：保存位置卡片压缩为“当前路径 + 状态 + 选择/恢复默认”；缓存管理文案缩短为“清理解包/打包缓存、旧会话副本与 AVB 临时文件，保留当前会话镜像”，按钮改为“清理缓存”；“其他”卡片只保留当前会话（大小/条目）、默认位置与版本，移除与刷入设置重复的备份说明。
- **真机验证（RMX5010，Android 17）**：已安装 0.3.0（versionCode 3）。实测底部导航显示“刷写”；云控页无“自定义机型代码”卡片/保存按钮；设置页显示“刷入前保存原版镜像”开关且默认开启，可切换为关闭并提示“已关闭：刷入时不自动保存原版镜像”，再切回开启；读取本机 DTBO 后进入调校页，改动预览卡片仅显示“待写入设置 / 0 项 / 生成并导出修改版”，无注释文案与“重新计算”按钮；刷写页顶栏/标签为“刷写”，显示导出镜像、刷入 DTBO 与日志。
- **构建验证**：`core:dtbo:test` + `app:testDebugUnitTest` 共 41 项（38 通过、0 失败、3 跳过，跳过原因仍为旧版 `dtbo700.img` 夹具缺失）；`:app:lintDebug` 0 error；`:app:assembleDebug` 与 `:app:assembleRelease` 成功。

## 0C. v0.2.0 内部开发版历史：设置页、调校精简与自定义云控机型代码

> 版本：0.2.0（versionCode 2）  
> 产物：`dist/DTBOToolbox-0.2.0-release.apk`（27,823,000 字节，SHA-256 `CA5A0B0A365133FE0B52EECFD49D3E58BB736C852FF43AE783BFEAA098FCC21D`）

### 0.1 导航栏新增“设置”页

- 底部 Liquid Glass 导航扩展为五页：总览 / 调校 / 云控 / 产物（v0.3.0 起改名刷写）/ 设置；saved-instance 的 tab 与滚动状态范围同步为 `0..4`。
- **DTBO 保存位置**：默认仍为公共 `Download`（Android 10+ 走 MediaStore，Android 8/9 走旧公共目录权限）；可在设置页通过系统 SAF 文件夹选择器指定自定义目录，`takePersistableUriPermission` 持久化读写授权。原版导出、修改版重签导出、刷入前自动备份和“重签并保存镜像”全部统一读取该位置；写入后回读 SHA-256，重名自动追加 ` (1)`、` (2)`，失败删除未完成文件。自定义目录授权失效时会明确提示重新选择；可一键恢复默认 Download。保存位置变更会使旧的“已保存签名镜像”缓存与刷入确认失效。
- **缓存管理**：设置页展示受管缓存的文件数与大小，可一键清理旧版 `unpack`/`repack`、`files/session`、`files/backups`、`cache/session` 旧会话副本、`cache/avb_tmp`、`avb_sign_*`、`avb_verify_*`、`avb_inspect_*`、`flash_signed_*` 与 `files/bin` 打包工具缓存。清理时保留当前活动会话镜像（`cache/session/<token>.img`），因此同进程 Activity 重建仍可恢复当前任务；新启动或任务结束时由 `CacheManager.clear` 清理全部受管缓存。不会删除用户导出的 DTBO 或偏好设置。
- **其他**：显示当前会话镜像大小/条目数、默认保存位置、刷入备份位置说明与版本号；提供“恢复默认保存位置”。

### 0.2 调校页功能收敛与残留清理

- 调校页只保留：**风驰 HMBird 节点**、**关机阈值**（2800–3060 mV 双向，运行时电池 profile 补齐与深度放电保护联动）、**屏幕超频 144Hz 实验档**（AB849 新增独立档位并保留原生 120Hz；AA613 P3/P7 原逻辑）。移除温控滑杆/卡片、充电电流上限、充电电压降幅及相关文案。
- 核心库 `Patches.kt` 删除 `ThermalEditor`/`ThermalTrip`、`PowerEditor` 的充电数组、电流/电压封顶、峰值与非法表检测代码；`ensureRuntimeProfile` 仅服务关机阈值的运行时 profile 补齐。`Engine.buildPlan` 签名收敛为 `hmbirdOn, shutdownTargetMv, refreshTargetHz, panelName, batteryType`，删除 `Engine.thermal/panels/chargeArrays/chargeBaseline/maxChargeVoltage` 与 `ChargeBaseline`。
- `AppState` 删除温控/充电状态、saved-state 键与更新方法；`AppUi` 删除对应卡片、友好名称分支与标签颜色。旧充电基线测试已移除，新增关机计划真实镜像回归。

### 0.3 云控页自定义机型代码（已在 v0.3.0 删除）

- 新增 `CloudCode` 统一校验/规范化：5–6 位数字项目号、输入自动过滤非数字并限制 6 位、存储值非法时回退默认 `24831`。UI、`CloudReset` 与 `CloudControlModule` 共用该规则。
- 云控页新增“自定义机型代码”输入卡片：可输入任意 5–6 位项目号，保存后写入 `cosa_spoofer/fake_prjname`（LSPosed 远程偏好同一文件）；也可直接点击“一键应用并重置云控（代码）”，使用当前输入框中的代码执行清空 `com.oplus.cosa` 数据并回写 `prop_and_oplus_feature_sp.xml`。预设卡片点击仍会同步输入框与已保存值。

### 0.4 构建与验证

- `:core:dtbo:test` + `:app:testDebugUnitTest` 共 42 项：39 通过、0 失败、3 跳过（`dtbo700.img` 旧版夹具当前不在工作区，`WorkspaceVersionTest` 中依赖它的 3 项按 `assumeTrue` 跳过）；c17 真实镜像的 144Hz、运行时 x24 关机阈值、第三方成品不重复注入 144Hz 均通过。
- 新增测试：`CacheManagerTest`（清理旧缓存且保留当前会话/用户文件）、`CloudCodeTest`（自定义代码校验/规范化）、`CloudResetTest`（缓存 XML 写入/替换/追加）、`ExportLocationTest`（文件名去路径、重名避让、位置标签）、`ShutdownPlanTest`（真实 c17 镜像关机阈值升降/边界/非目标条目逐字节不变）。
- `:app:lintDebug` 通过（0 error；仅保留既有 warning/hint）；`:app:assembleDebug`、`:app:assembleRelease` 均成功，release 已用工程既有签名配置签名。
- 本轮环境 `adb devices` 无连接设备，因此 SAF 文件夹选择器、缓存清理 UI、云控清数据写 XML 的**真机交互**未在设备上执行；对应纯 JVM 逻辑、APK 编译、资源/Manifest 与 Lint 已验证。（v0.3.0 已删除自定义云控代码功能；真机安装与界面验证见上节。）

## 1. 已实现并验证的部分

### 1.1 工程与工具链（实际使用）

| 项 | 实际配置 |
|---|---|
| 工程根 | `app/`（`settings.gradle.kts`、`build.gradle.kts`） |
| 模块 | `:core:dtbo`（纯 Kotlin JVM 库）、`:app`（Android + Compose + COUI） |
| Gradle | 9.6.1（`D:\DevTools\gradle-9.6.1`） |
| AGP | 9.3.1（内置 Kotlin，不再单独 apply `org.jetbrains.kotlin.android`） |
| Kotlin / Compose 编译器插件 | 2.4.10 |
| compileSdk / targetSdk / minSdk | **37.2**（AGP 9 的 `compileSdk { version = release(37) { minorApiLevel = 2 } }`）/ 36 / 26 |
| Android SDK | `D:\DevTools\android-sdk`，新增安装 `platforms;android-37.0`、`platforms;android-37.2`、`build-tools;37.0.0`（及 android-36） |
| UI 库 | **COUI 2.3.0**（Maven Central `io.github.suqi8.coui.kmp:coui-ui:2.3.0`、`coui-icons:2.3.0`、`coui-preference:2.3.0`），官方 COUI skill 已参考 |
| 液体玻璃导航栏 | **Kyant0/AndroidLiquidGlass**（Maven Central `io.github.kyant0:backdrop:2.0.2`、`io.github.kyant0:shapes:1.2.1`）；官方 catalog 的 `LiquidBottomTabs`/`LiquidBottomTab`/`DampedDragAnimation`/`DragGestureInspector`/`InteractiveHighlight` 已移植进 `app/src/main/kotlin/com/kyant/backdrop/catalog/`（Apache-2.0），仅将强调色接入 COUI 主题并修复选中状态同步 |
| 协程 | kotlinx-coroutines-android 1.10.2 |
| Xposed API | `io.github.libxposed:api:101.0.0`（compileOnly，运行时由 LSPosed 提供） |

构建命令（PowerShell）：

```powershell
$env:JAVA_HOME='D:\DevTools\jdk'; $env:ANDROID_HOME='D:\DevTools\android-sdk'
& 'D:\DevTools\gradle-9.6.1\gradle-9.6.1\bin\gradle.bat' -p 'D:\AAAiii\DTBO\app' :core:dtbo:test :app:assembleDebug --no-daemon
```

产物：`app/app/build/outputs/apk/debug/app-debug.apk`，已复制到 `dist/DTBOToolbox-0.1.0-debug.apk`。

### 1.1.1 外观重设计与 Liquid Glass 导航栏（已真机验证）

视觉方向：以 COUI 17 的“大标题 + 扁平无阴影圆角卡片 + 分组信息行”为骨架，加入深蓝青渐变 Hero 状态卡、指标瓷砖和可点选卡片；**移除全部自绘的黑色卡片阴影**（COUI `Card` 默认扁平样式），保留药丸标签/图标气泡作为层级提示。

- 顶栏改为 COUI `TopAppBar` 可折叠大标题（展开高度 128dp、34sp），每页独立标题，右侧圆形按钮：总览页刷新设备，其余页返回总览。
- 底部导航为**官方 Liquid Glass 组件完整移植**，非简化自绘：
  - `LiquidBottomTabs.kt`：双层玻璃胶囊（`drawBackdrop` + `vibrancy()` + `blur` + `lens` + `Highlight`）、折射的选中胶囊、指针跟随高光；从官方 `Kyant0/AndroidLiquidGlass` 仓库 `app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components` 拷贝；
  - `LiquidBottomTab.kt`、`utils/DampedDragAnimation.kt`、`utils/DragGestureInspector.kt`、`utils/InteractiveHighlight.kt` 一并移植；`utils/Coroutines.kt` 使用 `kotlinx.coroutines.android.awaitFrame` 作为 Android 实现；
  - 页面内容通过 `Modifier.layerBackdrop(backdrop)` 录制，玻璃栏折射真实滚动内容；
  - 适配修复：① 原 `remember(selectedTabIndex)` 在外部状态更新时会重置 `currentIndex`、吞掉 `drop(1)` 动画触发，导致胶囊与页面不同步；改为 `remember` 后点击/拖动/外部状态切换均一致；② 强调色由固定蓝色接入 COUI 主题色（青绿）；③ 每个 tab 使用独立的 `ScrollState`，切换页面从顶部开始。
- 真机实测（`realme RMX5010`，Android 17，root 可用）：
  - 点击“调校/云控/产物/总览”四个标签，页面内容与玻璃选中胶囊位置一致（先后验证 `tap-tuning`、`tap-cloud`、`tap-output`，以及冷启动后点击产物再拖回云控）；
  - 在选中的玻璃胶囊上横向滑动：`adb shell input swipe` 从产物胶囊（x≈1048）左拖至云控（x≈760），松手后页面切到“云控伪装”，选中胶囊落在云控；反向从总览拖到调校也成功；
  - 截图：`docs/screenshots/v5-tuning-glass-flat-cards.png`、`v5-output-glass-flat-cards.png`、`v5-cloud-after-drag.png`；旧版无数据整屏见 `v3-overview.png`、`v4-drag-settled.png`。
- 卡片：`FeatureCard`、`ActionTile`、`MetricCard`、`EmptyStateCard`、信息/条目/预设卡片全部去掉 `shadow = CardDefaults.shadow(...)`，不再有黑边阴影。

### 1.1.2 Download 直存与 AVB 重签修复（2026-12-23 晚，真机验证）

**导出直存手机 Download**

- 新增 `DownloadExporter.kt`，原版、修改版、本机备份统一走直存管线；UI 删除了 `CreateDocument` SAF 文件选择器，不再弹出系统保存面板。
- Android 10+ 通过 `MediaStore.Downloads` 写入公共下载目录：`RELATIVE_PATH=Download/`、MIME `application/octet-stream`、写入期间 `IS_PENDING=1`，完成后发布并**回读整文件校验 SHA-256**，失败会删除未完成条目。Android 8/9 使用公共 Downloads 直写并请求 `WRITE_EXTERNAL_STORAGE`（Manifest 限定 `maxSdkVersion=28`）；老系统分支未在真机跑过。
- 同名文件不覆盖：自动追加 ` (1)`、` (2)`…，界面与日志显示实际文件名、字节数与回读结果。
- RMX5010（Android 17，root）真机实测：
  - 原版导出为 `/storage/emulated/0/Download/dtbo_original_9162096d.img`，25,165,824 字节，SHA-256 `9162096d9489324261627a8954f4457e3734003d982890fcec977c0b391c7353`，与活动分区 `/dev/block/by-name/dtbo_a` 实时哈希一致；
  - 同名再次导出得到 `dtbo_original_9162096d (1).img`，未覆盖原文件；
  - 调校页仅把温控偏移调到 +10 °C 生成 21 项预览改动（未刷入），导出修改版得到 `dtbo_mod_03005e4c.img`，25,165,824 字节，SHA-256 `03005e4ce81faa7763a153ded7441667b5993ea637fc805d3c35cb3e325d2ba4`。
  - 验证产生的文件已从 Download/MediaStore 删除，App 重启回未载入预览的干净状态；测试前后 `/dev/block/by-name/dtbo_a` 哈希未变，**没有执行任何分区写入**。

**AVB 重签严格按工作区脚本实现**

- 唯一签名实现 `AvbSigner.kt` 以 `references/dtbo_flash.sh`（v1.2.0）`menu_option_5` 为准：应用私有目录还原脚本的 `bin/` 布局（`bin/avbtool/avbtool` + 自带运行时库、`bin/testkey_rsa4096.pem`、`bin/openssl`），通过 root 设置与脚本一致的 `PATH`、`LD_LIBRARY_PATH`（指向 `bin/avbtool`）和 `TMPDIR`，直接调用脚本随附的 avbtool。没有另写 AVB 生成器，也没有换用其它签名工具。
- `AvbSigner.parseInfo` 按脚本的字段提取规则解析 `avbtool info_image`；`AvbSigner.addHashFooterArgs` 固定生成与脚本 `add_hash_footer` 相同的参数序列：`--image --partition_size --salt --partition_name --hash_algorithm --algorithm --rollback_index --key --prop --internal_release_string`。`app/src/test/.../AvbSignerTest.kt` 用真机抓取的 info 输出断言字段与完整参数序列。
- 本次实际修掉的三个重签问题：
  1. 旧 APK 构建早于 `avb/bin/openssl` 加入资源，设备上没有可供 avbtool 调用的 `openssl`；重新打包并校验 APK 内确实包含 `assets/avb/bin/openssl`（1,111,056 字节）。
  2. 上一版 PATH 修复的 Kotlin 字符串模板转义错误导致 `:app:compileDebugKotlin` 失败；改为先计算路径再拼接命令，构建与运行均通过。
  3. 旧解析只取了 `Prop:` 箭头右侧的值，传给 `--prop` 时丢掉属性键；签名输出的 footer 变成 `qti/sun/sun -> '15/...'`，与原版不符。现与脚本 sed 一样保留 `键:值`，修复后签名 footer 的 `Prop: com.android.build.dtbo.fingerprint -> 'qti/sun/sun:15/AP3A.240617.008/1796654480915:user/release-keys'` 与原版逐字段一致。
- 最终 APK 真机重签结果（仍使用工作区脚本的 AOSP testkey，非 OEM 私钥）：修改版导出文件用随包 avbtool 检查，`Image size=25165824`、`Original image size=7368704`、`Algorithm=SHA256_RSA4096`、`Rollback Index=0`、`Release String='avbtool 1.3.0'`、`Partition Name=dtbo`、`Hash Algorithm=sha256`、`Salt=4e9944b16d6970c8ef00ef8d40487f64` 均与原 AVB 配置一致；`avbtool verify_image` 返回 0，输出 `Successfully verified footer and SHA256_RSA4096 vbmeta struct` 与 `Successfully verified sha256 hash of ... for image of 7368704 bytes`（验证时仅在 `/data/local/tmp` 临时按分区名 `dtbo.img` 放置副本，用后已删除）。
- 边界未变：结构合法 + testkey 嵌入验签成功不等于锁定/强制 OEM 公钥的 bootloader 会接受；本次仅验证导出产物，不构成刷入/开机验证。`SHA256_RSA4096` 以外算法会被明确拒绝（不自动套用脚本里针对 RSA2048 的改写重试）。

### 1.1.3 同任务会话、bootconfig 真实解锁门禁、动态刷入按钮与自动备份（最终构建）

**会话只跟当前任务走**

- 已移除旧版跨进程磁盘恢复：不再写 `files/session/current.img`，不再用 `dtbo_session` SharedPreferences 保存调校值；新版本启动时主动删除旧版 `files/session` 与 `dtbo_session`，不会恢复上次被删后台时的会话。
- 当前会话保存在 Activity 内存 `AppState`；仅在读图/导入时把原始镜像缓存到 `cache/session/<uuid>.img`。`MainActivity` 只在 Android 以 savedInstanceState 重建同一任务时附带很小的会话令牌/调校设置，fresh launch（`savedInstanceState==null`，包括从最近任务删掉后再开）直接清空会话缓存并显示“未载入”。`onDestroy` 且 `isFinishing` 也会清理缓存。
- 真机验证：读取当前槽并调温控 `+10 °C`（21 项）后按 Home 再返回，同进程 PID 不变、镜像/条目 #2/`+10 °C`/21 项均保留；结束进程后重新启动为“未载入”，不恢复旧会话。交付前最终安装会重启到干净状态。

**调校页移除概览**

- 删除“概览”分组和三张指标卡（可调温控/屏幕刷新率/待写入）；自动识别目标卡之后直接是风驰与温控/电池设置。改动总数仍保留在页面副标题与“改动预览”中，不丢失信息。

**刷入 DTBO：动态主按钮 + 始终可见的选择按钮 + 自动备份**

- 产物页“刷入 DTBO”卡片改为单一动态主按钮，按当前真实状态显示：“处理中…” / “当前设备不可刷入” / “刷入所选镜像” / “确认写入 A 或 B 槽” / “暂无调校改动” / “生成重签镜像”；外部来源与当前调校结果分别有独立确认态，选中外部镜像时只显示镜像信息与刷入按钮，“改用当前调校结果”按钮及 `clearExternalFlash()` 已删除；需要更换来源时可直接重新点“选择 dtbo.img”。选中成功后界面只保留来源块的“已选签名镜像 · 校验通过”一处校验通过提示，`pickFlashUri` 不再额外写入重复的 `flashMessage`（详情仅写日志与状态）。
- `选择 dtbo.img` 始终显示且可点（仅 busy 时禁用），位于“刷入来源”下方；选中的外部镜像仍走完整校验：DTBO 解析、AVB footer/vbmeta 非空、`Partition Name=dtbo`、镜像大小等于 AVB `partitionSize`、随包 avbtool `verify_image` 内嵌验签，失败清空。
- 已删除“仅备份当前槽镜像到 Download”按钮与 `AppState.backupTarget()`，也删除产物页顶部“直接写入手机 Download…”说明，以及刷入卡片中“可选任意已签名…”/“重新选择会替换…”/“刷入前自动备份…”三处注释文字；导出成功/失败、校验/门禁/备份结果和错误日志等状态反馈仍保留在 `flashMessage`/`exportMessage`/日志中。
- 刷入前默认备份保留在 `flashSignedToPartition` 内：最终形态只写公共 `Download/` 并校验回读哈希，失败即中止（详见 1.1.5，内部备份与“本机备份”历史列表已按后续要求删除）。

**刷入被误拦原因与修复（green / locked 是属性伪装）**

- 真机检查发现标准属性被伪装：`getprop ro.boot.verifiedbootstate=green`、`ro.boot.vbmeta.device_state=locked`、`ro.boot.flash.locked=1`，但 `/proc/bootconfig` 的启动真实值为 `androidboot.verifiedbootstate = "orange"`、`androidboot.vbmeta.device_state = "unlocked"`（同时 `androidboot.dtbo_idx="2"`、`androidboot.prjname="24600"`、`slot_suffix="_a"`）。设备存在 `playintegrityfix`/`tricky_store` 等 root 模块，旧版门禁读可被伪造的 getprop，因此误报 green 并拦截。
- 新增 `BootState.kt`：优先解析 `/proc/bootconfig` 的 `androidboot.*`，仅在 bootconfig 缺失时回退 getprop；`Engine.probe` 的 boot state、dtbo_idx、prjname、slot 与写入前 `Engine.readBootState()` 都走该来源。`flashGateError` 与 `flashSignedToPartition` 均要求 root + `verifiedbootstate=orange` + `vbmeta.device_state=unlocked`。新增 `BootStateTest` 4 项覆盖“伪装属性 vs 真实 bootconfig”“锁定拒绝”“缺失回退”“flash.locked 回退”，全部通过（app 测试共 7 项，core 10 项）。
- RMX5010 更新后概览显示“验证 orange”，产物页显示“可刷入 · verifiedbootstate=orange · vbmeta.device_state=unlocked（bootconfig）”。助手只验证到按钮/门禁层，**未执行实际写入或重启**；AOSP testkey 是否被该 bootloader 接受仍需用户自行刷入验证，若校验失败可能无法开机，应保留备份与恢复通道。

**自动目标识别与不同 DTBO 布局**

- 自动目标仍以 bootloader 运行时 `ro.boot.dtbo_idx` 为主；本机 `ro.boot.dtbo_idx=2` 定位条目 #2。新增第二重校验：解析该条目根节点 `oplus,project-id=0x6018`（十进制 24600），与 `ro.boot.prjname=24600` 相等，调校页显示“ro.boot.dtbo_idx=2 · 与 ro.boot.prjname 匹配 → 条目 #2”。
- 若 `dtbo_idx` 无效：先按 `ro.boot.prjname` 匹配各条目 `oplus,project-id`，唯一命中才选用；否则回退条目 #0 并明确标注“请核对”。目前只做 project-id 交叉校验，尚未加入 hw-id/msm-id/board-id 的完整运行时匹配，因此不能宣称对所有多硬件变体镜像都能自动判对。
- 改文件不依赖固定数据位置：解析器按 DTBO 表项读取每个 entry 的 FDT blob，按节点/属性语义（`__fixups__` 的 soc 目标与 PMIC 角色锚点、`trips/temperature`、充电字段、白名单面板 timing 等）定位并改写；仅被选条目重新序列化，其余条目原字节保留，DTBO 表偏移/页对齐按原规则重建。因此同一固件内数据偏移不同、条目顺序不同通常可处理；若另一个固件的节点名/属性名/类型/锚点不同或缺失，不会按固定偏移乱改，而是显示未适配、零改动或计划错误。144Hz 仍仅限已识别白名单面板实验档，不是所有 DTBO 通用。

### 1.1.4 原创应用图标

- 设计主题“叠层芯片 / 自定义 D 徽标”：两颗半透明六边形叠在亮青绿色主六边形后，代表多个 DTBO overlay 条目；主芯片内为深海军蓝自定义几何 `D` 字母，右侧青绿色渐变保留工具箱的 BrandTeal 家族色，字母内一枚暖琥珀色圆点代表可调项/状态指示；背景为深汽油蓝径向渐变，小尺寸下保持清晰。
- 资源实现为 Android 8+ 自适应图标：`AndroidManifest.xml` 设置 `android:icon="@mipmap/ic_launcher"` 与 `android:roundIcon="@mipmap/ic_launcher_round"`；`mipmap-anydpi-v26` 提供 background+foreground，`mipmap-anydpi-v33` 额外提供单色 `monochrome` 供 Android 13+ 主题图标着色；`mipmap-mdpi` 到 `mipmap-xxxhdpi` 生成 108dp 画布的 `ic_launcher_bg/fg/mono.png` 位图图层。旧系统默认的 Android 机器人占位图标已被替换。
- 图标生成脚本 `tools/generate_app_icon.py`（Pillow 全程序绘制，无第三方美术或图标字体）：可复现生成所有密度图层、方/圆遮罩与不同尺寸预览 `docs/icon/icon_preview_sheet.png`、1024px 母版 `docs/icon/ic_launcher_master_1024.png`。真机桌面截图 `docs/icon/launcher_on_device.png` 确认新图标已由 ColorOS 启动器按自适应形状裁切显示。
- 本轮构建/单测通过后已安装与该 APK 哈希一致的包到 RMX5010；桌面截图仅用于验证图标显示，未改动任何刷入相关行为。

### 1.1.5 后台返回保持原画面、仅 Download 备份与文案清理

**后台返回不重载**

- 新增 `ToolboxApplication`（进程级宿主）：`MainActivity` 通过 `obtainState()` 复用同一个 `AppState`；`AppState.initialize()` 加 `initialized` 幂等门，Activity 被 ColorOS 在后台重建时不再重新 `probe/probe`、重读镜像或重建计划。只有任务真正结束（`onDestroy && isFinishing`）时 `discardState()` 取消域并清理缓存，进程被杀后重开或从最近任务删除后重开均为“未载入”。
- 把当前页 `selectedTab`、每页 `ScrollState` 与滚动值存入 `AppState`：`scrollStateFor(tab)` 复用同一个 `ScrollState`，`snapshotFlow` 持续记录值，saved-instance bundle 也保存 tab/滚动。真机实测：读当前槽 → 调校调 `+10 °C`（21 项）→ 上滑 → 按 Home 6 秒再返回，PID `7654→7654`，前后 dump 的 `风驰 HMBird` 均为 `[252,418][551,488]`，两处 `+10 °C` 均为 `[1015,701][1138,758]` / `[1019,824][1166,895]`，页面、数值和滚动位置完全一致，没有重载。随后 `am force-stop` 冷启动为“未载入”，`cache/session` 不存在，测试会话已清空。
- 说明：任务内后台返回/同进程 Activity 重建保持画面；若系统在后台彻底杀进程且任务记录保留，仍保留 saved-instance token 恢复路径；若用户主动移除任务则一定 fresh。

**刷入前备份只写 Download**

- 重写 `Engine.saveTargetBackup`：不再在 `files/backups` 写内部备份；直接把当前目标槽原始分区以 `dtbo_<slot>_original_<stamp>.img` 经 `DownloadExporter.save` 写入公共 Download，并将返回 SHA-256 与读取分区哈希核对，不符即抛错，`flashSignedToPartition` 随之中止 `dd`。
- 删除 `AppState` 的 `exportBackup/backups` 与产物页“本机备份”历史列表；每次 `initialize` 清理旧版遗留的 `files/backups` 目录。`FlashResult` 与失败提示只引用 Download 文件名（如“备份：Download/…”）。
- 本轮没有实际执行写入，因此真实写入前的 Download-only 备份路径仅通过编译与既有 DownloadExporter 验证记录覆盖。

**总览文案**

- 总览页“导入镜像”卡片副标题由 `离线 dtbo.img` 改为 `dtbo.img`，不显示“离线”；保留主文案“导入镜像”和其余状态日志。
- 最终构建 `:core:dtbo:test`（10）与 `:app:testDebugUnitTest`（AvbSigner 3 + BootState 4）全部通过，共 17 项；新 APK 已安装并在真机确认总览副标题与后台返回一致。

### 1.1.6 工作区两代 DTBO 适配与调整页自动识别增强

- **先核对身份，不能把两包当作同一固件**：`analysis/device/real-dtbo-a.img`（与 `references/c17-300版本/dts` 同代，SHA-256 `9162096d…7353`）是 6 条目 Sun/RMX5010，项目 `0x605f / 0x605e / 0x6018`，当前手机 `prjname=24600=0x6018`、`dtbo_idx=2`，命中 #2/#4，取 #2。`dtbo700.img`（与 `references/out/dts` 同代，SHA-256 `fc9e63ce…3647`）是 10 条目 volcano/Prado，项目 `0x6507 / 0x6505,0x6506 / 0x64d3`，面板为 AA613，不是当前 RMX5010 的 AB849；镜像内没有 `0x6018`。因此旧包可做离线字段编辑/导出，但不是本机可直接启动的兼容固件，不能把它当成同机型升级包刷入。
- **数据驱动选条目**：新增核心 `DtboCompatibility`，逐条目读取自己的 `oplus,project-id`（支持单 cell 与多 cell 列表）、`oplus,hw-id`、`qcom,msm-id`、`qcom,board-id`、`model`、显示面板与已验证 profile。运行中分区直接采用 bootloader 的 `dtbo_idx`；外部镜像先按本机项目匹配，多个候选用 `dtbo_idx` 消歧；项目不匹配时，仅在该外部镜像内按“本机面板同名 → 已验证面板 profile”寻找可调条目，并明确标成“离线镜像…仅修改该文件”。`dtbo700.img` 导入后不再显示笼统的 project-id 不一致，而是自动定位 #2 并标出 `AA613 P3 A0034/AA613 P7 A0034 · 本机项目 0x6018 不在此镜像`。
- **两代显示字段适配**：`DisplayEditor` 白名单扩为 `AB849 P1 A0022`（c17）和 `AA613 P3 A0034`、`AA613 P7 A0034`（旧版）。运行时面板只在所选条目确实存在同名节点时采用；外部旧镜像没有 AB849 时，自动采用该条目中实际存在的 AA613 已验证节点，不把手机面板名硬套到别的文件。只改原生 120Hz timing 子节点的 `qcom,mdss-dsi-panel-framerate`（120→144）、`qcom,mdss-dsi-panel-clockrate`（×1.2）及存在的 `oplus,adfr-min-fps-mapping-table` 首项；60/90/144 原档、其它面板、PHY/命令表不改。
- **实测字段**：真机读取 c17 后，调校页显示 `AB849 P1 A0022 · 已识别 120Hz`，点“超频 144Hz”生成 6 项改动：`timing@sa_fhd_120` 与 `timing@oa_fhd_120` 的帧率各改为 144，时钟各 `0x42603000→0x4fa6a000`，两处 ADFR 最高帧率同步。导入 `dtbo700.img` 后显示 `AA613 P3 A0034 / AA613 P7 A0034 · 已识别 120Hz · 自动匹配镜像`，点“超频 144Hz”生成 4 项：P3/P7 的 `timing@0` 帧率各改为 144；P3 `0x5192d000→0x61e36000`，P7 `0x51ee5d80→0x62513d00`（旧版无 ADFR 表，不伪造该项）。以上是静态补丁计划/回读验证，未执行真实刷写；144Hz 是否被面板/DDIC 实际接受仍须对应硬件验证，旧包更不能作为当前手机兼容固件。
- **通用调校模块同样在两代真实二进制上回归**：在真实 #2 条目上，热区枚举 c17 97 个 / 旧版 26 个；+10°C 偏移分别改 21 / 2 个非保护 trip；关机阈值 2600mV 分别下调 6 / 3 项；充电表识别 16 / 8 组，限流 3000mA 分别改 2 / 4 项，限压分别改 8 / 2 项；风驰在两代都能定位 `&soc` PMIC/重启锚点（旧版可插入，c17 真机条目已含或无需重复）。输出重建后非目标条目逐字节一致。
- **测试**：新增 `WorkspaceVersionTest` 4 项，直接读取两份真实镜像验证选条目、AB849 字段、AA613 P3/P7 字段、非目标面板/条目不变以及通用模块覆盖；核心库 14 项 + App 7 项共 21 项全部通过。最终 APK 已安装，真机两代 UI 流程均验证，测试导入文件与会话缓存已清理，App 留在干净的“未载入”状态。详见 `docs/dtbo-version-adaptation.md`。

### 1.1.7 基于第三方成品分析优化现有调优实现（2026-12-24，仅优化不加新功能）

- **屏幕 144Hz 实验改为成品同款“新增独立档位”**：`DisplayEditor` 对 AB849 P1 A0022 不再原地改写 `sa_fhd_120` / `oa_fhd_120`，而是深拷贝原生 `timing@sa_fhd_120` 为 `timing@sa_fhd_144`（属性顺序、DSI 命令/状态表、PHY、porch 等逐字节保留），只改帧率 144、时钟按成品实测比例 ×1.212（原 1,113,600,000 → 1,349,683,200 Hz）、ADFR 首项 144、分配下一个未占用 `cell-index`。原生 60/120/OA 档保持原值作回退；已有任意 144Hz timing 时幂等返回不叠加（成品条目 #2 已验证无改动、不重复）。旧版 AA613 保持原原地 ×1.2 逻辑。改动预览新增“档位索引”中文标签，UI 说明同步。
- **关机阈值作用域按成品收紧**：`PowerEditor.setShutdownVoltage` 新增可选 `batteryType`，`Engine.buildPlan` 传入运行时电池类型。系统三项阈值只写默认充电节点与运行时 profile（不再改未使用的 `silicon_p_x23` 等兄弟）；`deep_spec,uv_thr` 只写运行时 `silicon_p_x24` 子节点，gauge 默认值与 x23 保持原厂（与成品静态 diff 一致）。不传 `batteryType` 的旧调用保留全树回退行为。
- **关机阈值允许范围收紧为 2800–3060 mV**：`PowerEditor.SHUTDOWN_MIN_MV/MAX_MV` 为唯一来源，核心 `require`、AppState 基线/恢复/更新 clamp、UI 滑杆范围与副标题统一引用；滑杆 25 个中间刻度（10mV 步进），UI 范围外值在核心层同样被拒。
- **充电电流表布局守卫**：新增 `PowerEditor.invalidChargeTables`，对 `fccmax-ma-lv/hv`、`led_on-fccmax-ma` 校验 9-cell 整行结构（两代真实原厂均 63/63/9 cells）。成品 `fccmax-ma-hv` 仅 62 cells 的缺陷表在 `capChargeCurrent` 中被跳过并保持逐字节原样，其余合法表继续限流；计划备注会列出被跳过的异常表。未新增充电增强等功能。
- **测试**：`CoreTest` 18、`DeviceDumpTest` 1、`WorkspaceVersionTest` 6（含真实成品条目 #2 回归：识别畸形表、限流不改它、重复请求 144 不叠加），App 侧 `AvbSignerTest` 4、`BootStateTest` 4、`ChargeBaselineTest` 4、`SignedImageNamingTest` 2，共 39 项全部通过。`assembleRelease` 成功，正式包已更新到 `dist/DTBOToolbox-0.1.0-release.apk`。本机未执行刷入或重启验证。

### 1.2 `:core:dtbo` 核心库

- `Fdt.kt`：FDT v17 二进制解析/编辑/序列化；保留 memory reservation、所有节点属性与 `__fixups__`/`__symbols__` 等原始字节；不依赖 dtc。
- `Dtbo.kt`：Android DTBO 表解析/重建（header、entry、id/rev/custom、page 对齐）、AVB footer 识别（`AVBf`）、SHA-256。
- `Patches.kt`：
  - **风驰** `HmbirdPatcher`：解析 `__fixups__` 的 `soc` 目标，按角色锚点（`reboot_reason`/`pmic-pon-log`/`regulator-ocp-notifier` 或新版 `oplus-pmic-monitor-log`/`oplus-ocp-state-log`）定位；已存在则跳过；插入 `oplus,hmbird/version_type/type = "HMBIRD_OGKI"`。
  - **温控** `ThermalEditor`：枚举 `trips`；仅调整 `passive`/`active` 的 `temperature`，`hot`/`critical` 锁定；保持 `hysteresis` 等其它属性不变。
  - **电池/充电** `PowerEditor`：下调 `oplus_spec,vbat_uv_thr_mv`、`oplus_spec,vbat_charging_uv_thr_mv`、`oplus,chg_shutdown_max_mv`（只降不升，充电欠压 = 目标−100 mV）；对 `oplus,ufcs_strategy_high_current` 数组逐项封顶，不改变长度。
  - **显示** `DisplayInspector`：识别带 `qcom,mdss-dsi-display-timings` 的面板节点、各 timing 的 framerate/clockrate/cell-index，只读。

单元测试（核心库 10 项全部通过：CoreTest 9 + DeviceDumpTest 1；另有 App 侧 AvbSignerTest 3 项全部通过，合计 13 项，JUnit4）：

| 测试 | 结果 |
|---|---|
| FDT parse→serialize 字节稳定 | PASSED |
| DTBO 表往返、page 对齐、条目/自定义字段保持 | PASSED |
| 风驰仅插入 soc fixup 且带锚点的 fragment，不误改 fragment@42；重复调用幂等 | PASSED |
| 温控偏移只动 passive/active，critical 不动 | PASSED |
| 关机阈值/UFCS 电流只降不升、数组长度保持 | PASSED |
| 显示面板只读解析 | PASSED |

> 夹具基于自建合成 FDT；`demo-fixture.img` 用于手工 UI 测试，不是真实固件。

### 1.3 Android 应用

- Compose + **COUI 2.3.0** 的 `COUITheme`/`ThemeController`、`Scaffold`、`SmallTopAppBar`、`Card`、`Button`、`Switch`、`Slider`、`Text` 等真实组件，不是自绘仿制。界面截图见 `docs/screenshots/`。
- 四个底部页：总览 / 调校 / 云控 / 产物。
- 设备探测：品牌/型号/Android/平台/槽位/prjname/verifiedbootstate/root/dtbo 分区路径；无 root 时降级为离线导入/导出提示。
- root 读取当前槽 `/dev/block/by-name/dtbo<slot>`，并解析条目；或通过 SAF 文件选择器离线导入 `.img`；也支持文件管理器以 VIEW intent 打开 `application/octet-stream` 镜像。
- 调校：选择条目；风驰开关；温控偏移滑杆（−10…+10 °C）；关机阈值目标滑杆（2600…3400 mV，只降）；UFCS 限流滑杆（1000…8000 mA）；改动预览（模块、路径、属性、原值→新值）；修改版镜像大小与 SHA-256。
- 云控：预设项目号 24831/24821/24851/24875，保存 `cosa_spoofer/fake_prjname`；root 清云控数据（不自动重启）。
- 产物：原版/修改版/备份全部直存手机公共 `Download/`（MediaStore，无 SAF 弹窗，回读哈希并自动避让重名）；日志；刷入入口（仅 `verifiedbootstate=orange` + root + 自机分区读取 + 有改动 + 二次确认才可用）。
- `CloudControlModule`：基于 libxposed API 101 的模块入口，静态作用域 `com.oplus.cosa`；hook `android.os.SystemProperties` 返回 String 的 `get`/`native_get`/`native_get_with_shared_memory_device`，只替换 `ro.boot.prjname`；远程偏好 `cosa_spoofer/fake_prjname` 变更监听；其余 `proceed()`。

## 2. 真机验证记录（read-mostly）

测试设备：`realme RMX5010`（`adb serial 325aaed8`），Android 17，`ro.board.platform=sun`，`slot_suffix=_a`，`ro.boot.prjname=24600`，`verifiedbootstate=green`；root 检测为 `su uid=0`（授权状态由设备 root 管理器决定）。

实际结果：

1. debug APK 安装、启动成功；首屏为 COUI 风格，见 `docs/screenshots/01-overview.png`。
2. 应用内点击“读取本机 dtbo”：成功读到 `/dev/block/by-name/dtbo_a`，**25,165,824 字节**，**6 个 DTBO 条目**，page=4096，header v0；镜像 SHA-256 前缀 `9162096d94893242…`；检测到 **AVB footer（原始镜像大小 7,354,734，vbmeta 2,240 字节）**。说明 DTBO 表解析/校验在真实分区镜像上可用。
3. 真机调校页解析真实条目：`project-id` 识别到 `0x605f`、`0x605e`、`0x6018`，`hw-id` 识别到 `0x8 0x9 0xa` 与 `0x28 0x18 0x21 0x10 0x19 0x20` 两组，共 6 个条目；选中条目 #0 已存在 `oplus,hmbird` 节点（应用显示“已存在，无需重复插入”，开关禁用）。温控识别 97 个 trips，其中 62 个为可编辑的 passive/active（其余 hot/critical 锁定）。见 `docs/screenshots/04-real-device-tuning.png`。
4. 离线合成夹具导入验证：`demo-fixture.img`（12,288 字节，2 条目）成功显示；调校页识别 `fragment@15` 及 `reboot_reason/pmic-pon-log/regulator-ocp-notifier` 锚点、3 个 trips；打开风驰开关后生成 1 项改动：`/fragment@15/__overlay__/oplus,hmbird` `version_type/type` `(无) → HMBIRD_OGKI`。见 `docs/screenshots/02-tuning.png`、`03-hmbird-change.png`。
5. LSPosed 在本机处于运行状态；安装后系统通知栏出现“Xposed 模块尚未激活：dev.dtbo.toolbox 已安装，但尚未激活”，说明模块元数据（java_init.list / scope.list / module.prop）被框架识别。尚未在 LSPosed 中启用，也没有验证目标进程内 hook 生效。

**未执行**：未向真机 dtbo 分区写入任何字节；未刷入修改镜像；未重启验证任何补丁；未验证 LSPosed 激活后 `com.oplus.cosa` 实际读到假 prjname。2026-12-23 晚已真机验证导出落盘与重签产物（见 §1.1.2），全过程保持只读/仅导出。

## 3. 功能进度对照原目标

| 原目标 | 状态 | 说明 |
|---|---|---|
| Android 应用、现代 COUI 风格 | ✅ 已编译并在真机运行 | COUI 2.3.0 真实组件；四页界面 |
| 读取本机 DTBO DTB/DTS 配置 | ✅ 读取+二进制解析 | 真机读取 25MB/6 条目；解析二进制 FDT 而非文本 DTS |
| 修改温控 | ✅ 已实现（未上机刷入） | passive/active trip 偏移 ±10°C；热保护锁定 |
| 修改充电 | ⚠️ 部分实现 | 仅 UFCS 高电流数组封顶；其它 fcc/fv/功率表识别但未开放编辑；未上机验证 |
| 修改关机电压 | ✅ 已实现（未上机刷入） | 只降不升，同步三类阈值与所有 profile；deep_spec 深度放电仅识别未联动 |
| 增加风驰 | ✅ 已实现（合成夹具+真机只读识别；未刷入） | 动态按 `__fixups__` + 角色锚点；真机现有 dtbo 已含该节点 |
| 超频刷新率 | ❌ 只读展示 | 识别活动面板候选与 timing；写入与 144Hz 实验 profile 未开放（高风险、需固件白名单与实机验证） |
| 导出原版/修改版 DTBO | ✅ 真机验证（2026-12-23 晚） | 原版/修改版均直存手机 Download；原版哈希等于活动分区；修改版由工作区脚本 avbtool 重签，avbtool verify_image 通过；详见 §1.1.2 |
| AVB 重签（导出链路） | ✅ 结构/内嵌签名已验证；未实机刷入 | 按 dtbo_flash.sh 的 PATH/LD_LIBRARY_PATH 与 add_hash_footer 参数调用随包 avbtool + AOSP testkey；保留原 salt/分区名/算法/rollback/release/prop；不等于 OEM 信任链验签通过 |
| 一键刷入 | ⚠️ 代码已实现，未执行 | UI 仅在 orange + root + 分区来源可用；写前备份校验、dd、整分区回读 SHA-256；当前测试机为 green，按钮禁用。**不含 AVB 重签**，锁机强校验可能无法启动 |
| 整合云控修改功能 | ⚠️ 部分实现 | 已复刻 `ro.boot.prjname` hook 的 libxposed 模块与远程偏好、root 清数据流程；未激活验证；不是云控策略编辑器 |
| 方案/实现文档 | ✅ | `docs/dtbo-toolbox-plan.md`、本文件 |

## 4. 下一步优先级

1. 在已解锁/可恢复的真机上先验证只读→导出→原版恢复闭环，再测试单个风驰或温控补丁；不要在 `verifiedbootstate=green` 的日常机盲刷。
2. AVB 重签已按工作区脚本接入并完成导出侧真机验证（§1.1.2）；下一步只能在可恢复的解锁/橙状态设备上验证整链备份→写入→回读→重启，不在锁定/green 日常机上盲刷。
3. 刷新率实验 profile：先实现按面板/固件指纹的只读基线 diff，再考虑白名单写入；不得直接把教程 144Hz 数值套到当前设备。
4. 充电模块扩展：将充电表按语义完整建模（fcc/fv/输入功率/温度阶梯），提供完整表校验后再开放更多旋钮。
5. LSPosed：在管理器中启用模块并勾选 `com.oplus.cosa`，验证 `cmd`/日志中 `fake_prjname` 是否生效，以及应用内保存的偏好是否被 `getRemotePreferences` 正确读取；若框架的远程偏好不与应用本地 SharedPreferences 共享，需要改用 libxposed service 通道写入。
