package dev.dtbo.toolbox

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.dtbo.core.Change
import dev.dtbo.core.PowerEditor
import kotlinx.coroutines.flow.collect
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.Slider
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Backup
import io.github.suqi8.coui.kmp.icon.extended.CloudFill
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Download
import io.github.suqi8.coui.kmp.icon.extended.Edit
import io.github.suqi8.coui.kmp.icon.extended.File
import io.github.suqi8.coui.kmp.icon.extended.Folder
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.Layers
import io.github.suqi8.coui.kmp.icon.extended.Lock
import io.github.suqi8.coui.kmp.icon.extended.Notes
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.ScreenCapture
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.SettingsFill
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.icon.extended.UploadCloud
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.theme.darkColorScheme
import io.github.suqi8.coui.kmp.theme.lightColorScheme
import kotlin.math.roundToInt

internal data class PageSpec(val label: String, val title: String, val icon: ImageVector, val selectedIcon: ImageVector)

internal const val GITHUB_REPO_URL = "https://github.com/qvq9999/dtbo-toolbox"

private val BrandTeal = Color(0xFF0E9F8A)
private val BrandTealLight = Color(0xFF2DD4BF)
private val AccentViolet = Color(0xFF7C5CFF)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentSky = Color(0xFF0EA5E9)
private val HeroStart = Color(0xFF0A1838)
private val HeroMid = Color(0xFF153E75)
private val HeroEnd = Color(0xFF0F766E)
private val CloudStart = Color(0xFF0B1739)
private val CloudMid = Color(0xFF312E81)
private val CloudEnd = Color(0xFF0E7490)

