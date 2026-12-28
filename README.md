<p align="center">
  <img src="assets/ic_launcher_master_1024.png" width="104" alt="DTBO 工具箱图标" />
</p>

<h1 align="center">DTBO 工具箱</h1>

<p align="center">
  面向真我 GT7 Pro 的 DTBO 二进制解析、修改、AVB 重签与刷写工具
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(minSdk%2026)-3ddc84?style=flat-square" alt="Android" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?style=flat-square" alt="Kotlin Compose" />
  <img src="https://img.shields.io/badge/UI-COUI-0e9f8a?style=flat-square" alt="COUI" />
  <img src="https://img.shields.io/badge/Nav-Liquid%20Glass-38bdf8?style=flat-square" alt="Liquid Glass" />
  <img src="https://img.shields.io/badge/Version-0.5.3-10b981?style=flat-square" alt="Version 0.5.3" />
  <img src="https://img.shields.io/badge/License-Apache%202.0-blue?style=flat-square" alt="License Apache 2.0" />
</p>

<p align="center">
  <a href="https://github.com/qvq9999/dtbo-toolbox">GitHub 仓库</a>
  ·
  <a href="https://github.com/qvq9999/dtbo-toolbox/releases">Releases 下载</a>
</p>

---

## 项目预览卡片

![DTBO 工具箱预览卡片](assets/preview-card.png)

<table>
  <tr>
    <td width="25%" align="center" valign="top">
      <strong>修改</strong><br />
      <sub>风驰 HMBird 节点<br />关机阈值 / 快充自定义<br />120 官方默认 / 144·165·175 扩展</sub>
    </td>
    <td width="25%" align="center" valign="top">
      <strong>云控</strong><br />
      <sub>项目号预设伪装<br />LSPosed 属性 Hook<br />一键重置云控</sub>
    </td>
    <td width="25%" align="center" valign="top">
      <strong>刷写</strong><br />
      <sub>仅刷当前活动槽<br />AVB testkey 重签<br />原版备份可选</sub>
    </td>
    <td width="25%" align="center" valign="top">
      <strong>设置</strong><br />
      <sub>自定义保存目录<br />解包/打包缓存清理<br />GitHub 项目信息</sub>
    </td>
  </tr>
</table>

### 实机界面预览

<p align="center"><sub>以下为真我 GT7 Pro（RMX5010）实机截图，版本 0.1.0 起</sub></p>

<table>
  <tr>
    <td width="50%" align="center" valign="top">
      <img src="assets/screenshots/overview.webp" width="320" alt="总览页" /><br />
      <sub>总览 · 设备状态与镜像信息</sub>
    </td>
    <td width="50%" align="center" valign="top">
      <img src="assets/screenshots/modify.webp" width="320" alt="修改页" /><br />
      <sub>修改 · HMBird、关机/快充与成品屏幕档位</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center" valign="top">
      <img src="assets/screenshots/cloud.webp" width="320" alt="云控页" /><br />
      <sub>云控 · 项目号预设与一键重置</sub>
    </td>
    <td width="50%" align="center" valign="top">
      <img src="assets/screenshots/flash.webp" width="320" alt="刷写页" /><br />
      <sub>刷写 · 当前槽目标与备份策略</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center" valign="top">
      <img src="assets/screenshots/settings.webp" width="320" alt="设置页" /><br />
      <sub>设置 · 保存位置、备份与缓存</sub>
    </td>
    <td width="50%" align="center" valign="top">
      <img src="assets/screenshots/about.webp" width="320" alt="关于卡片" /><br />
      <sub>关于 · GitHub 地址与适配机型</sub>
    </td>
  </tr>
</table>

## 项目介绍

DTBO 工具箱是一款面向 **真我 GT7 Pro（RMX5010）** 的 Android 设备树 overlay 工具。它直接解析 DTBO 表与二进制 FDT 树，按节点和属性的语义定位目标，修改后重建目标 overlay 并保留其它条目的原始字节。带 AVB 尾部的镜像在修改后使用随应用打包的 `avbtool` 和 AOSP RSA4096 testkey 重签并验签。无 AVB 尾部的镜像在修改后保持无签名。

项目把“DTBO 修改、云控机型伪装、当前槽刷写、导出与缓存管理”整合到同一个 COUI 风格界面中，并使用 Liquid Glass 底部导航栏。应用内置纯 Kotlin FDT/DTBO 解析器、AVB 校验/重签工具链和最小作用域的 LSPosed 模块。

