# DTBO 调校 × 风驰 × 云控工具箱 —— 可行性与实现方案

> 阶段：方案评审稿，先不写正式工程代码。  
> 样本：`references/CosaSpoof_1.0.2.apk`、`references/out/dts`、`references/c17-300版本/dts`、`references/修改参考.jpg`、`references/dtbo_flash.sh`。

## 1. 结论

**可以做，而且工作区里已经有两块最关键的可行性证据。**

1. `references/CosaSpoof_1.0.2.apk` 是一个已经成型的 LSPosed/libxposed 模块：用 Jetpack Compose 写界面，作用域只有 `com.oplus.cosa`，通过 hook `SystemProperties` 把云控看到的 `ro.boot.prjname` 改成假项目号，再用 root 清掉云控数据并重启。新软件可以重建同等的“云控伪装”能力，并把它与 DTBO 工具合进一个 App。
2. 当前版本 DTS 已确认存在风驰插入点、温控 trip、OPLUS 充电表、关机电压阈值，以及显示时序/刷新率相关节点。前三类可以在二进制 DTBO 层面做受控修改；刷新率表虽然存在，但“超频”能否成功取决于面板/DSI PHY/DDIC，只能作为实验功能，不能承诺任意机型都能超。

**边界**：DTBO 只能修改设备树里存在的参数，不能替代内核驱动或用户态服务。LSPosed 只能做 Java/框架层拦截，不能写 dtbo 分区；**读/改/刷 DTBO 必须有 root，云控伪装需要 LSPosed 模块在作用域内生效**。两者是互补关系，不是二选一就能全开。

## 2. 工作区现有软件逆向结论

样本：`references/CosaSpoof_1.0.2.apk`  
SHA-256：`E6DA3E9CF66768276B65D5C9431C86776867A793DBE98A40B3F8908B984757E7`

| 项目 | 静态分析结果 |
|---|---|
| 包名 / 版本 | `com.spoof.cosa`，versionName `1.0.2`，versionCode `3` |
| SDK | minSdk 27，target/compileSdk 36 |
| UI 技术 | Jetpack Compose + Material3，已有现代 Compose 界面基础 |
| 权限 | Manifest 未申请 INTERNET；仅自定义动态接收器权限 |
| Xposed 类型 | 现代 libxposed：`module.prop` 为 minApi/targetApi 101、`staticScope=true` |
| 作用域 / 入口 | `scope.list` 只有 `com.oplus.cosa`；入口 `com.spoof.cosa.hook.CosaModule` |
| 配置存储 | 远程 SharedPreferences 文件 `cosa_spoofer`，键 `fake_prjname`，默认值 `"24831"`（一加 15 国行项目号） |
| Hook 行为 | 遍历 `android.os.SystemProperties` 的 `get`、`native_get` 等返回 String 的方法；当第一个参数是 `ro.boot.prjname` 时返回缓存假值，其余参数走原 `proceed()` |
| 生效范围 | 仅目标进程 `com.oplus.cosa` 看到假项目号，不是全局 `resetprop` |
| root 能力 | 存在 `ProcessBuilder("su", "-c", script)`，带超时与错误回传 |
| root 脚本用途 | `am force-stop com.oplus.cosa` → 清空 `/data/user/0/com.oplus.cosa`、`/data/user_de/0/com.oplus.cosa`、`/data/data/com.oplus.cosa` 顶层数据 → `sync; sleep 2; reboot` |
| 产物线索 | 源文件带 R8 混淆，无独立原生算法库；资源与实现主要是 Compose/UI + 很窄的属性 hook |

**判断**：它的“改云控”本质是**云控设备身份伪装**：让云控 App 以为自己在一加 15 上，从而拉取对应机型的策略；配套 root 操作是清云控数据并重启使策略重新下发。它不是云控策略编辑器，也没有修改 DTBO。

对新软件的含义：

- 不必也不建议二次打包这个 R8 混淆 APK；它的价值是验证了目标字段、远程偏好键、libxposed API 用法与 root 清数据流程。新工程重写更可控。
- 新 App 若也做 Xposed 模块，**不要与旧 CosaSpoof 同时启用对同一属性的 hook**；迁移后停用旧模块，或只让新模块接管。
- 云控重置脚本会删数据并自动重启，产品里必须做成二次确认、默认不自动执行，并保留操作日志。

## 2.1 新增修改教程与刷写脚本评审

### `references/修改参考.jpg`