@Composable
fun AppRoot(state: AppState, initialUri: Uri? = null) {
    val tab = state.selectedTab
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) state.importUri(uri) }
    val flashPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) state.pickFlashUri(uri) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) state.selectExportLocation(uri) }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> state.onStoragePermissionResult(granted) }
    LaunchedEffect(state.storagePermissionRequest) {
        if (state.storagePermissionRequest > 0) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
    LaunchedEffect(Unit) { state.initialize(initialUri) }
    val light = remember { lightColorScheme(primary = BrandTeal, onPrimary = Color.White) }
    val dark = remember { darkColorScheme(primary = BrandTealLight, onPrimary = Color(0xFF003731)) }
    val controller = remember { ThemeController(ColorSchemeMode.System, lightColors = light, darkColors = dark) }
    val pages = listOf(
        PageSpec("总览", "设备总览", COUIIcons.Home, COUIIcons.Home),
        PageSpec("修改", "修改", COUIIcons.Tune, COUIIcons.Tune),
        PageSpec("云控", "云控", COUIIcons.CloudFill, COUIIcons.CloudFill),
        PageSpec("刷写", "刷写", COUIIcons.Backup, COUIIcons.Backup),
        PageSpec("设置", "设置", COUIIcons.Settings, COUIIcons.SettingsFill),
    )
    val subtitle = when (tab) {
        0 -> state.status
        1 -> if (state.image == null) "尚未载入镜像" else "条目 #${state.selectedEntry} · 待写入 ${state.changes.size} 项"
        2 -> "com.oplus.cosa · 项目号 ${state.fakePrjname}"
        3 -> "当前槽 ${state.currentSlotLetter.uppercase()} · 刷写与备份"
        else -> "保存位置 · 刷入 · 关于"
    }
    COUITheme(controller = controller) {
        val colors = COUITheme.colorScheme
        val scrollBehavior = COUIScrollBehavior()
        val navBackdrop = rememberLayerBackdrop()
        val pageScroll = state.scrollStateFor(tab)
        LaunchedEffect(pageScroll) {
            snapshotFlow { pageScroll.value }.collect { state.pageScrollPositions[tab] = it }
        }
        Scaffold(
            containerColor = colors.backgroundWithCard,
            topBar = {
                TopAppBar(
                    title = pages[tab].title, subtitle = subtitle, scrollBehavior = scrollBehavior, showDivider = false,
                    expandedHeight = 112.dp, largeTitleFontSize = 30.sp, largeTitleBottomMargin = 8.dp,
                    actions = {
                        IconButton(onClick = { if (tab == 0) state.refreshDevice() else state.selectedTab = 0 }) {
                            Icon(
                                imageVector = if (tab == 0) COUIIcons.Refresh else COUIIcons.Home,
                                contentDescription = if (tab == 0) "刷新" else "返回总览",
                                tint = colors.labelPrimary,
                            )
                        }
                    },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).layerBackdrop(navBackdrop)
                        .nestedScroll(scrollBehavior.nestedScrollConnection).verticalScroll(pageScroll).padding(horizontal = 14.dp),
                ) {
                    when (tab) {
                        0 -> OverviewPage(state, onPick = { picker.launch(arrayOf("*/*")) })
                        1 -> ModifyPage(state)
                        2 -> CloudPage(state)
                        3 -> FlashPage(state, onPickFlash = { flashPicker.launch(arrayOf("application/octet-stream", "*/*")) })
                        else -> SettingsPage(state, onPickFolder = { folderPicker.launch(null) })
                    }
                    Spacer(Modifier.height(122.dp))
                }
                LiquidNavBar(
                    pages = pages, selected = tab, onSelect = { state.selectedTab = it }, backdrop = navBackdrop,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

// ---- compact shared blocks ------------------------------------------------------------------

@Composable
private fun SectionHeader(title: String, trailing: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold), color = COUITheme.colorScheme.labelPrimary, modifier = Modifier.weight(1f), maxLines = 1)
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(trailing, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun IconBubble(icon: ImageVector, tint: Color, size: androidx.compose.ui.unit.Dp = 34.dp, background: Color = tint.copy(alpha = 0.12f)) {
    Box(Modifier.size(size).background(background, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(size * 0.52f), tint = tint)
    }
}

@Composable
private fun Pill(text: String, color: Color, background: Color = color.copy(alpha = 0.11f)) {
    Box(Modifier.clip(RoundedCornerShape(100.dp)).background(background).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, style = COUITheme.textStyles.bodyXS, color = color)
    }
}

@Composable
private fun HeroPill(text: String, dot: Color? = null) {
    Row(
        Modifier.clip(RoundedCornerShape(100.dp)).background(Color.White.copy(alpha = 0.15f)).padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) { Box(Modifier.size(6.dp).background(dot, CircleShape)); Spacer(Modifier.width(5.dp)) }
        Text(text, style = COUITheme.textStyles.bodyXS, color = Color.White)
    }
}

@Composable
private fun ActionButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, style: String = "primary", onClick: () -> Unit) {
    val colors = COUITheme.colorScheme
    val buttonColors = when (style) {
        "primary" -> ButtonDefaults.buttonColorsPrimary()
        "danger" -> ButtonDefaults.buttonColors(color = colors.error, contentColor = colors.onError)
        "dangerSoft" -> ButtonDefaults.buttonColors(color = colors.error.copy(alpha = 0.11f), contentColor = colors.error)
        "soft" -> ButtonDefaults.buttonColors(color = colors.primary.copy(alpha = 0.11f), contentColor = colors.primary)
        else -> ButtonDefaults.buttonColors(color = colors.secondaryButton, contentColor = colors.labelPrimary)
    }
    Button(onClick = onClick, enabled = enabled, colors = buttonColors, modifier = modifier.height(40.dp), minHeight = 40.dp, insideMargin = PaddingValues(horizontal = 14.dp, vertical = 0.dp)) {
        Text(text, style = COUITheme.textStyles.buttonS)
    }
}

@Composable
private fun FeatureCard(
    title: String, subtitle: String? = null, icon: ImageVector, tint: Color, modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = modifier.fillMaxWidth(), cornerRadius = 20.dp, insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconBubble(icon, tint)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), color = COUITheme.colorScheme.labelPrimary)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
            }
            if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
        }
        content()
    }
}