> [!WARNING]
> **修改功能针对真我 GT7 Pro（RMX5010）适配。刷写页仅检查镜像结构和容量，请自行确认机型与固件兼容性。**
>
> 关机阈值与电池 profile（如 `silicon_p_x24`）、屏幕面板时序（如 `AB849 P1 A0022`）、项目号、`dtbo` 分区大小与 AVB 参数均与机型/固件相关。请勿把本项目的修改结果直接用于其它型号或未核对的固件版本。

## 核心功能

### 总览页

- 重新读取本机、导入文件、从文件管理器打开镜像时，有未保存的编辑或刷新率草稿会先提示确认。取消或新镜像解析失败时保留原有编辑。
- 「显示模式」按分辨率分组。首次切换前保存显示偏好和刷新率设置。先尝试系统设置，真我等机型未生效时再尝试 OPlus 设置。应用会多次回读刷新率上下限并确认屏幕实际档位。若同分辨率下刷新率已切换，但系统仍未保存显示偏好，界面会单独提示。
- 切换失败时会显示失败的设置项或实际档位，并尝试恢复本次切换前的设置。可以点「恢复首次切换前的设置」手动恢复。旧版已经改写的设置没有历史快照。
- 「刷新率测试」分别显示应用实测 FPS 和系统当前模式 Hz。修改页的屏幕预选值来自镜像，未调整该项时保留各条目的原时序和背光属性。

### 修改页
当前修改页包含风驰、关机阈值、快充自定义和屏幕档位，未保留的温控等功能已从代码中移除：

- **风驰 HMBird 节点**：通过 `__fixups__` 的 `soc` 目标与 PMIC/重启锚点定位 fragment，插入 `oplus,hmbird/version_type/type = "HMBIRD_OGKI"`；已存在时不重复插入。
- **关机阈值**：4 档粗调（左小右大：`2800 mV` → 3000 mV / 更高基线；已为 2800 的镜像仍保留完整 2800–3000 可调区间，不会卡死），同步修改默认 `oplus,comm` 三项欠压/关机阈值与 `silicon_p_x24` 深度放电阈值；拖动中不重建镜像，松手后提交；未触碰时零改动。
- **快充自定义**：按底包 Profile 显示对应调节项与配套结构开关（c17 为 50 个调节项 / 5 个开关，16.10.500 为 50 个调节项 / 4 个开关）；每个调节项仅 4 档（原厂 / 低档 / 中档 / 高档），拖动中只更新本地显示、松手后提交一次计划，避免滑动反复重建约 25MB 镜像造成卡顿。全部调到高档并打开开关时精确对齐成品端点；中间档在原厂与成品范围内受约束调整，不整份克隆其它变体的 profile 数值。
- **屏幕档位（实验）**：仅适配 `AB849 P1 A0022` 面板（旧 AA613 等面板已移除）；`120Hz` 保持官方默认时序不变，`144 / 165 / 175Hz` 为第三方扩展值，再次点击已选档位恢复官方默认。
- **底包识别与版本对应调整项（本地更新，未发布）**：导入镜像时按结构特征识别底包代次（`c17` 或 `c16`，不靠第三方 `model` 后缀判版本），自动匹配对应版本的原厂↔成品快充数据集、专属结构开关与还原配方；版本特征不明时默认锁定快充档位，可在「自动识别目标」卡片手动指定标尺或切换条目；同项目 hw 变体语义等价时默认开启同步改写其它条目（不等价时自动关闭，也可手动关闭）。快充卡片区分「镜像当前状态」与「本次相对镜像改了几项」，「撤销本次快充改动」回到导入原稿，「还原官方原厂快充」需二次确认。跨系统版本 DTBO 仍须与 boot/vendor 配套使用，不要把 16 系统的 DTBO 直接混刷到 C17 系统上。

