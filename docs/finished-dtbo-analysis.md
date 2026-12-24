# 第三方成品 DTBO 逆向分析报告

分析对象：`dtbo_c17第三方成品_.img`（工作区根目录，25,165,824 字节，SHA-256 `899a637728cd1c23cba6c64680e68282d8b2498aa5c7111c16e4e25eba6af781`）  
对照基线：`analysis/device/real-dtbo-a.img`（本机当前槽只读转储，SHA-256 `9162096d9489324261627a8954f4457e3734003d982890fcec977c0b391c7353`，与 `references/c17-300版本/dts` 同代）  
方法：独立只读解析 DTBO 表、FDT v17、AVB footer/vbmeta；先按 `oplus,project-id`/`oplus,hw-id`/节点内容对齐条目与 overlay，再剔除 phandle 重编号噪声做语义 diff。未刷入、未执行成品内任何代码。

---

## 1. 一句话结论

这是一个基于同代 c17（Sun/pista，6 条目）固件的 **“充电/电池激进增强 + 屏幕多档刷新率注入 + 少量内存回收/日志开关”** 改包，署名 `jzmod_dtb.0…5`。它 **没有改温控 trip，也没有新增风驰**（原厂 c17 已有 `oplus,hmbird`）。最值得软件借鉴的不是它的数值，而是三点：**① 屏幕刷新率用“克隆完整 timing 节点并保留原生 120Hz”而不是原地改 120；② 充电/电量计参数按运行时电池配置节点精确下刀；③ 数组表必须保持长度/行结构。** 成品自身存在 AVB 哈希不自洽和一张充电表少一个 cell 的确定性缺陷，不能把它的字节当成正确性标准。

---

## 2. 身份、条目顺序与“真改动”规模

### 2.1 容器与条目

| 项 | 基线 `real-dtbo-a.img` | 成品 |
|---|---|---|
| DTBO header | v0，page 4096，6 条目，total 7,354,734 | v0，page 4096，6 条目，total 7,474,870（+120,136） |
| 每条目 `model` | `Qualcomm Technologies, Inc. Sun MTP,pista` | 同前缀 + 两个空格 + `jzmod_dtb.0` … `jzmod_dtb.5` |
| phandle 节点数 | 806 | 804（删除 2 个带 phandle 的节点） |

成品条目顺序与基线不同，按内容对齐后的映射：

| 成品条目 | project-id / hw-id | 对应基线条目 |
|---|---|---|
| P0（jzmod_dtb.0） | `0x605f` / hw `<0x8 0x9 0xa>` | S3 |
| P1（jzmod_dtb.1） | `0x605e` / hw `<0x28 0x18 0x21 0x10 0x19 0x20>` | S1 |
| P2（jzmod_dtb.2） | `0x6018` / hw `<0x28 …>` | S2 ← **本机 `ro.boot.dtbo_idx=2`、`prjname=24600` 实际命中的条目** |
| P3（jzmod_dtb.3） | `0x605f` / hw `<0x28 …>` | S0 |
| P4（jzmod_dtb.4） | `0x6018` / hw `<0x8 0x9 0xa>` | S4 |
| P5（jzmod_dtb.5） | `0x605e` / hw `<0x8 0x9 0xa>` | S5 |

即成品把基线的 `#0` 与 `#3` 对调，其余原位。**本机活动条目 #2 仍是 6018/hw28，索引未变**；但任何“按条目序号假设硬件变体”的逻辑都会在其他项目上错配。

### 2.2 去除假差异后，改了什么

重编译使所有 phandle 重新编号：P2 有 739 个 `phandle` 自身值变化、344 个引用型属性只是指向同一节点但数值变了（合计上千处原始字节差异），全部不计入实改。语义对齐后，6 个条目套的是同一套修改；本机活动条目 P2 的规模是：

- **修改既有属性 238 项、新增属性 422 项、删除属性 235 项**（大部分增减来自显示 timing 节点的增删）。
- 真正涉及语义的 overlay 只有 8 组：基线 `fragment@55/56/61/64/67/78/82/107`（成品中因删了一个 fragment，编号整体前移一位，如 `107→106`）。
- 另有：删除 `fragment@43`（`modem_pas`）、精简原 `fragment@44`（`reserved_memory`）。
- 根 `__symbols__` 805 项、`__fixups__` 860 项、`__local_fixups__` 454 项全部能解析到实际节点/属性，**FDT 引用自洽**。

> 变体差异：P1/P5（`0x605e` + hw28）的基线 `oplus,mms_gauge` 只有 `silicon_p_x24` 子节点，缺少顶层 `deep_spec,curr_max_ma/curr_limit_ma/curr_limit_ratio` 与完整 `ddrc_strategy`；成品对这两条额外补齐顶层默认值，所以改动数 294 而非 238–239。PPS 在 P1/P5 还多改 `pps_ibat_over_third/oplus: 4400→6400`。意图与其余条目一致：**默认值 + x24 运行时配置一起写**。

---

## 3. AVB / 签名：成品本身不自洽

| 检查 | 基线 | 成品 |
|---|---|---|
| footer magic / 版本 | AVBf 1.0 | AVBf 1.0 |
| footer `original_image_size` | 7,354,734 = DTBO total | **7,349,010 ≠ DTBO total 7,474,870** |
| `vbmeta_offset` | 7,356,416（4096 对齐） | 7,474,870（**未 4096 对齐**，紧跟数据末尾） |
| vbmeta | AVB0，SHA256_RSA4096，2240 B，avbtool 1.3.0，rollback 0 | 同算法/大小/版本，但 salt、公钥、签名、fingerprint 时间戳均不同 |
| hash descriptor | `image_size=7,354,734`，partition `dtbo`，digest `e1ebffec…e5f4` | `image_size=7,349,010`，digest `c5d4c295…3f01` |
| 实测 `SHA256(salt‖image[0..image_size))` | `e1ebffec…e5f4` = digest ✅ | `299dc0d0…5ca` ≠ digest ❌ |
| 公钥 | 模数与工作区 `testkey_rsa4096.pem` 一致 | 与基线/testkey 均不同（第三方自有密钥） |