/** Compact horizontal shortcut tile. */
@Composable
private fun ActionTile(icon: ImageVector, title: String, subtitle: String, tint: Color, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Card(modifier = modifier.alpha(if (enabled) 1f else 0.42f), onClick = if (enabled) onClick else null, cornerRadius = 18.dp, insideMargin = PaddingValues(horizontal = 12.dp, vertical = 11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(icon, tint, size = 34.dp)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold), color = COUITheme.colorScheme.labelPrimary, maxLines = 1)
                Text(subtitle, style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MetricCard(value: String, label: String, tint: Color, modifier: Modifier = Modifier) {
    Card(modifier = modifier, cornerRadius = 16.dp, insideMargin = PaddingValues(horizontal = 11.dp, vertical = 9.dp)) {
        Text(value, style = COUITheme.textStyles.headlineS, color = tint)
        Text(label, style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
    }
}

@Composable
private fun EmptyStateCard(icon: ImageVector, title: String, message: String, tint: Color, action: (@Composable () -> Unit)? = null) {
    Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp, insideMargin = PaddingValues(horizontal = 16.dp, vertical = 20.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            IconBubble(icon, tint, size = 48.dp)
            Spacer(Modifier.height(10.dp))
            Text(title, style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), color = COUITheme.colorScheme.labelPrimary)
            Spacer(Modifier.height(3.dp))
            Text(message, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
            if (action != null) { Spacer(Modifier.height(10.dp)); action() }
        }
    }
}

@Composable
private fun LabelSlider(
    label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int,
    enabled: Boolean, onChange: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelPrimary, modifier = Modifier.weight(1f))
        Text(valueText, style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.Medium), color = COUITheme.colorScheme.primary)
    }
    Slider(value = value, onValueChange = { onChange(it.roundToInt()) }, valueRange = range, steps = steps, enabled = enabled, modifier = Modifier.fillMaxWidth())
}

private fun shortHash(hash: String): String = if (hash.length <= 20) hash else hash.take(10) + "…" + hash.takeLast(8)

// ---- Overview -------------------------------------------------------------------------------

@Composable
private fun OverviewPage(state: AppState, onPick: () -> Unit) {
    val d = state.device
    val cs = COUITheme.colorScheme
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(HeroStart, HeroMid, HeroEnd)))) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 58.dp, y = (-62).dp).size(168.dp).background(Color.White.copy(alpha = 0.07f), CircleShape))
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("DTBO CONSOLE", style = COUITheme.textStyles.bodyXS.copy(letterSpacing = 2.sp), color = Color.White.copy(alpha = 0.72f))
                HeroPill(if (d.rootGranted) "Root 在线" else "只读", dot = if (d.rootGranted) Color(0xFF6EE7B7) else Color(0xFFFBBF24))
            }
            Spacer(Modifier.height(12.dp))
            Text(d.model, style = COUITheme.textStyles.headlineL.copy(fontFamily = FontFamily.Default), color = Color.White)
            Spacer(Modifier.height(2.dp))
            Text(
                "${d.brand} · Android ${d.android} · ${d.platform} · 槽位 ${state.currentSlotLetter.uppercase()}",
                style = COUITheme.textStyles.bodyM, color = Color.White.copy(alpha = 0.82f),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                HeroPill("prj ${d.prjname}")
                HeroPill("验证 ${d.verifiedBootState}")
                HeroPill(if (state.image == null) "未载入" else "${state.image!!.image.entries.size} 个条目")
            }
        }
    }

    SectionHeader("快捷操作")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        ActionTile(
            icon = COUIIcons.Download, title = "读取本机", subtitle = "当前槽 dtbo", tint = cs.primary,
            modifier = Modifier.weight(1f), enabled = !state.busy && d.rootGranted && d.dtboDevice.isNotEmpty(),
            onClick = { state.readDeviceDtbo() },
        )
        ActionTile(
            icon = COUIIcons.Folder, title = "导入镜像", subtitle = "dtbo.img", tint = AccentViolet,
            modifier = Modifier.weight(1f), enabled = !state.busy, onClick = onPick,
        )
    }

    val img = state.image
    SectionHeader("当前镜像")
    if (img == null) {
        EmptyStateCard(
            icon = COUIIcons.Folder, title = "尚未载入镜像", message = "读取本机 dtbo 或导入 dtbo.img",
            tint = cs.primary,
            action = { ActionButton("重新检测", style = "soft", enabled = !state.busy, onClick = { state.refreshDevice() }) },
        )
    } else {
        Card(Modifier.fillMaxWidth(), cornerRadius = 20.dp, insideMargin = PaddingValues(vertical = 2.dp)) {
            CardListGroup {
                item {
                    BasicComponent(
                        title = "来源", summary = if (img.fromPartition) "当前槽分区" else img.sourceName,
                        startAction = { IconBubble(COUIIcons.File, AccentSky, 32.dp) },
                    )
                }
                item {
                    BasicComponent(
                        title = "结构", summary = "${img.raw.size} 字节 · ${img.image.entries.size} 条目 · page ${img.image.pageSize}",
                        startAction = { IconBubble(COUIIcons.Layers, cs.primary, 32.dp) },
                    )
                }
                item {
                    BasicComponent(
                        title = "AVB", summary = if (img.avb != null) "footer 存在 · 原镜像 ${img.avb.originalImageSize} 字节" else "未检测到 footer",
                        startAction = { IconBubble(COUIIcons.Lock, if (img.avb != null) AccentAmber else cs.labelSecondary, 32.dp) },
                    )
                }
                item(showDivider = false) {
                    BasicComponent(
                        title = "SHA-256", summary = shortHash(img.sha256),
                        startAction = { IconBubble(COUIIcons.Ok, AccentViolet, 32.dp) },
                    )
                }
            }
        }
    }
}