截图是面向真我 GT7 Pro 的实战教程（2025-06-20），说明“改关机电压、充电、超频 144Hz、增加风驰”的文本编辑步骤。它把可行路径具体化了，但也说明参数随版本变化：

- 解包得到 6 个 DTB，教程只要求修改 `dtb.3`。这与 `c17-300` 的结构吻合：`dtb.3` 头部是 `oplus,project-id = <0x605f>`、`oplus,hw-id = <0x8 0x9 0xa>`，正好对应一组 project/hw；若本机属于这组标识，活动条目就是它。**App 必须先按 project/hw/msm/board id 选出活动条目，不能默认改 `dtb.0`，也不能把所有变体当成同一份配置。**
- 温控：教程指出 `thermal-engine-trip` 由高通温控引擎处理、`thermal-hal-trip` 由系统 HAL 响应；涉及 `lte_cdev`、`nr_cdev`、`display_cdev1/2/3`、`shell_front/frame/back` 等温区/冷却设备。
- 关机电压：示例把 `vbat_uv_thr_mv`、`vbat_charging_uv_thr_mv`、`chg_shutdown_max_mv` 分别改为 `0xaf0`(2800 mV)、`0xa8c`(2700 mV)、`0xaf0`(2800 mV)；还提到 `oplus,reserve_chg_soc`、`oplus,hidden_soc_percent`。
- 电池保护/充电：涉及 `silicon_p_x24`/`deep_spec` 深度放电策略（`deep_spec,uv_thr`、`count_thr`、`vbat_soc`、`count_step` 等）和 `oplus,ufcs_charge` 下的 `oplus,ufcs_strategy_batt_high_temp`、`oplus,ufcs_strategy_high_current` 温度/电流数组。
- 144Hz 配方：复制官方 120Hz timing 到新档位，修改 `qcom,mdss-dsi-qsync-off-commands`、`oplus,adfr-min-fps-mapping-table`、`qcom,mdss-dsi-panel-clockrate`、`qcom,mdss-dsi-panel-framerate`、`qcom,msm-mdp-transfer-time-us`（原文拼写）、`cell-index` 等，并在冷却映射里增加档位。
- **不能照抄教程数值**：`c17-300` 的 `dtb.3` 中对应电池 profile 是 `silicon_p_x23` 而不是 `x24`；深度放电曲线属性实际叫 `deep_spec,ddbc_curve`/`deep_spec,ddrc_strategy_name`；当前实际 AB849 面板节点里没有教程写的 `qcom,msm-mdp-transfer-time-us`（实际字段为 `qcom,mdss-mdp-transfer-time-us`，且活动节点命中情况不同），`panel-clockrate` 在当前 DTS 里反编译成字符串 ``"B`0"`` 而非教程的 `<0x4fa6a000>`。因此教程只能作为“改哪些语义字段”的参考，数值和编码必须以目标固件实际二进制节点为准。

### `dtbo_flash.sh`（v1.2.0，1958 行，SHA-256 `7C99A441…7399E`）

脚本是 Android `/system/bin/sh` 工具箱，入口强制检查 `id -u == 0`；内置 AArch64 的 `dtc`、`mkdtimg`、`openssl` 和自带 Python 运行时的 `avbtool`。它包含：

1. **提取/解包**：从 `/dev/block/by-name/dtbo[_slot]` 复制原始镜像；用 `mkdtimg dump` 拆出 dtb，再用 `dtc -I dtb -O dts -@` 转文本；从 `/proc/cmdline` 提取启动参数。
2. **提取 AVB 元数据**：用 `avbtool info_image` 保存 `PARTITION_SIZE=25165824`、`HASH_ALG=sha256`、`PARTITION_NAME=dtbo`、`SALT=4e9944b16d6970c8ef00ef8d40487f64`、`ALGORITHM=SHA256_RSA4096`、`ROLLBACK_INDEX=0`、`RELEASE`、`PROP`。
3. **重打包并重签**：逐个 `dtc -I dts -O dtb -@` → `mkdtimg create dtbo_new.img --page_size=4096` → `avbtool add_hash_footer`，传入原 partition_size/salt/hash/name/algorithm/rollback/release/prop，私钥使用脚本自带的 `bin/testkey_rsa4096.pem`（AOSP 测试密钥，不是 OEM 私钥）。
4. **刷入**：root 下用 `dd if=<选择的.img> of=/dev/block/by-name/dtbo_a|dtbo_b|dtbo` 写入；A/B 自动模式会同时写 `dtbo_a` 和 `dtbo_b`，随后 `reboot`。另有手动选槽、从预置目录选机型的刷入模式、未用槽复制（实验性）、清文件和教程链接等菜单。