**结论：成品内嵌哈希与自身数据不匹配，footer 记录的原图长度也与 DTBO 头不一致。** 无论公钥是谁的，`avbtool verify_image` 的哈希校验就会失败；我们软件当前外部签名镜像校验也会拒绝它。它可以作为静态逆向样本，但不是“已正确签名、可直接刷入”的参照物。其指纹属性时间戳为 `1789798847010`，基线为 `1796654480915`。

---

## 4. 修改清单（以本机活动条目 P2 为准）

### 4.1 屏幕：主面板 `AB849_P_1_A0022_dsc_cmd` 的 timing 被整体重排

作用域：`fragment@107`（成品 `106`）→ `qcom,mdss_mdp@ae00000` → 主面板节点。其余面板（包括 `AB849_P_3_*`、同代其他白名单/非白名单面板、以及 `t0evt/bigdc/smalldc` 的 timings）均未改。唯一附带改动：主面板及 `t0evt/bigdc/smalldc` 四个 P1 A0022 节点都删了空属性 `oplus,panel_backlight_check_disable`。

**原厂主面板 timings：**

| timing | cell-index | fps | clockrate (Hz) | h-sync-skew | ADFR 映射 | 备注 |
|---|---|---:|---:|---:|---|---|
| `timing@sa_fhd_60` | 0 | 60 | 1,113,600,000 (`0x42603000`) | 1 | `[60,10,1]` | 带 apollo delay/vsync 9000；命令集=60 档 |
| `timing@sa_fhd_120` | 1 | 120 | 1,113,600,000 | 0 | `[120,10,1]` | 主 120 档 |
| `timing@oa_fhd_120` | 2 | 120 | 1,113,600,000 | 2 | `[120,30]` | 带 `qsync-off-commands`（空） |

**成品主面板 timings（FDT 内顺序）：**

| timing | cell-index | fps | clockrate (Hz) | 相对基线的 clock 倍率 | h-sync-skew | ADFR 映射 | 克隆来源与命令集 |
|---|---|---:|---:|---:|---:|---|---|
| `timing@sa_fhd_175` | 4 | 175 | 1,600,000,000 (`0x5f5e1000`) | ×1.436782 | 1 | `[175,10,1]` | 克隆 `sa_fhd_120`；on/timing-switch 命令字节相同 |
| `timing@sa_fhd_165` | 3 | 165 | 1,531,200,000 (`0x5b444200`) | ×1.375 | 1 | `[165,10,1]` | 克隆 `sa_fhd_120` |
| `timing@sa_fhd_144` | 2 | 144 | 1,349,683,200 (`0x50728800`) | ×1.212 | 0 | `[144,10,1]` | 克隆 `sa_fhd_120` |
| `timing@sa_fhd_90` | 0 | 90 | 1,349,683,200 (`0x50728800`) | ×1.212 | 0 | `[90,10,1]` | **克隆 `sa_fhd_60`**（含 apollo 9000、60 档命令集） |
| `timing@sa_fhd_120` | 1 | 120 | 1,123,622,400 (`0x42f91e00`) | ×1.009 | 1 | `[120,10,1]` | 原位改 clock 与 h-sync-skew，其余原样 |

- **删除** `timing@sa_fhd_60`、`timing@oa_fhd_120`；**新增** 4 个 timing（每个 104 或 106 个属性，整棵子树克隆）。
- 新增节点只改了：`cell-index`、`panel-framerate`、`panel-clockrate`、`h-sync-skew`（90/165/175）、`adfr-min-fps-mapping-table` 首项；**宽度 1264、高度 2780、各 porch、TE width 290、14 字节 `panel-phy-timings`、display-topology/default-topology-index、全部 DSI 命令表与状态表均与克隆源逐字节相同**。新节点的属性排列顺序与克隆源不同（FDT 属性顺序无固定语义，但我们的克隆实现应主动保留原顺序）。
- 结果：该面板档位从 `60 / 120(sa) / 120(oa)` 变为 `90 / 120 / 144 / 165 / 175`；**60Hz 档与 OA 120 档消失**，cell-index 2 被 144 复用。
- 数值异常（静态）：各档 clock 不是统一比例——144 为原 120 的 ×1.212（≈×1.2×1.01），165 为 ×1.375，175 仅 ×1.4368（低于线性外推 ×1.4583）；**90Hz 直接用了与 144Hz 完全相同的 1,349,683,200Hz，是原生 120Hz 的 1.212 倍，按每 Hz 计 14.996MHz vs 120Hz 的 9.364MHz，明显偏高，疑为复制 144 的 clock 后漏改**。120 档本身也被 +0.9% 改到 1,123,622,400。成品未提供任何硬件验证证据，这些值只能作为“待实机确认的候选表”。

### 4.2 有线充电 `oplus,wired` / `oplus,comm`（基线 fragment@61）

**新增/标量：**