// ---- Tuning ---------------------------------------------------------------------------------

private fun friendlyName(c: Change): String {
    val leaf = c.path.substringAfterLast('/')
    return when {
        c.module == "风驰" -> "风驰类型节点"
        c.property == "profile override" -> "运行时电池配置 ${c.path.substringAfterLast('/')}"
        c.property == "oplus_spec,vbat_uv_thr_mv" -> "欠压 / 关机阈值"
        c.property == "oplus_spec,vbat_charging_uv_thr_mv" -> "充电欠压阈值"
        c.property == "oplus,chg_shutdown_max_mv" -> "关机上限电压"
        c.property == "deep_spec,uv_thr" -> "深度放电保护阈值"
        c.module == "屏幕超频" && c.property == "cell-index" -> "档位索引"
        c.module == "屏幕超频" -> when {
            c.property.endsWith("framerate") -> "最高刷新率"
            c.property.endsWith("clockrate") -> "面板像素时钟"
            c.property.contains("mapping-table") -> "ADFR 最高帧率"
            else -> c.property
        }
        else -> c.property
    }
}

@Composable
private fun ModifyPage(state: AppState) {
    val cs = COUITheme.colorScheme
    val img = state.image
    Spacer(Modifier.height(6.dp))
    if (img == null) {
        EmptyStateCard(icon = COUIIcons.Tune, title = "尚未载入镜像", message = "在总览读取本机 dtbo 或导入 dtbo.img", tint = cs.primary)
        return
    }
    val summary = state.entrySummaries.getOrNull(state.selectedEntry) ?: ""
    FeatureCard(
        title = "自动识别目标", subtitle = "${state.autoTargetReason} → 条目 #${state.selectedEntry}", icon = COUIIcons.Ok, tint = cs.primary,
        trailing = { Pill("已自动选中", cs.primary) },
    ) {
        Text(summary, style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace), color = cs.labelSecondary, modifier = Modifier.padding(top = 6.dp), maxLines = 2)
    }

    Spacer(Modifier.height(8.dp))

    // HMBird sits directly under the target card as a regular tuning item.
    val scan = state.hmbirdScan
    val hmbirdReady = scan?.targetFragments?.isNotEmpty() == true || scan?.alreadyPresent == true
    FeatureCard(
        title = "风驰 HMBird",
        subtitle = when {
            scan == null -> "未扫描"
            scan.alreadyPresent -> "已存在节点"
            scan.targetFragments.isNotEmpty() -> "${scan.targetFragments.joinToString()} · HMBIRD_OGKI"
            else -> "未找到兼容锚点"
        },
        icon = COUIIcons.Layers, tint = AccentViolet,
        trailing = {
            Switch(checked = state.hmbirdOn || scan?.alreadyPresent == true, onCheckedChange = { state.setHmbird(it) }, enabled = !state.busy && !state.planning && scan?.alreadyPresent != true && hmbirdReady)
        },
    ) {}

    Spacer(Modifier.height(8.dp))
    val shownVbatUv = state.device.runtimeVbatUvMv ?: state.thresholds.firstOrNull { it.name == "oplus_spec,vbat_uv_thr_mv" }?.value?.toInt()
    FeatureCard(title = "关机阈值", subtitle = "${PowerEditor.SHUTDOWN_MIN_MV}–${PowerEditor.SHUTDOWN_MAX_MV} mV 双向修改 · 运行截止 ${shownVbatUv ?: "-"} mV", icon = COUIIcons.Lock, tint = cs.primary) {
        LabelSlider("关机阈值", "${state.shutdownTarget} mV", state.shutdownTarget.toFloat(), PowerEditor.SHUTDOWN_MIN_MV.toFloat()..PowerEditor.SHUTDOWN_MAX_MV.toFloat(), 25, !state.busy) { state.updateShutdownTarget(it) }
        if (state.device.batteryType != null || state.device.runtimeVbatUvMv != null) {
            Text(
                "运行时电池：${state.device.batteryType ?: "-"} · 实际截止 ${state.device.runtimeVbatUvMv?.let { "$it mV" } ?: "-"}；刷入时按实际电池配置同步关机/充电欠压/深度放电阈值。",
                style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }

    Spacer(Modifier.height(8.dp))
    val rs = state.refreshSupport
    val canOc = rs.found && rs.has120 && rs.whitelisted
    FeatureCard(
        title = "屏幕超频", subtitle = when {
            !rs.found -> "未识别到活动面板节点"
            !rs.whitelisted -> "面板 ${rs.profiles.joinToString(" / ").ifEmpty { rs.panelName ?: "-" }} 未在实验白名单"
            rs.has120 -> "${rs.profiles.joinToString(" / ").ifEmpty { rs.panelName?.removePrefix("qcom,mdss_dsi_") ?: "-" }} · 已识别 120Hz" + if (rs.usedFallback) " · 自动匹配镜像" else ""
            else -> "无 120Hz 档位"
        },
        icon = COUIIcons.ScreenCapture, tint = AccentSky,
        trailing = { Pill(if (state.refreshTargetHz > 120) "144Hz 实验" else "原厂 120Hz", if (state.refreshTargetHz > 120) AccentAmber else cs.labelSecondary) },
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("原厂 120Hz", modifier = Modifier.weight(1f), style = if (state.refreshTargetHz == 120) "primary" else "tonal", enabled = !state.busy, onClick = { state.updateRefreshTarget(120) })
            ActionButton("超频 144Hz", modifier = Modifier.weight(1f), style = if (state.refreshTargetHz == 144) "primary" else "soft", enabled = !state.busy && canOc, onClick = { state.updateRefreshTarget(144) })
        }
        Text(
            if (canOc) "实验项：AB849 新增独立 144Hz 档位并保留原生 120Hz；旧版面板改写已识别 120Hz 档位（存在 ADFR 表时同步）；可能黑屏，请先备份。" else "已验证可调：AB849 P1 A0022、AA613 P3/P7 A0034；其它面板只读。",
            style = COUITheme.textStyles.bodyXS, color = if (state.refreshTargetHz == 144) AccentAmber else cs.labelSecondary, modifier = Modifier.padding(top = 6.dp),
        )
    }

    SectionHeader("改动预览", if (state.plan != null) "${state.changes.size} 项" else null)
    FeatureCard(
        title = "待写入设置", icon = COUIIcons.Edit, tint = cs.primary,
        trailing = { Pill("${state.changes.size} 项", if (state.changes.isEmpty()) cs.labelSecondary else cs.primary) },
    ) {
        state.planError?.let { Text(it, style = COUITheme.textStyles.bodyS, color = cs.error) }
        val grouped = state.changes.groupBy { Triple(it.module, friendlyName(it), it.oldValue to it.newValue) }.entries.toList()
        grouped.forEachIndexed { i, entry ->
            val module = entry.key.first
            val label = entry.key.second
            val oldValue = entry.key.third.first
            val newValue = entry.key.third.second
            val count = entry.value.size
            val tagColor = when (module) {
                "风驰" -> AccentViolet
                "关机阈值" -> cs.primary
                "屏幕超频" -> AccentAmber
                else -> AccentSky
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 3.dp)) { Pill(module, tagColor) }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("${i + 1}. $label" + if (count > 1) " ×$count" else "", style = COUITheme.textStyles.bodyM, color = cs.labelPrimary, maxLines = 1)
                    Text("$oldValue  →  $newValue", style = COUITheme.textStyles.bodyS, color = tagColor, maxLines = 2)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        ActionButton(
            "生成并导出修改版", modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy && !state.planning && state.plan != null && state.changes.isNotEmpty(),
            style = "primary", onClick = { state.exportPatched() },
        )
    }
}