**关于“免关 AVB 校验”的准确结论**：

- 脚本没有改 `vbmeta`、没有改 bootloader 验证开关、没有关闭 verity；它做的是把修改后的 DTBO **重新生成合法的 AVB hash footer，并用 AOSP testkey 重签**，同时保留原 AVB 元数据（salt/算法/rollback/property 等）。
- 因此它不是“绕过 OEM 信任链的签名校验”。在已解锁/橙状态或 bootloader 本来就不强制 OEM dtbo 公钥的环境，这种 testkey 重签镜像可能直接可启动；在仍强制 OEM key/chain descriptor 的锁定环境，单靠这个脚本仍会校验失败。具体某机型是否接受 testkey 重签，必须实机验证，不能宣传成通用免校验。
- 原厂 OEM 签名确实失效，但“修改后签名必然无法通过”应修正为：**可用 testkey 重签成结构合法的 AVB 镜像；是否被 bootloader 接受取决于设备验证策略/解锁状态**。
- 脚本自身的风险点：允许某个 DTS 编译失败后跳过继续打包；`mkdtimg create` 没有显式保留原始每个条目的 `id/rev/custom` 选择元数据；签名前没有独立校验重建镜像与原始镜像差异/大小；刷入前没有备份、没有检查 `verifiedbootstate`、没有回读 SHA-256，也不校验所选文件是否与机型匹配；自动模式直接覆盖两个槽位。新 App 应保留它的重签思路，但不照搬这些缺口。

## 3. 功能可行性矩阵

| 功能 | 判定 | 设备树依据 / 实现方式 | 关键限制 |
|---|---|---|---|
| 增加风驰 HMBird 节点 | **可行，已验证模式** | `references/c17-300版本/dts` 顶层 `fragment@15` 指向 `&soc`，含 `reboot_reason`/`pmic-pon-log`/`regulator-ocp-notifier`；旧 `references/out/dts` 是改名后的同一角色块（指向 `&soc`，含 `oplus-pmic-monitor-log`/`oplus-ocp-state-log`）。动态按角色识别后插入 `oplus,hmbird { version_type { type = "HMBIRD_OGKI"; }; };` | DTBO 只是使能/类型标识；内核没有对应 HMBird/sched_ext 驱动时不会凭空生效，更不会变成一加 15 二代 HMBird II |
| 改温控 | **可行，效果受内核/温控 HAL 约束** | `references/c17-300版本/dts/dtb.3.dts` 顶层 overlay 中统计到 97 个 `temperature` 属性、38 个 `trips` 节点（另有 polling-delay、cooling-maps、GPU/显示/电源管理温区）。教程补充了 `thermal-engine-trip`/`thermal-hal-trip` 与 `lte_cdev`/`nr_cdev`/`display_cdev*` 的角色。可修改 trip 的 `temperature`（毫摄氏度）与 `hysteresis` | 只能改 DT 驱动的 trip；用户态热管理/内核硬编码 clamp 可能覆盖。`critical`/硬件保护点应只读；需保留冷却映射 phandle |
| 改充电 | **可行但高风险，必须白名单** | `dtb.3` 的 `oplus_chg_core`/`oplus,wired`/`oplus,ufcs_charge`/电池 profile 中存在 `oplus_spec,fccmax-ma-lv/hv`、`led_on-fccmax-ma`、`input-power-mw`、`pd-iclmax-ma`、`qc-iclmax-ma`、`fv-mv`、`sw-fv-mv`、`wired-ffc-fv-mv`、`wired-ffc-fcc-ma`、`wired-ffc-fcc-cutoff-ma`，以及教程点名的 `oplus,ufcs_strategy_batt_high_temp`、`oplus,ufcs_strategy_high_current` | 充电电流是温度/电压分档表，不是单个数字；充电 IC/电量计固件、Type-C/适配器协商、OPLUS 充电服务、热控都可能再限流。必须按完整表变换并做上下界校验 |
| 改关机/低压阈值 | **可行但高风险，必须白名单** | `dtb.3` 中 `oplus_spec,vbat_uv_thr_mv = <0xbb8>`（3000 mV）、`oplus_spec,vbat_charging_uv_thr_mv = <0xb54>`（2900 mV）、`oplus,chg_shutdown_max_mv = <0xbb8>`（3000 mV），教程示例降到 2.8/2.7/2.8 V；默认段与 `silicon_p_x23` 等电池 profile 各有一份，并关联 `deep_spec,uv_thr` 深度放电保护 | 有多份 profile/重复语义；需同步修改或锁定实际电池 profile，保持“充电截止/欠压/关机/深度放电保护”关系约束。电池厂商保护板与电量计仍可能先动作 |
| 超频刷新率 | **有具体教程配方，仍需按版本验证** | 教程给出复制官方 120Hz timing 改 144Hz 的字段清单；`references/c17-300版本/dts/dtb.3.dts` 的 `fragment@107` 含真实面板 `qcom,mdss_dsi_panel_AB849_P_1_A0022_dsc_cmd` 的 `timing@sa_fhd_60`、`timing@sa_fhd_120`、`timing@oa_fhd_120`、ADFR min-fps 命令、QSync 配置，也混有大量参考/测试面板 | 当前活动面板原生是 60/120 档，且当前固件的 `panel-clockrate` 编码、属性名与教程不同，不能直接照抄数值。真正超到 144 需像素时钟、porch、DSC/DSI PHY/DDIC 全部配合；失败可能黑屏。只能按固件指纹做实验 profile 并实机验证 |
| 导出原厂/修改后 DTBO | **可行** | root 读当前槽 dtbo 原始字节流；原件原样导出；修改后从副本重建 DTBO，可再用原 AVB 元数据 + AOSP testkey 重签后导出 | 原厂镜像含 AVB footer/对齐；导出必须保留原始分段；修改版要标注“testkey 重签，非 OEM 签名” |
| 一键刷入 | **机械上可行，有条件** | root 将校验过的修改镜像写回 `dtbo_<slot>` 块设备，写后回读 SHA-256 校验；可复用教程脚本的 `avbtool add_hash_footer` 重签链路 | 必须有 root；testkey 重签镜像能否启动取决于设备验证策略/解锁状态，锁机强校验不保证。App 仍应做 `verifiedbootstate` 分流和强制备份，不提供无保护的一键 |
| 云控伪装 | **可完整复刻现有功能** | LSPosed 模块作用域 `com.oplus.cosa`，hook `SystemProperties` 的 `ro.boot.prjname`；远程偏好保存假项目号；root 可选清云控数据+重启 | LSPosed 需启用模块并把 `com.oplus.cosa` 勾进作用域。更深度的“直接改云控策略/拉取接口”不在现有 APK 内，需要额外目标 APK/流量样本 |