| 属性 | 基线 | 成品 | 含义/方向 |
|---|---|---|---|
| `oplus,wired:oplus,pdqc12v-support` | 不存在 | 空属性（存在即启用） | 新增 PD/QC 12V 支持标记 |
| `oplus_spec,pd-iclmax-ma` | 1600 | 3000 | PD 输入限流提高 |
| `oplus_spec,qc-iclmax-ma` | 1600 | 3000 | QC 输入限流提高 |
| `oplus_spec,non-standard-ibatmax-ma` | 500 | 900 | 非标充电器电池电流上限提高 |
| `oplus_spec,input-power-mw` | `2500 2500 7500 10000 15000 14400 14400` | `2500 2500 7500 10000 15000 36000 36000` | 后两档 14.4W→36W |
| `oplus_spec,cool_down_pdqc_vol_mv` | `9000 9000 9000` | `12000 12000 12000` | PD/QC 温控降档电压提高 |
| `oplus_spec,cool_down_pdqc_curr_ma` | `1200 1600 1600` | `1600 2500 3000` | 温控降档电流提高 |
| `oplus_spec,cool_down_vooc_curr_ma` | `1200 1500 2000 2500 3000 3000` | 同前 5 项，末项 3000→**5600** | VOOC 温控末档大幅提高 |
| `oplus_spec,vbus_ov_thr_mv` | `11000 11000` | `13000 13000` | 总线过压阈值提高 |
| `oplus_spec,vbus_uv_thr_mv` | `4300 4300` | `4530 4530` | 总线欠压阈值提高 |
| `oplus_spec,vooc_strategy_data` | `… 440 2200 2 1` | `… 530 2200 2 1` | 一档温度边界 44℃→53℃ |
| `oplus_spec,full-pre-ffc-mv` | 4495 | 4565 | 预恒压/FFC 电压提高 |
| `oplus_spec,ffc-temp-thr` | `120 210 350 440` | `120 210 350 530` | FFC 温度上限 44→53℃ |
| `oplus_spec,wired-ffc-fv-cutoff-mv` | `4550 4525 4490 4520 4505 4475` | `4570 4555 4545 4550 4535 4530` | FFC 截止电压整体上调 |
| `oplus_spec,volt_of_fast_drop_soc_1` | 2900 | 2700 | 快速压降起点下调（P1/P5 基线无此项则新增 2700） |
| `oplus_spec,vbat_uv_thr_mv` | 3000 | **2800** | 关机/欠压阈值 −200mV |
| `oplus_spec,vbat_charging_uv_thr_mv` | 2900 | **2700** | 充电欠压阈值 −200mV |
| `oplus_spec,chg_shutdown_max_mv` | 3000 | **2800** | 关机上限 −200mV |
| `oplus,reserve_chg_soc` | 3 | **0** | 取消充电预留 SOC |
| `oplus,hidden_soc_percent` | 20 | **0** | 隐藏电量比例清零 |

**`oplus,comm` 截止电压去掉末段降额：**

| 属性（9 个 u32） | 基线 | 成品 |
|---|---|---|
| `oplus_spec,fv-mv` | `4510×6, 4485, 4130, 4130` | `4510×9` |
| `oplus_spec,sw-fv-mv` | `4460×6, 4435, 4080, 4080` | `4460×9` |
| `oplus_spec,sw-over-fv-mv` | `4520×6, 4495, 4140, 4140` | `4520×9` |

**充电电流表（`oplus,wired`）——成品改成“全档拉满到 3000mA”，但有一张表被改坏了：**

- `oplus_spec,led_on-fccmax-ma`：`0 273 1364 1760 1760 1760 1760 500 0` → `0 273 3000 3000 3000 3000 3000 3000 0`。
- `oplus_spec,fccmax-ma-lv`：仍为 63 个 u32（252 B，7 行×9 cell）。后段峰值从 1364/1650/1760/1667 全部拉到 3000；低温低档 300→900，其余低档 800/1100 保持。成品 7 行：
  `0 273 1100×6 0 / 0 273 900×6 0 / 0 273 800×6 0 / 0 273 1100×6 0 / 0 273 1650×6 0 / 0 273 3000×6 0 / 0 273 3000×6 0`。
- **`oplus_spec,fccmax-ma-hv`：基线 252 B（63 u32），成品 248 B（62 u32）——6 个条目全部如此。** 前 6 行是正常 9 cell，第 7 行变成 `273 3000×6 0`，**少了行首的 0**，整张表后续索引错位/末行不完整。这是成品生成工具的确定性 bug（详见 §5.2）。

### 4.3 电量计 `oplus,mms_gauge`（基线 fragment@55）

成品同时改顶层默认节点与 `silicon_p_x24` 运行时子节点，策略一致：

| 路径/属性 | 基线 | 成品（P2） |
|---|---|---|
| `oplus,mms_gauge:deep_spec,curr_max_ma` | 10900 | **15000** |
| `oplus,mms_gauge:deep_spec,curr_limit_ma` | 9100 | **14420** |
| `silicon_p_x24:deep_spec,curr_max_ma` | 10900 | **15000** |
| `silicon_p_x24:deep_spec,curr_limit_ma` | 9100 | **13700** |
| `silicon_p_x24:deep_spec,curr_limit_ratio` | `20 100 0 50 30 1 500 60 2 500 60 3`（12 项） | **`0 0 0 0`** |
| `silicon_p_x24:deep_spec,uv_thr` | 3000 mV | **2800 mV** |
| `silicon_p_x24/ddrc_strategy/*`（6 个 ratio range × 4 温度 = 24 张表） | 每张 16/20/24 项不等的多段折线 | **每张都压成单段 `[0, 2800, 2800, 0]`** |

- 顶层默认 `deep_spec,uv_thr` 仍是 3000；`silicon_p_x23` 完全没动。**成品只把运行时 x24 的深度放电阈值降到 2800mV**，这与我方此前确认“运行时电池类型为 `silicon_p_x24`”一致。
- 其它条目的 `silicon_p_x24:deep_spec,term_coeff` 被统一到 18 项模板 `3000 800 3 3050 900 5 3060 900 5 3150 1000 7 3250 1100 9 3350 1200 10`；P2 基线原本已是该值故未变。`deep_spec,ddbc_curve` 模板为 cold/cool `[500,3250,5,10000,3200,2]`、normal/warm `[500,3350,5,10000,3300,2]`；P1/P5 的顶层默认被改成该模板。P0/P3 的 x24 `term_coeff` 也被上调到模板。
- 解读：提高放电电流上限/限流值、取消限流比例分段、把动态电压策略压成 2800mV 单点，目标是让系统更少因低电压/大电流限制性能并多放一点电。**这是电池侧最激进的改动之一**；ddrc 折线被压平是否被电量计驱动正确接受、低温大电流是否安全，均需实机/长期验证。