### 云控页
- 提供 `24831`（一加 15）、`24821`（一加 13T）、`24851`（一加 Ace 6）、`24875`（一加 13s）四个机型项目号预设。点选仅改变选择，不会立即重置云控。
- 内置基于 libxposed API 102（`minApiVersion=101`，API 101 框架仍可加载）的模块入口，静态作用域仅 `com.oplus.cosa`，只拦截返回 String 的 `SystemProperties.get/native_get*` 读取 `ro.boot.prjname` 的结果。
- 实时显示 LSPosed 连接状态：框架版本与 API、模块是否启用、作用域是否勾选 `com.oplus.cosa`、云控进程、Hook 是否已加载（API 102 下读取框架的已 Hook 进程列表，含 PID 与状态）。
- 显示云控当前真实使用的机型代码：分别读取云控缓存（`prop_and_oplus_feature_sp.xml`）、模块心跳中的 Hook 返回值与设备真实 `prjname`，缓存与 Hook 不一致时明确提示。
- 点「清空云控数据并应用机型」会先停止当前用户的 `com.oplus.cosa`，再清空该应用数据，最后仅写回修改后的 `prop_and_oplus_feature_sp.xml`。清空前在内存中保留该文件的其他配置项。停止或清空失败时不写入。回读通过后同步 LSPosed 远程偏好，重新打开云控应用后生效。API 102 的 Hook 进程列表需要 LSPosed 2.1.0+。

### 刷写页
- **只刷当前活动槽**：不支持手动选择 A/B 槽，写入目标始终来自运行时当前槽位；写入前再次读取 bootconfig 核对槽位。
- **镜像要求**为 DTBO 表和各条目 FDT 结构有效，文件不超过目标分区容量。支持外部镜像、当前原件和修改版，无需匹配底包代次、项目号、硬件或面板，也不强制要求 AVB 签名。与分区等长时原样写入，较短时在末尾补零，超出容量时拒绝写入。结构通过不保证设备能启动。
- 本次开机写入且回读成功后，重新打开应用仍显示重启提示。清理缓存保留历史备份。再次使用已导出的修改版前会复核其内容。
- **可选刷入前备份**：在设置页开启时，写入前自动备份目标分区原版镜像并回读校验哈希；关闭时不自动保存原版镜像。
- 写入完成后整分区回读 SHA-256 校验，主按钮切换为“重启设备”。

### 设置页

手动检查更新可以再次查看已忽略的版本。忽略仅影响该版本的自动提醒。
- **DTBO 保存位置**：默认保存到公共 `Download`，也可通过系统目录选择器指定任意可写文件夹，并持久化访问授权。
- **刷入前保存原版镜像**：控制刷入前是否自动备份当前槽原版镜像。
- **缓存管理**：清理解包/打包缓存、旧会话镜像副本和 AVB 临时文件，保留当前正在使用的会话镜像。
- **关于**展示项目、版本、适配机型与 `GitHub` / `Gitee` 链接。点「更新日志」可查看 0.5.3 及历史版本的变更。点「检查更新」优先查询 Gitee，失败时查询 GitHub。下载后校验 SHA-256（发布提供时）与 APK 签名证书，确认后由用户手动安装，不自动刷写分区。

- **页面过渡与弹窗动效**：底部导航与页面空白处横向滑动均使用 `HorizontalPager` 全宽横向切页（跟手滑动、各页保留独立滚动位置，滑块等控件自行消费手势不会误切页）；更新与更新日志弹窗打开/关闭带淡入缩放动画，点击空白处或按返回键不会关闭，仅通过弹窗内按钮关闭。

## 技术栈与实现要点

| 模块 | 实现 |
|---|---|
| UI | Kotlin、Jetpack Compose、COUI 2.3.0、Kyant0 AndroidLiquidGlass |
| 二进制引擎 | 纯 Kotlin JVM `:core:dtbo`，DTBO v0 表 + FDT v17 解析/序列化，非目标条目逐字节保留 |
| AVB | 随包 AArch64 `avbtool` 与 OpenSSL 运行时，`SHA256_RSA4096`、AOSP testkey 重签、`verify_image` 验签 |
| 刷入安全链 | bootconfig 解锁/orange 校验、写入前槽位复核、按设置备份、`dd` 写入、整分区 SHA-256 回读 |
| 云控模块 | libxposed API 102（minApiVersion 101）、远程偏好 `cosa_spoofer/fake_prjname`、作用域 `com.oplus.cosa` |

## 使用条件与边界