### 刷新率的额外说明

- 工作区 `references/out` 与 `references/c17-300版本` 两版均含 `display-timings`、`dsi-dyn-clk`、`oplus,dsi-panel`、`mdss-dsi-panel-framerate` 字样，说明 DTBO 路线不是完全无门。
- 新教程给出了 144Hz 的具体做法：以官方 120Hz 档为模板复制，改 QSync、ADFR min-fps、panel clockrate、framerate、transfer time、cell-index 并增加冷却档位。它证明“改哪些字段”有现实先例，但教程基于的固件与当前 `references/c17-300版本` 的字段编码/值并不完全一致，必须按实际 DTB 基线生成 diff，不可硬套。
- 但 `c17` 中同时存在真实 OPLUS 面板、高通参考面板、模拟面板，必须通过 cmdline/显示设备 phandle/面板名及实机面板 ID 锁定真正生效的节点，不能全局替换或改到别的面板。
- 建议把它定位为 **“实验性刷新率实验室”**：先支持调 ADFR/QSync 最低刷新/现有档位，再对白名单面板做实机超频试验；未经实测不写“支持 144/165Hz”。

## 4. 总体架构

```text
┌──────────────────────────── Android App (Kotlin + Jetpack Compose) ───────────────────────────┐
│ COUI/ColorOS 风格 UI                                                                            │
│  总览 Dashboard │ 调校实验室 │ 云控伪装 │ 备份 / 导出 / 刷入 │ 日志                              │
└───────────────┬───────────────────────────────┬───────────────────────────────┬────────────────┘
                │ UDF / StateFlow               │                               │
        ┌───────▼────────┐              ┌───────▼────────┐              ┌───────▼─────────┐
        │ Domain          │              │ Root 执行层     │              │ LSPosed 入口     │
        │ DeviceProbe     │              │ su 会话/白名单  │              │ CloudControlModule│
        │ CapabilityScan  │              │ 读块/写块/重启  │              │ (com.oplus.cosa) │
        │ PatchPlan       │              │ 超时/退出码     │              │ RemotePrefs      │
        │ Validation      │              └───────┬────────┘              └───────┬─────────┘
        └───────┬────────┘                      │                               │
        ┌───────▼──────────────┐       /dev/block/by-name/dtbo[_slot]     SharedPreferences
        │ core-dtbo (纯 Kotlin)│
        │ DTBO table + FDT 树  │
        │ 二进制 Patch / 校验   │
        └──────────────────────┘
```