### 4.4 VOOC 温区 `oplus,adsp-voocphy`（同一 fragment@55）

| 属性 | 基线 | 成品 |
|---|---:|---:|
| `oplus_spec,vooc_little_cold_temp` | 50 | 0 |
| `oplus_spec,vooc_cool_temp` | 120 | 0 |
| `oplus_spec,vooc_little_cool_temp` | 160 | 100 |
| `oplus_spec,vooc_little_cool_high_temp` | 210 | 150 |
| `oplus_spec,vooc_normal_low_temp` | 350 | 420 |
| `oplus_spec,vooc_normal_high_temp` | 440 | 480 |
| `oplus_spec,vooc_high_temp` | 500 | 510 |
| `oplus_spec,vooc_over_high_temp` | 510 | 530 |

冷/凉档边界被清零或下压，正常/高温档上移；配合把 FFC/UFCS/PPS 温度窗口拉到 53–56℃。

### 4.5 UFCS 快充 `oplus,ufcs_charge`（基线 fragment@64，改 80 项）

**删除：**

- 整棵 `ufcs_oplus_lcf_strategy` 与 `ufcs_third_lcf_strategy`（含各自 `strategy_temp_range_curves` 的 `t0…t5`）共 4 个节点、相关 21 个属性；同时删除根上的 `oplus,ufcs_boot_time_retry`(10)、`oplus,ufcs_iot_info_interaction_support`（空）、`oplus,cpa:oplus,protocol_wait_list`(4 1000)，以及 `silicon_p_x23` 上的 retry/iot 两个属性。即去掉低电流 LCF 策略与启动重试/物联网信息交互开关。
- `oplus,cpa:oplus,protocol_list`：`4 120 3 120 2 33 1 18 5 18` → `4 150 3 120 2 85 1 36 5 36`（协议参数上调）。

**标量（成品值）：**

| 属性 | 基线 | 成品 |
|---|---:|---:|
| `oplus,ufcs_virtual_cp:oplus,input_curr_max_ma` | 12300 | 15000 |
| `oplus,ufcs_charge:oplus,curr_max_ma` | 10900 | 14600 |
| `oplus,ufcs_strategy_normal_current` | 10900 | 14600 |
| `oplus,ufcs_over_high_or_low_current` | 3000 | 14600 |
| `oplus,ufcs_ibat_over_third` | 5400 | 14600 |
| `oplus,ufcs_ibat_over_oplus` | 12300 | 14600 |
| `oplus,ufcs_ibus_over_oplus` | 12300 | 14600 |
| `oplus,ufcs_full_cool_sw_vbat` | 4570 | 4600 |
| `oplus,ufcs_full_normal_sw_vbat` | 4570 | 4600 |
| `oplus,ufcs_full_normal_hw_vbat` | 4580 | 4600 |
| `oplus,ufcs_full_cool_sw_vbat_third` | 4500 | 4610 |
| `oplus,ufcs_full_normal_sw_vbat_third` | 4500 | 4600 |
| `oplus,ufcs_full_normal_hw_vbat_third` | 4540 | 4600 |
| `oplus,ufcs_strategy_batt_high_temp` | `400 420 430 380 400 420` | `520 540 560 500 540 560` |
| `oplus,ufcs_strategy_high_current` | `7000 4000 3000 8000 6000 4000` | `9100 7500 4000 10900 9100 7500` |
| `oplus_spec,ufcs_high_soc` | 95 | 99 |
| `oplus,ufcs_charge_strategy_soc` / 两个子策略的 `oplus,soc_range` | `0 20 35 55 75 85 95` | `… 85 99` |
| `oplus,ufcs_charge_strategy_temp` / third `temp_range` | `0 50 120 160 350 440 510` | `0 50 120 160 350 540 560` |
| third `oplus,temp_range` | `0 50 120 160 210 350 440 510` | `0 50 120 160 210 350 540 560` |
| `oplus,impedance_node/ufcs_input_impedance:default_curr_ma` | 10900 | 15000 |

**策略表重写：** `ufcs_charge_third_strategy` 与 `ufcs_charge_oplus_strategy` 下共 56 张 `strategy_temp_*` 表被改写。每项为 5 个 u32 元组（首项恒 11000，随后是电压 mV、电流 mA、终止标志、末位 0/60）。成品在正常温区大量**插入更高电压/更高电流的档位**并重排步进，例：

- `third/strategy_soc_range_min/strategy_temp_normal_low`：基线 8 个元组（最高 4000mA、电压 4430/4490/4500）→ 成品 24 个元组，电流从 10900、9100、8700…逐级降到 1000mA，电压 4560/4570mV。
- `third/…/strategy_temp_little_cool_high`：45 项（9 元组）→ 75 项（15 元组），加入 5800/5500/5000mA 档与 4560/4570mV。
- 高温/中 SOC 的 `oplus` 策略表反而在高 SOC 段增加阶梯、略降某些点（如 high/normal_low 2000/1400→1500/1300/1000），是成套重算而非简单统一封顶。
- 结构校验：所有 UFCS/PPS 策略数组长度为 20 字节整数倍，最后元组终止位均为 1，第 5 位均为 0 或 60——**这些表结构完整**。

### 4.6 PPS 快充 `oplus,pps_charge`（基线 fragment@67，改 91 项）