1. **Root 权限**：读取分区、重签执行 AVB 工具和刷写分区均需要 root。
2. **Bootloader 状态**：刷写门禁要求 `/proc/bootconfig` 中 `verifiedbootstate=orange` 且 `vbmeta.device_state=unlocked`；不依赖可被 root 模块伪装的 `getprop`。
3. **AVB testkey**：重签使用公开 AOSP testkey，并非 OEM 私钥；bootloader 是否接受 testkey 签名镜像取决于设备本身的验证策略。验签通过不等于一定可启动。
4. **云控伪装**：需要在 LSPosed 中启用模块并勾选 `com.oplus.cosa` 作用域；未启用 LSPosed 时只保证偏好与缓存写入流程，不保证 `SystemProperties` hook 生效。
5. **144Hz 实验风险**：显示档位改动受面板 DDIC、驱动与固件版本限制，存在黑屏、花屏或触控/亮度异常风险。刷写前建议开启原版备份。
6. **项目兼容性**仅覆盖真我 GT7 Pro（RMX5010）的修改逻辑。刷写前请确认镜像与本机 boot、vendor 和面板相匹配，并准备好恢复原版镜像的方法。

## 下载与版本

当前版本号为 **`0.5.3`（versionCode 8）**。

- GitHub Releases：<https://github.com/qvq9999/dtbo-toolbox/releases>
- Gitee 镜像：<https://gitee.com/qvq9999/dtbo-toolbox/>（国内下载更快，Release 与 GitHub 保持同一 APK）
- 本地构建输出：`dist/DTBOToolbox-0.5.3-release.apk`（发布构建后生成，未纳入 Git）
- 当前 Release APK 共 28,036,870 字节，SHA-256 为 `F729A9C8255F5CC7504866512A1021F29E9235934AB5094C57C65AA4E644E442`
- 签名证书 SHA-256（V2）：`fc5fc9ad41782b6614e64a1a49f2ebae21717647f8a05d9fb3515b286f3f71ad`（使用项目 Release 密钥签名）

> 早期内部开发版曾使用过更高的 versionCode；从内部开发包覆盖安装公开版时，如系统提示降级安装，请先卸载旧开发包或备份后使用允许降级的安装方式。

## 构建与测试

环境要求：

- JDK 17
- Android SDK（`compileSdk 37.2`，`minSdk 26`，`targetSdk 36`）
- Gradle 9.6.1（工程当前未附带 wrapper）

PowerShell 构建示例：

```powershell
$env:JAVA_HOME = "D:\path\to\jdk-17"
$env:ANDROID_HOME = "D:\path\to\android-sdk"
& "D:\path\to\gradle-9.6.1\bin\gradle.bat" -p app `
  :core:dtbo:test :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease --no-daemon
```

Linux / macOS 示例：

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
gradle -p app :core:dtbo:test :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

签名说明：

- Release 签名使用 `app/keystore.properties` 指向你的 keystore；该文件与 `app/release-signing/` 已写入 `.gitignore`，不会提交到仓库。
- 未提供 `keystore.properties` 时仍可执行 Debug 构建；Release 构建会生成未签名 APK，可自行使用 `apksigner` 签名。
- 本地 `sdk.dir` 可写在 `app/local.properties` 中（同样已忽略）。

## 目录结构

```text
DTBO/
├── app/                      # Android 应用与 :core:dtbo 核心模块
│   ├── app/src/main/         # Compose UI、AVB、刷写、LSPosed 入口与资源
│   └── core/dtbo/            # 纯 Kotlin DTBO/FDT 解析与修改库
├── assets/                   # README 图标、预览卡片与实机截图
├── LICENSE                   # Apache License 2.0
├── NOTICE                    # 项目与第三方组件归属声明
├── THIRD_PARTY_NOTICES.md    # 第三方许可证清单
└── README.md
```

本地测试夹具、参考材料与预览生成脚本不纳入 GitHub 仓库。

## GitHub 仓库地址

- 仓库地址：<https://github.com/qvq9999/dtbo-toolbox>
- 应用内位置：设置页 → **关于** → **GitHub**（可点击跳转，常量 `GITHUB_REPO_URL`）

## 许可证

本项目采用 [Apache License 2.0](LICENSE)。

第三方组件与运行时资源的许可证清单见 [NOTICE](NOTICE) 和 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 免责声明

本项目用于设备树研究与个人设备修改。DTBO、显示时序、电池阈值和云控数据修改均可能影响设备启动或运行稳定性；请在了解恢复方式并备份的前提下自行评估后使用。