// ---- Cloud ----------------------------------------------------------------------------------

private data class PrjPreset(val code: String, val name: String, val note: String)

private val PRESETS = listOf(
    PrjPreset("24831", "一加 15", "国行"),
    PrjPreset("24821", "一加 13T", "国行"),
    PrjPreset("24851", "一加 Ace 6", "性能"),
    PrjPreset("24875", "一加 13s", "海外"),
)

@Composable
private fun CloudPage(state: AppState) {
    val cs = COUITheme.colorScheme
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(CloudStart, CloudMid, CloudEnd)))) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 52.dp, y = (-54).dp).size(154.dp).background(Color.White.copy(alpha = 0.07f), CircleShape))
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).background(Color.White.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(COUIIcons.CloudFill, null, tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("云控机型伪装", style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                }
                HeroPill("LSPosed")
            }
            Spacer(Modifier.height(12.dp))
            Text("当前机型代码", style = COUITheme.textStyles.bodyS, color = Color.White.copy(alpha = 0.72f))
            Text(state.fakePrjname, style = COUITheme.textStyles.headlineL, color = Color.White)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HeroPill("真实 ${state.device.prjname}")
                HeroPill("com.oplus.cosa")
            }
        }
    }

    SectionHeader("伪装机型", "点选即保存")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PRESETS.chunked(2).forEach { rowPresets ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowPresets.forEach { preset ->
                    val selected = state.fakePrjname == preset.code
                    Card(
                        onClick = { state.saveFakePrjname(preset.code) }, modifier = Modifier.weight(1f), cornerRadius = 16.dp,
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                        colors = CardDefaults.defaultColors(color = if (selected) cs.primary.copy(alpha = if (cs.isDark) 0.22f else 0.10f) else cs.cardBackground),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(preset.name, style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold), color = cs.labelPrimary)
                                Text("${preset.code} · ${preset.note}", style = COUITheme.textStyles.bodyXS, color = if (selected) cs.primary else cs.labelSecondary)
                            }
                            if (selected) Icon(COUIIcons.Ok, contentDescription = "已选", tint = cs.primary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    ActionButton(
        text = "一键应用并重置云控",
        modifier = Modifier.fillMaxWidth(), enabled = !state.busy && CloudCode.isValid(state.fakePrjname),
        style = "primary", onClick = { state.applyCloudReset() },
    )
    Text("清空 com.oplus.cosa 数据 → 写入机型代码 ${state.fakePrjname} → 需要时重启云控", style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
    state.cloudMessage?.let { Text(it, style = COUITheme.textStyles.bodyS, color = cs.primary, modifier = Modifier.padding(top = 6.dp)) }
}

// ---- Flash ----------------------------------------------------------------------------------

@Composable
private fun FlashInfoRow(label: String, value: String, valueColor: Color? = null, monospace: Boolean = false) {
    val cs = COUITheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = COUITheme.textStyles.bodyS, color = cs.labelSecondary, modifier = Modifier.width(52.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            value,
            style = if (monospace) COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace) else COUITheme.textStyles.bodyS,
            color = valueColor ?: cs.labelPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun FlashPage(state: AppState, onPickFlash: () -> Unit) {
    val cs = COUITheme.colorScheme
    val img = state.image
    Spacer(Modifier.height(6.dp))
    val exportLabel = if (state.exportLocationValid) state.exportLocation.displayLabel else "${state.exportLocation.displayLabel}（需重新授权）"
    SectionHeader("导出镜像", "保存至 $exportLabel")
    if (img == null) {
        EmptyStateCard(icon = COUIIcons.Download, title = "尚无镜像", message = "先读取本机 dtbo 或导入 dtbo.img", tint = cs.primary)
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ActionTile(icon = COUIIcons.Download, title = "原版", subtitle = "${img.raw.size / 1024} KB · 原件", tint = cs.primary, modifier = Modifier.weight(1f), enabled = !state.busy, onClick = { state.exportOriginal() })
            ActionTile(
                icon = COUIIcons.UploadCloud, title = "修改版", subtitle = if (state.plan?.changes?.isEmpty() != false) "暂无改动" else "${state.changes.size} 项 · 重签",
        tint = AccentViolet, modifier = Modifier.weight(1f), enabled = !state.busy && !state.planning && state.plan != null && state.changes.isNotEmpty(), onClick = { state.exportPatched() },
            )
        }
        state.exportMessage?.let {
            Text(
                it, style = COUITheme.textStyles.bodyS,
                color = if (it.startsWith("导出失败")) cs.error else cs.primary,
                modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
            )
        }
    }
    SectionHeader("刷入 DTBO")
    val activeSlot = state.activeSlot
    val gate = when {
        !state.device.rootGranted -> "未取得 root 权限"
        !state.device.bootUnlocked -> "仅 orange + unlocked 允许刷入"
        activeSlot == null -> "无法识别当前槽位"
        else -> null
    }
    val ready = !state.planning && state.plan != null && state.changes.isNotEmpty()
    val ext = state.externalFlash
    val pendingReboot = state.flashSucceeded
    val confirming = if (ext != null) state.externalConfirm else state.flashConfirm
    val statusLabel = when {
        pendingReboot -> "已完成"
        state.busy || state.planning -> "处理中"
        gate != null -> "不可刷入"
        confirming -> "待确认"
        ext == null && !ready -> "不可刷入"
        else -> "可刷入"
    }
    val statusColor = when (statusLabel) {
        "可刷入", "已完成" -> cs.primary
        "待确认" -> AccentAmber
        "不可刷入" -> cs.error
        else -> AccentSky
    }
    val primaryLabel = when {
        pendingReboot -> "重启设备"
        state.busy -> "处理中…"
        state.planning -> "正在计算修改结果…"
        gate != null -> "当前设备不可刷入"
        ext != null -> if (state.externalConfirm) "确认写入当前槽 ${activeSlot?.uppercase() ?: "?"}" else "刷入所选镜像"
        !ready -> "暂无修改项"
        state.flashConfirm -> "确认写入当前槽 ${activeSlot?.uppercase() ?: "?"}"
        else -> "重签并保存镜像"
    }
    val primaryDanger = !pendingReboot && confirming
    val primaryEnabled = if (pendingReboot) !state.busy else !state.busy && !state.planning && gate == null && (ext != null || ready)
    val targetText = activeSlot?.let { "当前槽 ${it.uppercase()} · dtbo_$it" } ?: "当前槽位未识别"
    val sourceText = when {
        ext != null -> "外部镜像 · ${ext.name}"
        ready -> "当前修改结果 · ${state.changes.size} 项改动"
        else -> "当前修改结果 · 暂无改动"
    }
    val backupText = when {
        pendingReboot -> state.lastFlashBackupPath ?: "未保存原版镜像"
        state.backupBeforeFlash && !state.exportLocationValid -> "开启 · 保存目录需重新授权"
        state.backupBeforeFlash -> "开启 · ${state.exportLocation.displayLabel}"
        else -> "关闭 · 不保存原版镜像"
    }
    FeatureCard(
        title = "刷入 DTBO",
        icon = COUIIcons.Lock, tint = AccentAmber,
        trailing = { Pill(statusLabel, statusColor) },
    ) {
        FlashInfoRow("目标", targetText)
        FlashInfoRow("来源", sourceText)
        if (ext != null) {
            FlashInfoRow("大小", "${ext.bytes.size} 字节")
            FlashInfoRow("校验", "AVB 通过 · ${ext.info.algorithm}")
            FlashInfoRow("摘要", shortHash(ext.sha256), monospace = true)
        }
        FlashInfoRow("备份", backupText)
        if (gate != null) FlashInfoRow("状态", gate, valueColor = cs.error)
        state.flashMessage?.let {
            Text(
                it, style = COUITheme.textStyles.bodyS,
                color = if (state.flashMessageIsError) cs.error else cs.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionButton(
                "选择 dtbo.img", modifier = Modifier.weight(1f),
                enabled = !state.busy && !state.planning && !pendingReboot,
                style = "tonal", onClick = onPickFlash,
            )
            ActionButton(
                text = primaryLabel, modifier = Modifier.weight(1.35f), enabled = primaryEnabled,
                style = if (primaryDanger) "danger" else "primary",
                onClick = {
                    when {
                        pendingReboot -> state.rebootDevice()
                        ext != null -> state.flashExternal()
                        else -> state.flash()
                    }
                },
            )
        }
    }

    SectionHeader("日志")
    Card(Modifier.fillMaxWidth(), cornerRadius = 20.dp, insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        if (state.logs.isEmpty()) Text("暂无日志", style = COUITheme.textStyles.bodyS, color = cs.labelSecondary)
        state.logs.take(8).forEach { entry ->
            Text(entry.text, style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace), color = if (entry.isError) cs.error else cs.labelSecondary, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}

// ---- Settings -------------------------------------------------------------------------------

@Composable
private fun SettingsInfoRow(
    label: String,
    value: String,
    valueColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val base = Modifier.fillMaxWidth().padding(top = 8.dp)
    val rowModifier = if (onClick != null) base.clickable(onClick = onClick) else base
    Row(rowModifier, verticalAlignment = Alignment.Top) {
        Text(label, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary, modifier = Modifier.width(76.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            value, style = COUITheme.textStyles.bodyS,
            color = valueColor ?: COUITheme.colorScheme.labelPrimary,
            textDecoration = if (onClick != null) TextDecoration.Underline else null,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SettingsPage(state: AppState, onPickFolder: () -> Unit) {
    val cs = COUITheme.colorScheme
    val context = LocalContext.current
    LaunchedEffect(Unit) { state.refreshSettingsInfo() }
    Spacer(Modifier.height(6.dp))
    val loc = state.exportLocation
    val locationState = when {
        !state.exportLocationValid -> "授权已失效，请重新选择文件夹"
        loc.isDefault -> "系统 Download 文件夹"
        else -> "已授权文件夹 · 保存后回读校验"
    }
    FeatureCard(
        title = "DTBO 保存位置",
        subtitle = "原版、修改版与刷入前备份统一使用此目录",
        icon = COUIIcons.Folder, tint = cs.primary,
        trailing = { Pill(if (loc.isDefault) "默认" else "自定义", if (state.exportLocationValid) cs.primary else cs.error) },
    ) {
        Text(
            loc.displayLabel, style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.Medium),
            color = cs.labelPrimary, modifier = Modifier.padding(top = 8.dp), maxLines = 2,
        )
        Text(
            locationState, style = COUITheme.textStyles.bodyXS,
            color = if (state.exportLocationValid) cs.labelSecondary else cs.error, modifier = Modifier.padding(top = 2.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("选择文件夹", modifier = Modifier.weight(1f), enabled = !state.busy, style = "primary", onClick = onPickFolder)
            ActionButton("恢复默认", modifier = Modifier.weight(1f), enabled = !state.busy && !loc.isDefault, style = "tonal", onClick = { state.resetExportLocation() })
        }
    }

    Spacer(Modifier.height(8.dp))
    FeatureCard(
        title = "刷入前保存原版镜像",
        subtitle = "开启时写入前备份当前槽原版镜像，关闭时不自动保存",
        icon = COUIIcons.Backup, tint = AccentSky,
        trailing = {
            Switch(
                checked = state.backupBeforeFlash,
                onCheckedChange = { state.updateBackupBeforeFlash(it) },
                enabled = !state.busy,
            )
        },
    ) {}

    Spacer(Modifier.height(8.dp))
    FeatureCard(
        title = "缓存管理",
        subtitle = "${state.cacheFiles} 个文件 · ${CacheManager.formatBytes(state.cacheBytes)}",
        icon = COUIIcons.Delete, tint = AccentAmber,
    ) {
        Text(
            "清理解包/打包缓存、旧会话副本与 AVB 临时文件，保留当前会话镜像。",
            style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary, modifier = Modifier.padding(top = 6.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("清理缓存", modifier = Modifier.weight(1f), enabled = !state.busy, style = "dangerSoft", onClick = { state.clearCaches() })
        }
    }

    Spacer(Modifier.height(8.dp))
    FeatureCard(
        title = "关于",
        subtitle = "项目信息与 GitHub 仓库",
        icon = COUIIcons.Info, tint = AccentViolet,
    ) {
        SettingsInfoRow("项目", "DTBO 工具箱")
        SettingsInfoRow("GitHub", GITHUB_REPO_URL, valueColor = cs.primary, onClick = {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_REPO_URL)))
            }
        })
        SettingsInfoRow("适配机型", "真我 GT7 Pro（RMX5010）")
        SettingsInfoRow("版本", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }
}