| 属性 | 基线 | 成品 |
|---|---:|---:|
| `oplus,curr_max_ma` / `pps_strategy_normal_current` / `pps_over_high_or_low_current` | 5000 | 6500 |
| `pps_timeout_third` / `pps_timeout_oplus` | 15582 | 17208 |
| `pps_full_cool_sw_vbat` / `pps_full_normal_sw_vbat` / `…_third` 对应项 | 4500 | 4600 |
| `pps_full_normal_hw_vbat` | 4540 | 4610 |
| `pps_full_normal_hw_vbat_third` | 4540 | 4600 |
| `pps_strategy_batt_high_temp` | `405 420 430 395 410 425` | `520 540 560 500 540 560` |
| `pps_strategy_high_current` | `5000 4000 3000 5000 5000 4000` | 全部 `6500` |
| `pps_charge_strategy_soc` / 两个子策略 `soc_range` | 末档 95 | 末档 99 |
| `pps_charge_strategy_temp` / third `temp_range` | 末两档 440 510 | 540 560 |
| `oplus` 子策略 `temp_range` | 末两档 440 510 | 540 560 |

策略表：`pps_charge_third_strategy` 与 `pps_charge_oplus_strategy` 共 72 张 `strategy_temp_*` 表被重写，结构规则同 UFCS（5 u32 元组）。基线最高电流 5000mA → 成品多档到 6500mA；大量原 4430/4490/4500mV 平台提高到 4560/4570mV，并在中高温档扩充步进数量。P1/P5 额外把 `pps_ibat_over_third/oplus` 4400→6400（本机 P2 基线/成品均为其他值，无此项变化）。

### 4.7 `oplus_chg_core` 能力表（基线 fragment@56，仅 2 项）

- `/oplus_chg_core/oplus-charger/oplus,plat_pm8550-groups:virqs`：`0 1 2 3 5 6 10 9 16 23` → 去掉末尾 `23`，10→9 项。
- `/oplus_chg_core/oplus-ufcs/oplus,ufcs_groups:functions`：25 项 `1 0 2 3 900…914 916 919 920 921 922 923` → 去掉 `919 920 921 922 923`，20 项。与删除 UFCS LCF 策略一致，属于关掉部分功能位。

### 4.8 内存管理 `oplus,mm_config`（基线 fragment@82）

成品在 `oplus,mm_config/ram-8g`、`ram-12g`、`ram-16g` 三个已有节点下各新增一个子节点：

```dts
ezreclaimd { feature-enable; };
```

原有 `oplus_bsp_frr { feature-enable; };` 保留。共 +3 节点 +3 空属性。这是纯新增的 Oplus 内存回收/精简守护进程特性开关；是否真有对应 daemon 及效果需运行时确认。

### 4.9 删除/精简：`modem_pas` 与 `reserved_memory`

- **删除基线 `fragment@43`（target `modem_pas`）**：原 overlay 仅一项 `memory-region = <0x42 0xffffffff 0xffffffff 0xffffffff 0x43>`，引用 `mpss_region@8ba00000` 与 `dsm_partition_2_region@89300000` 两个 phandle。成品整段移除，后续 fragment 编号整体 −1。
- **`reserved_memory` overlay 由 13 属性/5 节点裁到 6 属性/2 节点**：保留 `botloader_mem@0x81CE4000`（0x10000=64KiB，`bootloader_log_mem`）与 `device_info_mem@0xA4F00000`（0x8000=32KiB，`dump_device_info_mem`）；删除
  - `dsm_partition_2_region@89300000`：`status="disabled"`、`no-map`、size `0xa80000`=10.5MiB；
  - `mpss_region@8ba00000`：`no-map`、size `0xe400000`=**228MiB**。
  `__symbols__` 同步少了 `dsm_partition_2_mem`、`mpss_mem` 两项（807→805）。这看起来像“释放预留内存/内存扩容”类改法；但 mpss_region 通常是 modem 固件共享内存，删除是否安全高度依赖基座 DTB/固件，属高风险、未验证。

### 4.10 传感器反馈 `sensor_fb`（基线 fragment@78）

仅删除 `/sensor_fb:enable-trace-sensor-err = <1>` 一项，即关闭传感器错误 trace；无其它传感器配置改动。低影响调试项。

### 4.11 明确没有改的东西

- **温控 trips 一个都没改**：thermal_zones 各 fragment 的原始差异全部是 phandle 重编号；`ThermalEditor` 视角下成品=原厂。
- **风驰 `oplus,hmbird` 没有新增或修改**：基线 c17 的 `fragment@15`（&soc）本来就含 `oplus,hmbird`；成品只重编号了 phandle。所谓“风驰成品”不是这包带来的差异。
- 未改 CPU/GPU OPP、频率/电压表、调度器 sched_ext 参数、触控采样、相机、音频、USB、NFC 等；那些 fragment 的原始变化均被 phandle 归一化消掉。
- 显示只改主 AB849 P1 A0022 的 timings；其他面板与其变体仅去掉一个 backlight check disable 标志。

---

## 5. 成品自身的确定性缺陷与高风险点

| 级别 | 发现 | 证据 |
|---|---|---|
| 确定性错误 | **AVB 不自洽**：footer originalImageSize 7,349,010 ≠ DTBO total 7,474,870；descriptor image_size 同样 7,349,010；实测 salted SHA-256 与 digest 不符；vbmeta offset 未 4096 对齐 | §3；独立解析 `analysis/finished-dtbo/avb.mjs` |
| 确定性错误 | **`oplus_spec,fccmax-ma-hv` 少 1 个 u32（63→62，252→248B）**，末行缺行首 0，全部 6 条目一致；同表 lv 仍 63 | §4.2；`audit-wired.mjs`、`fcc-rows.mjs` |
| 高度可疑 | **90Hz 使用与 144Hz 相同的 clock 1,349,683,200Hz**，为原生 120 的 1.212 倍，非统一比例；165/175 clock 也非同一线性公式 | §4.1 |
| 高风险 | 充电策略把温度窗口拉到 54/56℃（原 44/51℃），full voltage 拉到 4.60–4.61V；UFCS/PPS 表在 4560/4570mV 下电流最高 10900/6500mA；VOOC 温控末档 3000→5600mA；`vbus_ov_thr` 11→13V | §4.2/4.4/4.5/4.6 |
| 高风险 | `hidden_soc_percent` 20→0、`reserve_chg_soc` 3→0、关机阈值降到 2800mV、x24 ddrc 折线全部压成 2800mV 单点、放电限流 9100→13700/14420mA、max 10900→15000mA | §4.2/4.3 |
| 高风险未验证 | 删除 `mpss_region` 228MiB `no-map` 预留及 `modem_pas` memory-region；可能影响 modem/内核内存布局 | §4.9 |
| 待确认 | `ezreclaimd` 开关是否有用户态 daemon 支持；`panel_backlight_check_disable` 被移除后是否反而启用背光检查/改善黑屏；删除 60Hz 与 OA 档后系统是否仍提供最低档/是否触发 DDIC 兼容问题 | §4.8/4.1 |