Gradle 模块建议：

- `:app`：Compose UI、导航、ViewModel、DI、本地配置。
- `:core:dtbo`：纯 JVM 库，DTBO 表解析/FDT 树编辑/重建/校验，单元测试不依赖 Android。
- `:platform-root`：设备探测、root 会话、分区读写、备份管理。
- `:xposed-entry`：libxposed 入口（与 APK 同包打进 dex，只在被注入进程加载；UI 进程不初始化 hook）。

### 4.1 为什么修改二进制 FDT，而不是手机里 dts→文本改→dtc 回编

工作区里的 DTS 是反编译结果，带 `0xffffffff` 外部 phandle 占位、`__symbols__`、`__fixups__`、`__local_fixups__`，还有非标准顺序；文本往返很容易丢信息或改变布局。生产工具应：

1. root 读原始 DTBO 镜像到应用私有目录，原样保存。
2. 解析 Android DTBO 表头/条目，对每个 FDT 条目解析二进制节点/属性。
3. 只在内存副本上做原子 Patch：
   - `SetU32(path, property, index, newValue)`：同长度原位改值，如温度/电压阈值、数组元素；
   - `TransformArray(path, property, scale/offset, guard)`：如充电分档表整体限幅；
   - `AddNode(parentPath, name, properties)`：如 `oplus,hmbird/version_type/type`，重建所在 FDT 的 struct/strings 区并更新 totalsize/偏移；
4. 保持 phandle、`__fixups__`、`__local_fixups__`、其他未改条目、DTBO 对齐/条目顺序与管理数据；未涉及的 FDT 条目逐字节保留。
5. 若走教程脚本的 AVB 路线：用原镜像 AVB 元数据 + 自带 AOSP testkey 对重建镜像执行 `add_hash_footer` 重签，并校验输出长度/分区大小；把“testkey 重签、非 OEM 签名”写入结果状态。
6. 结构校验通过后再写回/导出。DTS 文本只用于“给人看的 diff / 报告”，不参与回编。

## 5. 各功能模块设计

### 5.1 设备探测与能力发现

启动时读取（无 root 可读项直接 `getprop`，块设备/文件哈希需 root）：

- `ro.product.brand/model/device/name`、`ro.build.display.id`、`ro.build.version.oplusrom` 等；
- `ro.boot.prjname`、`ro.boot.hardware.platform`、`ro.boot.slot_suffix`、`ro.boot.verifiedbootstate`；
- cmdline 中 `msm_drm.dsi_display0=`、项目号；`dtbo` 分区大小/SHA-256；
- root 状态（`su -c id`，带超时/授权提示）、LSPosed 模块激活状态、目标 `com.oplus.cosa` 是否安装/版本。

**能力扫描不写死行号或 fragment 编号**。解析整棵 FDT 树与 `__fixups__`，按目标符号和节点角色生成能力清单。未知固件默认“只读分析 + 导出”，不允许盲套参数。

### 5.2 风驰模块

两种布局都识别：

- 旧式：顶层 fragment 的 target 经 `__fixups__` 指向 `soc`，overlay 内有 `reboot_reason`、`pmic-pon-log`、`regulator-ocp-notifier`；在 `__overlay__` 的第一个子节点前添加。
- 新式：target 指向 `soc`，overlay 内是 `oplus-pmic-monitor-log`、`oplus-ocp-state-log`、`oplus_secure_common`；同样添加。
- 已存在 `oplus,hmbird`：显示“已启用/检测到自定义节点”，不重复添加；找不到可靠锚点或出现多个候选：禁用开关并报告“固件不匹配”。

UI 用开关卡片显示“DTBO 节点：未写入/待写入/已写入”“内核风驰支持：由用户内核决定”。App 不打包也不伪造 HMBird 内核驱动。

### 5.3 温控模块

- 从 overlay 中收集 `thermal-zones`/各温区 `trips`/`cooling-maps`，展示温区名、类型（passive/hot/critical）、原温度、目标温度、hysteresis、是否被 cooling map 引用。
- 典型 UI：原值 → 新值，±°C 步进或“性能 +3°C / 均衡 0 / 保守 -3°C”预设；`critical`、看门狗、PMIC 硬件保护点锁定只读。
- 每个值写回时校验类型/长度/单位、最大偏移、必须大于 hysteresis、不得小于当前温度等；支持只改被动降频 trip，不动关机保护 trip。
- 验收看点：`/sys/class/thermal/thermal_zone*` 的 trip 点/温区策略与运行时是否按新阈值限频。