以上均为静态/离线证据；成品未在分析过程中刷入或运行，**不声称任何一项已真机生效**。

---

## 6. 对我方软件的借鉴与功能建议

当前软件能力（`docs/implementation-status.md`、`Patches.kt`、`Engine.buildPlan`、`DisplayEditor.kt`、`AppUi.kt`）：风驰插入、温控 ±10℃、关机阈值 2600–3400mV 双向、充电电流只降（1000–8000 上限）、充电电压只降（降幅 0–300mV）、屏幕 144Hz 实验（原地改所有 fps=120 timing）、运行时 profile 补齐/刷新、AVB 按工作区脚本重签。

### P0：先修正/优化现有调优（成品直接提供反例或更好范式）

1. **重做 `DisplayEditor`：从“原地超频”改为“完整 timing 克隆注入”**
   - 成品证明可行范式是保留原生 120 档，新增独立 `timing@…` 子节点并给唯一 `cell-index`，连全部 DSI 命令表、PHY timing、porch 一起克隆，只改 fps/clock/skew/ADFR。我方现行 `overclock()` 把 `timing@sa_fhd_120` 与 `timing@oa_fhd_120` 都原地改成 144、clock ×1.2、ADFR 首项改值；这既没有独立 cell-index，也会动到带 qsync 的 OA 档。建议：
     - 只选主 timing（如 `timing@sa_fhd_120`）作模板；不要动 OA 120；原生 120 保留作回退。
     - 新节点深拷贝模板，命名 `timing@sa_fhd_<target>`；分配未占用 `cell-index`；写 `panel-framerate=target`、`panel-clockrate=<validated>`、`adfr-min-fps-mapping-table` 首项=target；skew/apollo 属性按 profile 表决定（高帧沿用 sa120 的 skew0 或成品 165/175 的 skew1；90 若要做得基于 sa_fhd_60 模板并保留 apollo 9000）。
     - **属性顺序/命令表字节原样保留**，只替换 4–5 个属性值；对克隆结果做哈希断言：非目标属性集合与值逐字节等于模板。
     - **幂等**：若目标 `timing@…` 已存在或已有 fps=target 的非原生 timing，返回“已存在”而不是再叠一层。成品本身已有 `timing@sa_fhd_144`；我方现行代码若导入它再点 144，会把 120 档也改成 144，出现两个 144 档。
     - **多档实验**：144/165/175 可先做隐藏实验档或需显式解锁的“实验室”列表，按面板+固件白名单逐档开启；**不要照抄成品 90Hz 的 clock**，也不要默认删 60Hz/OA。先只做 144 clone 与真机验收，再评估 165/175。每个 profile 的 clock 值应来自实机验证或面板/DDIC 规格，而非单一比例。
     - UI 改动预览展示 timing 名、cell-index、fps、clock、skew、ADFR 原→新，并显示“原生 120 保留/未改动”。

2. **电池/电量计改动按“运行时 profile + 默认值”精确作用域**
   - 成品对 `deep_spec,uv_thr` 只改 `silicon_p_x24`，顶层默认仍 3000、`silicon_p_x23` 不动；对 `curr_max_ma/curr_limit_ma` 则顶层默认与 x24 子节点都改。我方 `PowerEditor.setShutdownVoltage` 目前遍历全树，把顶层、x23、x24 的 `deep_spec,uv_thr` 都改了；虽运行时 x24 已覆盖，但会污染未使用配置并让“恢复原厂”语义变复杂。建议改为：
     - 以 `device.batteryType`（本机 `silicon_p_x24`）为运行时目标；仅对该 profile 的 `deep_spec,uv_thr` 生效；无运行时 profile 时才回退默认；保留 `oplus,comm` 三项系统阈值联动。
     - 把 `curr_max_ma/curr_limit_ma/curr_limit_ratio/ddrc_strategy/term_coeff/ddbc_curve` 建模为 gauge 模块字段，归属集合加入 `ensureProfiles` 的 refresh/restore 逻辑，切回原厂时从同镜像其它条目或基线模板恢复。

3. **数组表布局守卫（所有电流/电压/策略表通用）**
   - 保留现有 `capChargeCurrent/capChargeVoltage` 的“只改值不改长度”原则；新增任何 raise/boost 操作也必须逐 cell 原位改、长度不变。
   - 加入已知布局校验，写入前拒绝并报告：`fccmax-ma-lv/hv` 必须 252B/63 u32/7×9；`led_on-fccmax-ma` 9 u32；`input-power-mw` 7 u32；`fv/sw-fv/sw-over-fv` 9 u32；UFCS/PPS 策略表长度必须是 20B 整数倍、末元组终止位=1、第5位∈{0,60}、每档电流/电压在合理范围。成品的 `fccmax-ma-hv` 正是反例：我们如果做 raise 功能，不能按“遇到 >cap 就替换”顺手截断数组。
   - 同时校验 `vf` 行首结构（每行首项0、次项273等）与电压单调/上限，发现异常拒绝应用整组。

4. **充电基线/恢复逻辑支持“高于原厂”的值**
   - 当前 `Engine.chargeBaseline` 只把 `curMa<origMa`/`curMv<origMv` 识别为已限幅；若用户拿成品或已增强镜像当输入，raised 值会被误判为“不限/原厂”。新增增强模块后应把基线建模成相对原厂的 delta（可正可负），记录 factory 模板来源与 profile 版本；关闭增强必须能把被抬高的 fcc/fv/UFCS/PPS 表恢复为原厂模板（不能只清 cap）。

5. **AVB 校验诊断增强 + 允许“仅分析不刷入”**
   - 外部镜像选择时，在调用 avbtool 前先做廉价结构检查并给出人话原因：footer magic、`footer.originalImageSize == DTBO header.total_size`、`vbmetaOffset % 4096`、descriptor `image_size` 与 footer 一致、`SHA256(salt‖image[0..image_size)) == digest`、公钥是否工作区 testkey。成品会立刻被标为“哈希/原图长度不自洽，签名无效”，而不是只显示 avbtool 失败。
   - 可增加只读“导入分析”模式：即使 AVB 无效也允许解析 FDT、展示条目与字段（不进入刷入候选）。这正好服务“研究第三方成品”的场景，同时不降低刷入门禁。我们自己的导出仍严格走 `AvbSigner`/`dtbo_flash.sh`。

### P1：值得新增的调优功能

6. **“快充增强 / 充电解限”实验模块（高影响，默认关闭，分级预设）**
   - 数据模型：把成品揭示的旋钮分成三层：
     - **有线直充层**：`oplus,pdqc12v-support` 存在标记、pd/qc iclmax、non-standard ibatmax、input-power、cool_down_*、vbus ov/uv、fcc 三张表、vooc_strategy_data、ffc temp/fv cutoff、full-pre-ffc、fv/sw-fv/sw-over-fv 降额项。
     - **协议策略层**：UFCS/PPS 的顶层电流上限、full voltage、strategy_high_current、batt_high_temp、SOC/temp 范围、以及 56+72 张策略表。
     - **电池/SOC 层**：`vbat_uv*`、`chg_shutdown_max`、`fast_drop_soc`、`reserve_chg_soc`、`hidden_soc_percent`、mms_gauge deep_spec。
   - 建议不要暴露上百个散装滑杆，而是“原厂 / 均衡 / 成品同款（激进）”三档预设 + 高级只读明细。第一版可只做**低耦合的有线标量**（iclmax、input-power、cool_down、fv/fv-cutoff、ffc temp、hidden/reserve SOC）与**电流表 raise**；UFCS/PPS 表生成器第二版再做。每项改动仍生成 `Change` 明细。
   - 成品数值里应剔除/单独标注不可靠项：`fccmax-ma-hv` 用正确 63 cell 行结构重算（不要复制62项）；90Hz不属此模块；UFCS/PPS 温度上限 56℃、fv 4.61V、hidden SOC清零、reserve 0 等应作为“激进档”并明确显示其超出原厂包络，不应混进默认或推荐档。可提供“仅恢复原厂降额/满充电压”等较温和子选项（如只把 fv/sw-fv/sw-over-fv 末段拉回标称、FFC cutoff 提高），让用户逐步验证。
   - 我方的 `CURRENT_CAP_PROPS/VOLTAGE_CAP_PROPS` 集合已覆盖不少字段，但 raise 需要补 `input-power-mw`、`pd-iclmax-ma`、`qc-iclmax-ma`、`non-standard-ibatmax-ma`、`cool_down_*`、`vbus_*`、`full-pre-ffc-mv`、`ffc-temp-thr`、`reserve_chg_soc`、`hidden_soc_percent`、`volt_of_fast_drop_soc_1` 等；并处理与现有“上限/降幅”滑杆的优先级（建议互斥模式：安全限幅 vs 充电增强，不可同时叠加）。

7. **电量计/放电调校模块（高级，先只读后写入）**
   - 先增加只读卡片：显示当前运行时电池 profile（如 `silicon_p_x24`）、`deep_spec,curr_max_ma/curr_limit_ma/curr_limit_ratio/uv_thr`、`term_coeff`、ddrc 表摘要、默认节点与运行时节点差异。现有 UI 只显示运行时截止电压，信息不足。
   - 可开放 `curr_max_ma`、`curr_limit_ma` 的目标值（成品 15000/13700mA）与 `uv_thr` 联动关机阈值；把 `curr_limit_ratio` 清零/`ddrc_strategy` 压平做成单独“固定放电曲线”专家开关并默认关闭；对 x23/默认/x24 的写入范围按第2条。
   - 验收必须读运行时 sysfs（如 `/sys/class/oplus_chg/battery/...` 与第三方加加电池显示的 `vbat_uv`/电池类型）确认，不以镜像回读代替生效。

8. **内存管理：`ezreclaimd` 开关 + 预留内存只读查看**
   - 低复杂度新增 `MemoryEditor`：在 `oplus,mm_config` 下找到 `ram-8g/12g/16g`（只处理存在的），缺 `ezreclaimd` 则插入子节点并设 `feature-enable` 空属性；已有则幂等跳过。作为“内存回收增强”开关加入调优页；生效验证需查对应 daemon/属性或至少说明仅静态启用。它不涉及删除任何东西，是成品里最适合产品化的小功能。
   - 预留内存部分先做**只读检查**：列出目标 overlay 的 reserved-memory 节点、`reg` 大小、`no-map`、status，提示“成品会删除 mpss_region 228MiB 等”。不建议把删除 mpss_region/整段 modem_pas 做成普通一键开关；若将来做，只能作为独立专家模块并要求可恢复 boot 验证。
   - `sensor_fb.enable-trace-sensor-err` 关闭可作为“调试日志精简”极小选项，价值低，可不进主界面。