### 5.4 充电与关机电压模块

第一版不做“随便填任意寄存器/任意 mV”，做**设备 profile 白名单**：

- 充电参数按语义映射为几个用户可理解的旋钮：
  - 充电电流上限（对 `fccmax-ma-lv/hv`、`led_on-fccmax-ma`、`wired-ffc-fcc-ma` 等对应表整体等比缩放，四舍五入并限制在原值安全比例内）；
  - UFCS/快充策略（教程中的 `oplus,ufcs_strategy_batt_high_temp`、`oplus,ufcs_strategy_high_current`，按完整温度/电流数组同步修改）；
  - 输入功率/适配器档位限制（`input-power-mw`、`pd-iclmax-ma`、`qc-iclmax-ma` 等）；
  - 恒压/快充截止电压（`fv-mv`、`sw-fv-mv`、`wired-ffc-fv-mv` 等）。
- 关机/欠压参数映射为“电池关机阈值（mV）”，读取并同步所有相关属性：`vbat_uv_thr_mv`、`vbat_charging_uv_thr_mv`、`chg_shutdown_max_mv`，并检查 `deep_spec,uv_thr` 等深度放电保护是否联动；多电池 profile 默认同步修改，或在识别到活动 profile 后只改活动项。
- 约束示例：充电欠压阈值 < 欠压/关机阈值 ≤ 安全上限；不得把高压/快充表推到原值以上无上限；空值/长度变化拒绝。最终边界以实机验证和电池保护为准。
- UI：每个旋钮显示“原值 → 修改值”，高风险参数用琥珀色“实验”徽标；默认均衡 profile 不改变原值。

### 5.5 刷新率实验室（实验）

- 先解析活动显示链：cmdline 的 panel 名 + `oplus,dsi-display-dev/oplus,dsi-panel-primary` 的 phandle 解析到实际 panel 节点；只在结果唯一时开放。
- Phase A：只读展示所有 timing 档位、`mdss-dsi-panel-framerate`、前后 porch、DSC/PHY、ADFR/QSync 配置；支持修改 ADFR 最低帧率等可逆软档位。
- Phase B：参考教程建立候选 144Hz profile（复制 120 timing、改 QSync/ADFR/framerate/clockrate/transfer-time/cell-index），但只对已实机验证的 `(project, panel ID, firmware hash)` 开放，修改该 panel 的所有必要 timing 参数，并提供“原厂/实验”切换。生成镜像后先校验范围，再提示可能黑屏、花屏、触控/亮度异常、面板寿命风险。
- 不在通用界面暴露“所有面板一键 165Hz”之类不可靠按钮。

### 5.6 云控模块（LSPosed 入口）

- 新模块复用现有验证过的机制：`staticScope=true`、作用域 `com.oplus.cosa`、入口类继承 `io.github.libxposed.api.XposedModule`；`onPackageReady` 且包名匹配才安装 hook，记录日志，`hooksInstalled` 原子防重。
- 偏好文件同名兼容：`cosa_spoofer` / `fake_prjname`，默认 `24831`；UI 通过 libxposed service/远程偏好读写，模块进程内注册变更监听更新 `cachedFakePrjname`。
- Hook 面保持最小：`SystemProperties.get/native_get` 等 String 返回方法；只拦 `ro.boot.prjname`，其他参数 `proceed()`。不在 system_server 或其他 App 全局注入。UI 提供预设：24831 一加 15、24821 一加 13T、24851 一加 Ace 6 等，也支持自定义校验后的数字项目号。
- 提供两个独立操作：
  1. “应用伪装”：保存假 prjname（LSPosed 模块作用域内生效）；
  2. “重置云控并重启”：root 执行现有等价的 force-stop、清 `com.oplus.cosa` 数据、sync/sleep、reboot 流程。必须显示清理范围、二次确认和日志；默认不自动重启。
- 如果以后要做“真正改云控策略/接口参数”，需要额外提供 `com.oplus.cosa` APK 或网络/配置样本，单独立项；当前方案只保证复刻已看到的身份伪装能力。

### 5.7 备份、导出、刷入

统一镜像流程（任何写入/导出都从同一条管线走）：

```text
选择当前槽 dtbo 块设备
  → root 读取完整镜像（含表、所有 FDT、padding/AVB 尾部）
  → 原始镜像落盘 + SHA-256 + 设备指纹
  → 在内存副本应用 PatchPlan
  → 结构校验 + 差异报告（原值→新值、改动节点路径、改动字节数）
  → 可选 AVB 重签（原元数据 + testkey）→ 校验镜像长度/分区名/结构
  → 导出原件 / 修改件
  → （可选）root 写入当前槽 → 回读整分区 SHA-256 对比 → 提示重启
```

- 存储位置：App 私有 `filesDir/backups/<fingerprint>/<timestamp>/original.img`、`patched.img`、`plan.json`；用户导出走 SAF `ACTION_CREATE_DOCUMENT` 保存到自选目录，文件名带项目号/槽位/版本/时间，原件和修改件成对导出。
- 一键刷入只写 `dtbo_<current_slot>`；写前二次确认三行摘要：目标块设备、原/新 SHA-256 前 12 位、改动模块列表。支持“只导出不刷入”。
- 写后回读校验；失败时提示用已保存原件恢复。恢复入口单列，不藏在菜单深处。
- **AVB**：原 OEM 签名失效，但可参考教程脚本用原 AVB 元数据 + AOSP testkey 重新生成合法 footer；这不是绕过 OEM 信任链。`verifiedbootstate` 非 orange/非解锁环境直接禁用写块，只允许导出；具体该机型是否接受 testkey 重签 dtbo，需实机验证后再把“一键刷入”标为可用。新 App 不照搬脚本跳过编译失败、无备份、双槽直接 dd 等做法。

## 6. UI / 交互：COUI / ColorOS 风格

技术：Kotlin + Jetpack Compose + Material3（现有 APK 已验证 Compose 可运行），自绘 COUI 风格视觉，不依赖闭源设计 SDK。

- 视觉语言：暖白/浅灰底、超大圆角卡片、细描边与轻高光、柔和青绿主色 + 琥珀风险色；大号数字参数、原值→新值对比；深色模式跟随系统；页面切换/开关/数值变化用弹簧与淡入动画；触感反馈适度。
- 底部导航 4 个主入口：
  1. **总览**：机型/项目号/系统版本/槽位卡片；root、LSPosed、DTBO 状态徽章；快捷按钮“备份原厂 DTBO”“查看改动”“一键刷入”。
  2. **调校**：分段标签“风驰 / 温控 / 充电 / 电池 / 刷新率实验”；每个卡片有状态（已识别、可调、只读、实验）、原值→新值、开关和底部说明抽屉。实时汇总待写入改动数。
  3. **云控**：当前真实 prjname、伪装 prjname 预设选择、LSPosed 激活状态、模块作用域状态、“保存伪装”“清云控数据并重启”。
  4. **产物/刷入**：备份列表、原件/修改件导出、改动 diff、刷入按钮、操作日志和校验码。
- 状态反馈：扫描中骨架屏、无 root/LSPosed 时给出明确原因与入口，不把未生效显示为已生效；每次构建设备指纹，切换固件/系统升级后自动标记旧 profile 不匹配。

## 7. 分阶段落地与验收

| 阶段 | 交付 | 验收标准 |
|---|---|---|
| P0 解析器原型 | 纯 Kotlin DTBO/FDT 解析器 + 编辑器 + AVB 元数据读取/重签适配；用真机 dtbo dump 做测试夹具 | 不改任何字节时 parse→rebuild 与原件逐字节一致；能枚举所有 FDT、节点、`__fixups__`、按 project/hw/msm/board id 选活动条目；能复现脚本的 AVB 重签参数 |
| P1 基础 App | Compose 壳、总览、设备探测、root 状态、只读扫描、原件备份/导出 | 在真机读取正确槽位、导出原件 SHA-256 与块设备一致；无 root 时只读降级不崩 |
| P2 风驰 + 温控 | 两类风驰锚点识别、AddNode、温控列表/偏移修改、预览与二进制校验 | 生成镜像后 FDT 结构合法、目标路径/属性正确、未改条目字节一致；实机重启后节点/温区可见（内核功能需内核支持） |
| P3 刷入 + 云控 | 一键写块/回读/恢复；AVB testkey 重签；libxposed 云控模块、远程偏好、root 重置云控 | 写后回读一致、可恢复原件；重签镜像格式/长度合法且记录非 OEM 签名；LSPosed 内 `com.oplus.cosa` 读到伪装 prjname，清数据后日志可查 |
| P4 充电/关机电压 | 充电表和阈值白名单 profile、边界校验、高风险 UI | 只在已 dump 验证 profile 上开放；改动表长度/单位/约束全通过；实机充电、温升、低电关机验证后才标“稳定” |
| P5 刷新率实验 | 活动面板解析、只读 timing 展示、参考教程建立 144Hz 候选 profile、白名单实验超频 | 仅在验证面板/固件组合上开放；保留恢复；不以“能生成镜像”冒充“超频成功” |