9. **调优配置模板与语义 diff 工具化**
   - 成品是同代 6 个变体的成套模板，说明“按项目/hw/电池 profile 分档的 preset”有需求。可把本次逆向得到的字段/目标值整理为带指纹的 profile JSON（只对匹配的 model/project-id/hw-id/panel/batteryType 生效），界面显示命中的指纹；不匹配时只读不写。这样将来别的固件版本/面板不会误套。
   - 本次 `analysis/finished-dtbo/` 的对齐+phandle归一化语义 diff 脚本可移植为桌面/工程侧工具：任意两版 DTBO 对比时先对齐 fragment/剔除 phandle 噪声，只输出真实字段变化。也可作为软件“参考镜像对比”只读页的后端算法。成品条目顺序 0↔3 对调、删一个 fragment 导致编号整体移位，正好证明按名字/序号硬编码不可靠，必须按 `project-id/hw-id`、`__fixups__` 角色与节点语义定位（我方现有 Hmbird/Display/Compatibility 已是语义定位，保持并补测试）。

### P2：暂不建议优先做

- 删除 `modem_pas`、释放 `mpss_region`/`dsm_partition_2_region`：风险/收益未知，且成品 AVB 不可信，先仅作为分析结论展示。
- 移除 `oplus,panel_backlight_check_disable`：可能只是第三方顺手清理或修某个背光检测问题，无运行证据，不单独做开关。
- `oplus_chg_core` 删 virq/functions：与删 LCF 策略耦合，若做 UFCS 激进档再一并研究；不要单独开放。

---

## 7. 建议落地顺序与验收点

1. **先做无风险的结构能力**：数组布局守卫、AVB 诊断、只读 gauge/预留内存信息、克隆 timing 的算法重写（先只生成计划与导出，不刷）。
2. **显示 144 clone 真机验证**：保留原 120 的基础上新增 `timing@sa_fhd_144`；验证点：FDT 引用自洽、命令表哈希等于模板、原生 120 未变、系统设置/第三方刷新率检测是否出现144且实际切换后帧率/触控/亮度/AOD/重启正常；确认后再谈165/175，90不采用成品 clock。若导入成品作为输入，必须识别已有额外 timing 并禁止叠加。
3. **充电增强分档**：先实现只读对比与“温和档”（恢复满充/FFC降额等），再逐步放开电流表 raise 与 UFCS/PPS 表生成；每步用字节级回归证明数组长度/行结构不变、非目标条目哈希不变、关闭后恢复原厂模板字节。
4. **ezreclaimd** 可并行做，改动面最小（+3节点+3空属性），验证运行时对应服务/属性。
5. **所有调优产物**继续走现有 `AvbSigner` 按 `references/dtbo_flash.sh` 重签并回读验证；成品自身不可作为“已正确签名”的测试基准，只能作为 FDT 内容参考样本。

---

## 8. 复现脚本（只读）

位于 `analysis/finished-dtbo/`：

| 脚本 | 作用 |
|---|---|
| `fdt.mjs` | FDT v17 解析、DTBO 头/AVB footer 读取、值格式化 |
| `match.mjs` / `structure.mjs` | 条目加载、`__fixups__/__symbols__` 解析、fragment→target 映射 |
| `aligned-diff.mjs` | 按 target+子节点签名 LCS 对齐 overlay fragment，原始 diff |
| `semantic-diff.mjs` / `view.mjs` | 归一化 phandle 重编号，输出语义改动与明细；`semantic-diff.json` 为机器可读结果 |
| `display.mjs` / `timing-recipe.mjs` | 面板 timing 数值表与“新 timing 相对克隆源改了哪些属性”的精确配方 |
| `avb.mjs` / `keycmp.mjs` | AVB footer/vbmeta/descriptor 解析、salted hash 实测、公钥对比 |
| `audit-wired.mjs` / `fcc-rows.mjs` | 充电表长度/行结构审计（发现 hv 表 62 vs 63） |
| `validate-refs.mjs` | `__symbols__/__fixups__/__local_fixups__` 悬空引用检查 |
| `all-summary.mjs` / `dump-mm.mjs` / `dump-removed.mjs` | 六条目汇总、mm_config 与删除节点证据 |

运行环境：Node.js v22（仅内置模块，无第三方依赖）。原始镜像未做任何修改；本报告所有产物均在 `analysis/finished-dtbo/` 与 `docs/` 下。

## 9. 已落地的现有功能优化（2026-12-24）

按用户要求“不新增功能，只根据成品优化现有实现”，已实施并回归：

1. `DisplayEditor`：AB849 的 144Hz 实验档由原地改写改为克隆 `timing@sa_fhd_120` 新增独立 `timing@sa_fhd_144`（clock ×1.212、唯一 cell-index、保留命令/PHY/属性顺序、原生档不动、已有 144 档幂等不叠加）；AA613 保持原逻辑。
2. `PowerEditor.setShutdownVoltage` + `Engine.buildPlan`：传入运行时电池类型，系统阈值只写默认节点与运行时 profile，`deep_spec,uv_thr` 只写运行时 `silicon_p_x24`，不再污染 x23 与 gauge 默认值。
3. 关机阈值范围收紧为 **2800–3060 mV**，核心、状态层、UI 滑杆与文案统一。
4. `PowerEditor.invalidChargeTables` + `capChargeCurrent`：9-cell 行表布局守卫；成品的 62-cell `fccmax-ma-hv` 被报告并保持原样，其余合法表仍可限流。

以上仅改现有风驰/温控/关机阈值/充电限幅/144Hz 实验中的相关实现，未新增充电增强、电量计旋钮、ezreclaimd、AVB UI 等功能。共 39 项单测通过，release APK 已重建到 `dist/DTBOToolbox-0.1.0-release.apk`（27,823,004 字节，SHA-256 `87C5C7433EB04BA86A2324361BBCB6BC0352D07B7087FC0D3D9C9B200163EA83`）；未刷入真机。