**构建环境（已就位并实际使用）**：`D:\DevTools` 下有 `jdk`（OpenJDK 17.0.2）、`android-sdk`（已安装 platforms android-34/36/37.0、build-tools 34/36/37、platform-tools adb/fastboot、cmdline-tools）。为接入最新 COUI 2.3.0（依赖 Compose Multiplatform 1.11.1、Kotlin stdlib 2.4.10、compileSdk 37），另下载了 `D:\DevTools\gradle-9.6.1`，工程使用 Gradle 9.6.1 + AGP 9.3.1 + Kotlin/Compose 插件 2.4.10 + compileSdk 37。

**UI 模板决策**：不自绘，直接采用 GitHub `suqi8/coui` 的 COUI 2.3.0（ColorOS 17 风格组件库，Maven Central 发布），并按其官方 `coui-app` skill 的规则使用 `COUITheme`、`Scaffold`、`TopAppBar`、`Card`、`Button`、`Switch`、`Slider` 等组件。**底部导航栏采用 GitHub `Kyant0/AndroidLiquidGlass`**（Maven Central `io.github.kyant0:backdrop:2.0.2`、`shapes:1.2.1`），官方 `LiquidBottomTabs`/`LiquidBottomTab` 与拖拽/高光工具已完整移植进工程，支持点击与按住胶囊横向拖动切换；详见 `docs/implementation-status.md`。因 backdrop 2.0.2 要求 compileSdk 37.2，工程编译 SDK 调整到 37.2（已安装 `platforms;android-37.2`）。

注：本机没有 `dtc`/`mkdtimg`/`avbtool` 的 Windows 版本（脚本自带的是 AArch64 ELF，只能在手机上跑）。因此桌面端验证依赖自研的纯 Kotlin DTBO/FDT 引擎；`dtc` 交叉验证与 AVB 重签留到真机或 CI 的 Linux 容器完成。**v0.1.0 已实现并部分验证，功能进度与未完成项见 `docs/implementation-status.md`。**

## 8. 主要风险与前置验证

1. **最大工程风险是实机变砖/黑屏，不是 UI**：刷入前必须有原件备份、SHA 校验、恢复流程；首次上机建议只做“只读解析+导出”和风驰/温控单点，再分档增加充电/刷新率。
2. **DTBO 不是万能配置层**：温控/充电/刷新率最终效果受内核驱动、用户态 HAL、面板 DDIC、充电硬件限制；软件显示的是“已写入设备树”，不等于实测生效。
3. **AVB 是刷入的硬门槛**：OEM 签名无法重签；教程脚本能做的事是保留原 AVB 元数据并用 AOSP testkey 重新签 footer，不能改变锁机强校验。产品必须以 `verifiedbootstate` 分流，锁定状态只读，并记录“非 OEM 重签”状态。
4. **参数必须按固件指纹和活动条目绑定**：out 版与 c17-300 版布局明显不同（10 个 vs 6 个 DTS，不同平台/项目号、不同 fragment 结构、`__local_fixups__` 镜像重复等），教程只改 `dtb.3` 是因为该固件 project/hw 对应 `dtb.3`。绝不硬编码文件序号/行号；以 `project + hwid + build fingerprint + dtbo sha256` 做 profile 键。
5. **云控更深功能需额外样本**：现有 APK 只支持 `ro.boot.prjname` 伪装；若目标是改具体云控策略字段、服务器下发或屏蔽某类云控，需要 `com.oplus.cosa` APK/流量进一步分析，不能先从现有软件推断已具备。

## 9. 建议先做的验证顺序

1. 真机 root 读取当前槽 `dtbo`，与原厂固件提取物比对 SHA/长度，完成 P0 解析器零改动往返测试。
2. 仅导出原件；再用副本生成“只加风驰”镜像，静态核对后实机刷入/重启，确认节点出现。
3. 温控单参数小步修改，验证实际 thermal trip 变化；随后才做充电表和关机阈值。
4. 最后处理刷新率实验室与更深入的云控能力。
