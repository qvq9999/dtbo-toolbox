package dev.dtbo.toolbox

import android.Manifest
import android.app.Activity
import android.graphics.BitmapFactory
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.dtbo.core.Change
import dev.dtbo.core.FastChargeConfig
import dev.dtbo.core.FastChargeEditor
import dev.dtbo.core.Lineage
import dev.dtbo.core.TuningProfiles
import dev.dtbo.core.PowerEditor
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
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
import io.github.suqi8.coui.kmp.basic.TextField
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
internal const val GITEE_REPO_URL = "https://gitee.com/qvq9999/dtbo-toolbox"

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
    LaunchedEffect(tab) { if (tab == 2) state.refreshCloudStatusOnce() }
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
        1 -> when {
            state.image == null -> "尚未载入镜像"
            state.planning -> "条目 #${state.selectedEntry} · 正在更新预览…"
            state.planError != null -> "条目 #${state.selectedEntry} · 预览生成失败"
            else -> "条目 #${state.selectedEntry} · 待写入 ${state.changes.size} 项"
        }
        2 -> "com.oplus.cosa · 项目号 ${state.cloudSelectedPrjname}"
        3 -> "当前槽 ${state.currentSlotLetter.uppercase()} · 刷写与备份"
        else -> "保存位置 · 刷入 · 关于"
    }
    COUITheme(controller = controller) {
        Box(Modifier.fillMaxSize()) {
            val colors = COUITheme.colorScheme
            val scrollBehavior = COUIScrollBehavior()
            val navBackdrop = rememberLayerBackdrop()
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
                    val pagerState = rememberPagerState(initialPage = tab, pageCount = { pages.size })
                    LaunchedEffect(state.selectedTab) {
                        if (pagerState.currentPage != state.selectedTab) pagerState.animateScrollToPage(state.selectedTab)
                    }
                    LaunchedEffect(pagerState) {
                        snapshotFlow { pagerState.settledPage }.collect { page ->
                            if (page != state.selectedTab) state.selectedTab = page
                        }
                    }
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize().padding(padding).layerBackdrop(navBackdrop)
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        pageSpacing = 0.dp,
                        beyondViewportPageCount = 0,
                        userScrollEnabled = true,
                    ) { page ->
                        val pageScroll = state.scrollStateFor(page)
                        Column(
                            modifier = Modifier.fillMaxSize().background(colors.backgroundWithCard).verticalScroll(pageScroll).padding(horizontal = 14.dp),
                        ) {
                            when (page) {
                                0 -> OverviewPage(state, onPick = { picker.launch(arrayOf("*/*")) })
                                1 -> ModifyPage(state)
                                2 -> CloudPage(state)
                                3 -> FlashPage(state, onPickFlash = { flashPicker.launch(arrayOf("application/octet-stream", "*/*")) })
                                else -> SettingsPage(state, onPickFolder = { folderPicker.launch(null) })
                            }
                            Spacer(Modifier.height(122.dp))
                        }
                    }
                    LiquidNavBar(
                        pages = pages, selected = tab, onSelect = { state.selectedTab = it }, backdrop = navBackdrop,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
            UpdateDialog(state)
            ChangelogDialog(state)
            DisplayModeDialog(state)
            RefreshTestDialog(state)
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

/** Compact equal-width choice chip for dense selection rows (lineage / entry index). */
@Composable
private fun CompactChoiceChip(
    text: String, selected: Boolean, enabled: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val cs = COUITheme.colorScheme
    Box(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) cs.primary else cs.primary.copy(alpha = 0.10f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = COUITheme.textStyles.bodyXS.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) cs.onPrimary else cs.primary,
            maxLines = 1,
        )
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
private fun DiscreteLevelSlider(
    id: Any, label: String, value: Int, levelCount: Int, enabled: Boolean,
    valueText: (Int) -> String, onCommit: (Int) -> Unit,
) {
    key(id) {
        var draft by remember(value) { mutableStateOf<Int?>(null) }
        val shown = draft ?: value
        val maxLevel = levelCount - 1
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelPrimary, modifier = Modifier.weight(1f))
            Text(valueText(shown), style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.Medium), color = COUITheme.colorScheme.primary)
        }
        Slider(
            value = shown.toFloat(),
            onValueChange = { draft = it.roundToInt().coerceIn(0, maxLevel) },
            onValueChangeFinished = {
                draft?.let { final -> if (final != value) onCommit(final) }
                draft = null
            },
            valueRange = 0f..maxLevel.toFloat(),
            steps = levelCount - 2,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Group-level slider with the same four stops as the individual sliders. When members differ
 * it shows "混合" at the factory stop until the user picks a level, which syncs the whole group.
 */
@Composable
private fun GroupLevelSlider(groupId: String, common: Int?, enabled: Boolean, onCommit: (Int) -> Unit) {
    val cs = COUITheme.colorScheme
    val maxLevel = FastChargeEditor.MAX_LEVEL
    var draft by remember(groupId, common) { mutableStateOf<Int?>(null) }
    val shown = draft ?: (common ?: 0)
    val text = draft?.let { FastChargeEditor.levelLabel(it) }
        ?: common?.let { FastChargeEditor.levelLabel(it) }
        ?: "混合"
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("整组同步", style = COUITheme.textStyles.bodyM, color = cs.labelPrimary)
        Text(text, style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.Medium), color = if (draft == null && common == null) AccentAmber else cs.primary)
    }
    Slider(
        value = shown.toFloat(),
        onValueChange = { draft = it.roundToInt().coerceIn(0, maxLevel) },
        onValueChangeFinished = {
            draft?.let { final -> onCommit(final) }
            draft = null
        },
        valueRange = 0f..maxLevel.toFloat(),
        steps = FastChargeEditor.LEVEL_COUNT - 2,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun FastChargeGroupSection(state: AppState, group: FastChargeEditor.FastChargeGroup, fc: FastChargeConfig) {
    val cs = COUITheme.colorScheme
    var expanded by remember(group.id) { mutableStateOf(false) }
    val common = FastChargeEditor.commonLevel(group, fc.values)
    val enabled = !state.busy && state.fastChargeSupported
    Column(
        Modifier.fillMaxWidth().padding(top = 2.dp).clip(RoundedCornerShape(14.dp))
            .background(if (expanded) cs.primary.copy(alpha = 0.05f) else Color.Transparent),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = enabled) { expanded = !expanded }.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                group.title,
                style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold),
                color = cs.labelPrimary, modifier = Modifier.weight(1f), maxLines = 1,
            )
            Spacer(Modifier.width(8.dp))
            Pill("${group.controlIds.size} 项 · ${common?.let { FastChargeEditor.levelLabel(it) } ?: "混合"}", if (common != null) cs.primary else AccentAmber)
            Spacer(Modifier.width(8.dp))
            Text(if (expanded) "−" else "+", style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.Medium), color = cs.primary)
        }
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) {
                Text(group.hint, style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary)
                GroupLevelSlider(group.id, common, enabled, onCommit = { state.setFastChargeGroupLevel(group.id, it) })
                Text(
                    "单项微调",
                    style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.Medium),
                    color = cs.labelSecondary,
                    modifier = Modifier.padding(top = 10.dp),
                )
                for (id in group.controlIds) {
                    val c = FastChargeEditor.control(id, state.fastChargeDataset) ?: continue
                    DiscreteLevelSlider(
                        id = c.id, label = c.label,
                        value = fc.values[c.id] ?: 0, levelCount = FastChargeEditor.LEVEL_COUNT,
                        enabled = enabled,
                        valueText = { lv -> FastChargeEditor.controlValueText(c, lv) },
                        onCommit = { lv -> state.setFastChargeLevel(c.id, lv) },
                    )
                }
            }
        }
    }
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
    Spacer(Modifier.height(9.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        ActionTile(
            icon = COUIIcons.ScreenCapture, title = "显示模式", subtitle = "刷新率 · 分辨率", tint = AccentSky,
            modifier = Modifier.weight(1f), enabled = !state.busy,
            onClick = { state.openDisplayModeDialog() },
        )
        ActionTile(
            icon = COUIIcons.Refresh, title = "刷新率测试", subtitle = "当前实测 FPS", tint = AccentAmber,
            modifier = Modifier.weight(1f), enabled = !state.busy,
            onClick = { state.openRefreshTestDialog() },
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
                    val a = img.assessment
                    BasicComponent(
                        title = "底包识别",
                        summary = if (a != null) "${a.lineage.label} · ${a.sourceLabel}" else "未识别",
                        startAction = { IconBubble(COUIIcons.Layers, cs.primary, 32.dp) },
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
    if (c.property.startsWith("level:")) {
        val id = c.property.removePrefix("level:")
        return TuningProfiles.findControlLabel(id) ?: "快充档位"
    }
    if (c.property.startsWith("struct:")) {
        val id = c.property.removePrefix("struct:")
        return TuningProfiles.findToggleLabel(id) ?: "配套结构项"
    }
    if (c.property.startsWith("restore:")) {
        val id = c.property.removePrefix("restore:")
        return "恢复 " + (TuningProfiles.findToggleLabel(id) ?: "配套结构项")
    }
    return when {
        c.module == "风驰" -> "风驰类型节点"
        c.property == "oplus_spec,vbat_uv_thr_mv" -> "欠压 / 关机阈值"
        c.property == "oplus_spec,vbat_charging_uv_thr_mv" -> "充电欠压阈值"
        c.property == "oplus,chg_shutdown_max_mv" -> "关机上限电压"
        c.property == "deep_spec,uv_thr" -> "深度放电保护阈值"
        c.module == "屏幕超频" && c.property == "cell-index" -> "档位索引"
        c.property == "product_timing_set" -> "扩展时序档位"
        c.property == "default_timing_set" -> "恢复原厂时序"
        c.module == "屏幕超频" && c.property == "oplus,panel_backlight_check_disable" -> "背光检查开关"
        c.module == "快充" -> FastChargeEditor.friendlyProperty(c.property)
        c.module == "屏幕超频" -> when {
            c.property.endsWith("framerate") -> "最高刷新率"
            c.property.endsWith("clockrate") -> "面板像素时钟"
            c.property.contains("mapping-table") -> "ADFR 最高帧率"
            else -> c.property
        }
        else -> c.property
    }
}

private data class TargetSwitch(val label: String, val select: () -> Unit)

@Composable
private fun ConfirmTargetSwitch(target: TargetSwitch, enabled: Boolean, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(Modifier.fillMaxWidth(), cornerRadius = 20.dp, insideMargin = PaddingValues(18.dp)) {
            Text(
                "切换到${target.label}？",
                style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold),
                color = COUITheme.colorScheme.labelPrimary,
            )
            Text(
                "切换后将重新读取镜像设置，并重置本次编辑。",
                style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("取消", Modifier.weight(1f), style = "soft", onClick = onDismiss)
                ActionButton("重置并切换", Modifier.weight(1f), enabled = enabled, style = "danger") {
                    onDismiss()
                    target.select()
                }
            }
        }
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
    val assessment = state.imageAssessment
    val isAuto = state.lineageOverride == null
    val committedHz = state.refreshTargetHz
    val committedText = if (committedHz in 121..175) committedHz.toString() else ""
    val refreshInput = remember(img.sha256, state.selectedEntry, state.activeLineage, committedHz) {
        mutableStateOf(TextFieldValue(committedText, TextRange(committedText.length)))
    }
    var customField by refreshInput
    var customFieldDirty by remember(img.sha256, state.selectedEntry, state.activeLineage, committedHz) { mutableStateOf(false) }
    var pendingSwitch by remember(img.sha256, state.selectedEntry, state.activeLineage) { mutableStateOf<TargetSwitch?>(null) }
    fun requestSwitch(label: String, select: () -> Unit) {
        if (state.hasPendingEdits || customField.text != committedText) {
            pendingSwitch = TargetSwitch(label, select)
        } else {
            select()
        }
    }
    fun selectLineage(lineage: Lineage?) {
        if (lineage == state.lineageOverride) return
        val effective = lineage ?: assessment?.lineage ?: Lineage.UNKNOWN
        val label = if (lineage == null) "自动标尺（${effective.label}）" else "${lineage.label} 标尺"
        requestSwitch(label) { state.selectLineageOverride(lineage) }
    }
    pendingSwitch?.let { target ->
        ConfirmTargetSwitch(target, enabled = !state.busy && !state.planning, onDismiss = { pendingSwitch = null })
    }
    val syncNote = if (state.syncSiblingEntries) " · 同步 #${state.siblingEntryCandidates.joinToString("#")}" else ""
    FeatureCard(
        title = "自动识别目标", subtitle = "${state.autoTargetReason} → #${state.selectedEntry}$syncNote", icon = COUIIcons.Ok, tint = cs.primary,
        trailing = { Pill(if (isAuto) "自动" else "手动", cs.primary) },
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            val tag = if (assessment?.hasJzmodTag == true) " · 第三方标记" else ""
            val warn = if (assessment?.warnings?.isNotEmpty() == true) " · ⚠ 特征混杂" else ""
            Text(
                "底包 ${state.activeLineage.label}$tag$warn",
                style = COUITheme.textStyles.bodyXS, color = if (warn.isEmpty()) cs.labelSecondary else AccentAmber,
                modifier = Modifier.weight(1f), maxLines = 1,
            )
            if (state.siblingEntryCandidates.isNotEmpty()) {
                Text("同步", style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary)
                Switch(
                    checked = state.syncSiblingEntries,
                    onCheckedChange = { state.updateSyncSiblingEntries(it) },
                    enabled = !state.busy && !state.planning,
                    modifier = Modifier.height(28.dp),
                )
            }
        }
        Text(summary, style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace), color = cs.labelSecondary, modifier = Modifier.padding(top = 2.dp), maxLines = 1)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("标尺", style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary)
            CompactChoiceChip("自动", isAuto, !state.busy && !state.planning, Modifier.weight(1f)) { selectLineage(null) }
            CompactChoiceChip("c16", state.activeLineage == Lineage.SUN_C16_16_10_500 && !isAuto, !state.busy && !state.planning, Modifier.weight(1f)) { selectLineage(Lineage.SUN_C16_16_10_500) }
            CompactChoiceChip("c17", state.activeLineage == Lineage.SUN_C17_300 && !isAuto, !state.busy && !state.planning, Modifier.weight(1f)) { selectLineage(Lineage.SUN_C17_300) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("条目", style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary)
            for (i in img.image.entries.indices) {
                CompactChoiceChip("#$i", state.selectedEntry == i, !state.busy && !state.planning, Modifier.weight(1f)) {
                    if (state.selectedEntry != i) requestSwitch("条目 #$i") { state.selectEntry(i) }
                }
            }
        }
    }

    Spacer(Modifier.height(8.dp))

    // HMBird sits directly under the target card as a regular tuning item.
    val scan = state.hmbirdScan
    val hmbirdReady = scan?.targetFragments?.isNotEmpty() == true || scan?.alreadyPresent == true
    FeatureCard(
        title = "风驰 HMBird",
        subtitle = when {
            scan == null -> "未扫描"
            scan.alreadyPresent -> "镜像已内置风驰节点（只读，无需重复插入）"
            scan.targetFragments.isNotEmpty() -> "${scan.targetFragments.joinToString()} · HMBIRD_OGKI"
            else -> "未找到兼容锚点"
        },
        icon = COUIIcons.Layers, tint = AccentViolet,
        trailing = {
            Switch(checked = state.hmbirdOn || scan?.alreadyPresent == true, onCheckedChange = { state.setHmbird(it) }, enabled = !state.busy && !state.planning && scan?.alreadyPresent != true && hmbirdReady)
        },
    ) {}

    Spacer(Modifier.height(8.dp))
    val shownVbatUv = state.thresholds.firstOrNull { it.name == "oplus_spec,vbat_uv_thr_mv" }?.value?.toInt() ?: state.device.runtimeVbatUvMv
    val shutdownLowEnd = PowerEditor.PRODUCT_TARGET_MV
    val shutdownBase = state.shutdownBaseMv
    val shutdownCeiling = shutdownUiCeilingMv(shutdownBase)
    FeatureCard(title = "关机阈值", subtitle = "基线 ${shutdownBase} mV · 可调 ${shutdownLowEnd}–${shutdownCeiling} mV · 镜像阈值 ${shownVbatUv ?: "-"} mV", icon = COUIIcons.Lock, tint = cs.primary) {
        DiscreteLevelSlider(
            id = "shutdown", label = "关机阈值",
            value = shutdownSliderLevel(state.shutdownTarget, shutdownBase, state.shutdownIsTouched),
            levelCount = FastChargeEditor.LEVEL_COUNT,
            enabled = !state.busy,
            valueText = { lv -> "${shutdownTargetForSliderLevel(lv, shutdownBase)} mV" },
            onCommit = { lv -> state.updateShutdownTarget(shutdownTargetForSliderLevel(lv, shutdownBase)) },
        )
        if (state.device.batteryType != null || state.device.runtimeVbatUvMv != null) {
            Text(
                "运行时电池：${state.device.batteryType ?: "-"} · 实际截止 ${state.device.runtimeVbatUvMv?.let { "$it mV" } ?: "-"}；同步默认节点与运行时电池阈值。",
                style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }

    Spacer(Modifier.height(8.dp))
    var fastTab by remember { mutableStateOf("wired") }
    val fc = state.fastChargeConfig
    val ds = state.fastChargeDataset
    val fcDeltaCount = state.fastChargeUserDeltaCount
    var confirmFactoryFast by remember(state.image?.sha256, state.selectedEntry, state.activeLineage) { mutableStateOf(false) }
    FeatureCard(
        title = "快充自定义",
        subtitle = when {
            !state.fastChargeSupported && state.activeProfile == null -> "未确认系统版本标尺，快充已锁定（可在上方手动选择）"
            !state.fastChargeSupported -> "未识别到当前版本 Profile 的快充布局"
            fcDeltaCount == 0 -> "镜像状态：${state.imageAssessment?.sourceLabel ?: "已载入"} · 滑块/开关显示镜像当前位置"
            else -> "本次相对镜像原稿调整了 $fcDeltaCount 项 · 点按分组修改"
        },
        icon = COUIIcons.Lock, tint = cs.primary,
        trailing = { Pill(if (fcDeltaCount > 0) "$fcDeltaCount 项改动" else "无改动", if (fcDeltaCount > 0) cs.primary else cs.labelSecondary) },
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((id, label) in FastChargeEditor.tabs) {
                ActionButton(
                    label, modifier = Modifier.weight(1f), enabled = !state.busy,
                    style = if (fastTab == id) "primary" else "soft", onClick = { fastTab = id },
                )
            }
        }
        for (group in ds.groups.filter { it.tab == fastTab }) {
            key(group.id) { FastChargeGroupSection(state, group, fc) }
        }
        val tabToggles = ds.toggles.filter { it.tab == fastTab }
        if (tabToggles.isNotEmpty()) {
            Text(
                "配套结构开关（仅列当前版本适用的项）",
                style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.Medium),
                color = cs.labelSecondary,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        for (t in tabToggles) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t.label, style = COUITheme.textStyles.bodyM, color = cs.labelPrimary, modifier = Modifier.weight(1f))
                Switch(
                    checked = fc.toggles[t.id] == true,
                    onCheckedChange = { state.setFastChargeToggle(t.id, it) },
                    enabled = !state.busy && state.fastChargeSupported,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        ActionButton(
            "撤销本次快充改动（回到镜像原稿）",
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy && fcDeltaCount > 0,
            style = "soft",
            onClick = { confirmFactoryFast = false; state.resetFastCharge() },
        )
        Spacer(Modifier.height(6.dp))
        ActionButton(
            if (confirmFactoryFast) "再次点击确认写回官方原厂快充" else "还原官方原厂快充",
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy && state.fastChargeSupported,
            style = "soft",
            onClick = {
                if (!confirmFactoryFast) confirmFactoryFast = true
                else { confirmFactoryFast = false; state.restoreOfficialFactoryFastCharge() }
            },
        )
        if (confirmFactoryFast) {
            Text("确认后会把当前 Profile（${state.activeLineage.label}）的官方原厂值写回快充项；改动预览确认无误后再导出。", style = COUITheme.textStyles.bodyXS, color = AccentAmber, modifier = Modifier.padding(top = 4.dp))
        }
    }

    Spacer(Modifier.height(8.dp))
    val rs = state.refreshSupport
    val canOc = rs.found && rs.has120 && rs.whitelisted
    FeatureCard(
        title = "屏幕超频", subtitle = when {
            !rs.found -> "未识别到活动面板节点"
            !rs.whitelisted -> "仅适配 AB849 P1 A0022（当前面板未匹配）"
            state.refreshTargetHz == 0 -> "AB849 P1 A0022 · 120Hz 默认，可选 144/165/175 或自定义 121–175"
            else -> "AB849 P1 A0022 · 已选 ${state.refreshTargetHz}Hz 扩展档位"
        },
        icon = COUIIcons.ScreenCapture, tint = AccentSky,
        trailing = { Pill(if (state.refreshTargetHz == 0) "默认" else "${state.refreshTargetHz}Hz", if (state.refreshTargetHz == 0) cs.labelSecondary else AccentAmber) },
    ) {
        var invalidSubmit by remember { mutableStateOf(false) }
        val customVal = customField.text.toIntOrNull()
        val customValid = customVal != null && customVal in 121..175
        fun commitCustom(showError: Boolean): Boolean {
            val v = customVal
            return if (v != null && v in 121..175) {
                if (v != state.refreshTargetHz) state.updateRefreshTarget(v)
                invalidSubmit = false
                customFieldDirty = false
                true
            } else {
                invalidSubmit = showError
                false
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (hz in listOf(0, 144, 165, 175)) {
                ActionButton(
                    if (hz == 0) "默认" else "${hz}Hz", modifier = Modifier.weight(1f), enabled = !state.busy && canOc,
                    style = if (state.refreshTargetHz == hz) "primary" else "soft",
                    onClick = {
                        val next = if (state.refreshTargetHz == hz && hz != 0) 0 else hz
                        state.updateRefreshTarget(next)
                        customField = TextFieldValue(if (next in 121..175) next.toString() else "")
                        customFieldDirty = false
                        invalidSubmit = false
                    },
                )
            }
        }
        if (canOc) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = customField,
                    onValueChange = { raw ->
                        val digits = raw.text.filter { it.isDigit() }.take(3)
                        val pos = raw.text.take(raw.selection.start.coerceIn(0, raw.text.length)).count { it.isDigit() }.coerceIn(0, digits.length)
                        customField = TextFieldValue(digits, selection = TextRange(pos))
                        customFieldDirty = true
                        invalidSubmit = false
                    },
                    modifier = Modifier.weight(1f).onFocusChanged { f ->
                        if (!f.isFocused && customFieldDirty) commitCustom(false)
                    },
                    label = "自定义 121–175 Hz",
                    singleLine = true,
                    minHeight = 40.dp,
                    isError = invalidSubmit && !customValid,
                    enabled = !state.busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commitCustom(true) }),
                )
                Spacer(Modifier.width(8.dp))
                ActionButton("应用", enabled = !state.busy && customValid, style = "soft", onClick = { commitCustom(true) })
            }
        } else {
            Text(
                "屏幕超频仅适配面板 AB849 P1 A0022。",
                style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }

    SectionHeader(
        "改动预览",
        when {
            state.planning -> "正在更新…"
            state.plan != null -> "${state.changes.size} 项"
            else -> null
        },
    )
    FeatureCard(
        title = "待写入设置", icon = COUIIcons.Edit, tint = cs.primary,
        trailing = {
            Pill(
                if (state.planning) "更新中…" else "${state.changes.size} 项",
                if (state.planning) AccentAmber else if (state.changes.isEmpty()) cs.labelSecondary else cs.primary,
            )
        },
    ) {
        if (state.planning) {
            Text(
                if (state.changes.isEmpty()) "正在计算修改结果…" else "正在更新修改结果，下面暂时保留上一份预览。",
                style = COUITheme.textStyles.bodyXS, color = AccentAmber,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        state.planError?.let { Text(it, style = COUITheme.textStyles.bodyS, color = cs.error) }
        // Grouping depends only on the change list; cache it so unrelated recompositions
        // (slider drags, planning flag flips) do not regroup every change on every frame.
        val grouped = remember(state.changes) {
            state.changes.groupBy { Triple(it.module, friendlyName(it), it.oldValue to it.newValue) }.entries.toList()
        }
        grouped.forEachIndexed { i, entry ->
            val module = entry.key.first
            val label = entry.key.second
            val oldValue = entry.key.third.first
            val newValue = entry.key.third.second
            val count = entry.value.size
            val tagColor = when (module) {
                "风驰" -> AccentViolet
                "关机阈值" -> cs.primary
                "快充" -> cs.primary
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
        state.exportMessage?.let {
            Text(
                it,
                style = COUITheme.textStyles.bodyS,
                color = if (state.exportMessageIsError || it.startsWith("导出失败")) cs.error else cs.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

// ---- Cloud ----------------------------------------------------------------------------------

private val CloudGood = Color(0xFF6EE7B7)
private val CloudWarn = Color(0xFFFBBF24)

@Composable
private fun CloudPresetChip(preset: CloudModelInfo, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = COUITheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) cs.primary.copy(alpha = if (cs.isDark) 0.22f else 0.10f) else cs.cardBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(preset.name, style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold), color = cs.labelPrimary, modifier = Modifier.weight(1f), maxLines = 1)
            if (selected) Icon(COUIIcons.Ok, contentDescription = "已选", tint = cs.primary, modifier = Modifier.size(16.dp))
        }
        Text("${preset.code} · ${preset.note}", style = COUITheme.textStyles.bodyXS, color = if (selected) cs.primary else cs.labelSecondary, maxLines = 1)
    }
}

private fun cloudTargetStateNote(state: String): String? = when (state) {
    "RELOADING" -> "热重载中"
    "FAILED" -> "上次热重载失败"
    else -> null
}

@Composable
private fun CloudPage(state: AppState) {
    val cs = COUITheme.colorScheme
    val service = state.cloudService
    val probe = state.cloudProbe
    val targets: List<CloudTargetInfo>? = service?.runningTargets?.let { service.cloudTargets }
    val summary = summarizeCloud(probe, targets)
    val hook = probe?.hookStatus ?: CloudHookStatus.UNKNOWN
    val cacheCode = probe?.cacheCode
    val hookCode = probe?.activeHookCode
    val frameworkActive = targets?.isNotEmpty() == true
    val hookLoaded = if (targets != null) frameworkActive else hook == CloudHookStatus.ACTIVE

    val lsposedLine = when {
        service != null -> buildString {
            append(service.frameworkName.ifBlank { "LSPosed" })
            if (service.frameworkVersion.isNotBlank()) append(' ').append(service.frameworkVersion)
            append(" · API ").append(service.apiVersion)
            append(" · 作用域").append(if (service.hasCloudScope) "已勾选" else "未勾选")
        }
        !state.cloudServiceChecked -> "LSPosed 检测中…"
        else -> "LSPosed 未连接"
    }
    val hookLine = when {
        hook == CloudHookStatus.FAILED -> "Hook 加载失败" + (probe?.heartbeat?.error?.let { "：$it" } ?: "")
        targets != null && targets.isNotEmpty() -> {
            val notes = targets.mapNotNull { cloudTargetStateNote(it.state) }.distinct()
            "Hook 已加载 · PID ${targets.joinToString(" / ") { it.pid.toString() }}" +
                if (notes.isEmpty()) "" else " · ${notes.joinToString(" / ")}"
        }
        targets != null -> if (probe != null && probe.processes.isNotEmpty()) "Hook 未加载（云控进程运行中）" else "Hook 未加载"
        hook == CloudHookStatus.ACTIVE -> "Hook 已加载 · ${probe?.heartbeat?.hookCount ?: 0} 个方法"
        hook == CloudHookStatus.NOT_RUNNING -> "Hook 曾加载 · 云控进程未运行"
        hook == CloudHookStatus.NOT_LOADED ->
            if (probe != null && probe.processes.isNotEmpty()) "Hook 未加载（云控进程运行中）" else "Hook 未加载（本次开机）"
        else -> probe?.error ?: if (state.cloudStatusBusy) "Hook 检测中…" else "Hook 无法检测"
    }
    val hint: String? = when {
        probe != null && !probe.rootAvailable -> "未取得 root：无法读取云控缓存、Hook 心跳与云控进程信息。"
        !state.cloudServiceChecked -> null
        service == null ->
            if (probe?.lspdInstalled == false)
                "未检测到 LSPosed（/data/adb/lspd）；请在 LSPosed 中启用本模块并勾选 com.oplus.cosa 作用域。"
            else "LSPosed 未连接：请在 LSPosed 中启用本模块并勾选 com.oplus.cosa 作用域。"
        !service.hasCloudScope -> "LSPosed 已连接，但未勾选 com.oplus.cosa 作用域；勾选后重启云控应用。"
        probe == null -> null
        probe.error != null -> probe.error
        hook == CloudHookStatus.FAILED -> "Hook 加载失败：查看 LSPosed 日志确认具体异常，重启云控应用后可重试。"
        !hookLoaded ->
            if (probe.processes.isNotEmpty()) "云控进程正在运行但 Hook 未加载：点下方「一键应用并重置云控」会自动停止云控应用并重写配置。"
            else "作用域已勾选；打开云控应用后 Hook 会自动加载。"
        targets?.any { it.state == "FAILED" } == true -> "云控进程上次热重载失败；重启云控应用后生效。"
        cacheCode != null && hookCode != null && cacheCode != hookCode -> "云控缓存与 Hook 返回值不一致；点下方按钮重置后同步。"
        else -> null
    }

    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(CloudStart, CloudMid, CloudEnd)))) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 52.dp, y = (-54).dp).size(154.dp).background(Color.White.copy(alpha = 0.07f), CircleShape))
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).background(Color.White.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(COUIIcons.CloudFill, null, tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("云控机型伪装", style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1)
                }
                Spacer(Modifier.width(6.dp))
                HeroPill(
                    when {
                        service != null && service.hasCloudScope -> "LSPosed 已连接"
                        service != null -> "LSPosed 未生效"
                        !state.cloudServiceChecked -> "LSPosed 检测中"
                        else -> "LSPosed 未连接"
                    },
                    dot = when {
                        service != null && service.hasCloudScope -> CloudGood
                        service != null -> CloudWarn
                        else -> Color.White.copy(alpha = 0.55f)
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("云控当前机型", style = COUITheme.textStyles.bodyS, color = Color.White.copy(alpha = 0.72f))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(summary.code ?: "未检测到", style = COUITheme.textStyles.headlineL, color = Color.White)
                if (summary.code != null) {
                    val preset = CloudModels.preset(summary.code)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        preset?.let { "${it.name} · ${it.note}" } ?: "非预设代码",
                        style = COUITheme.textStyles.bodyS, color = Color.White.copy(alpha = 0.82f),
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
            }
            Text(summary.detail, style = COUITheme.textStyles.bodyXS, color = Color.White.copy(alpha = 0.82f), modifier = Modifier.padding(top = 3.dp))
            Spacer(Modifier.height(8.dp))
            Text(lsposedLine, style = COUITheme.textStyles.bodyXS, color = Color.White.copy(alpha = 0.86f))
            Text(hookLine, style = COUITheme.textStyles.bodyXS, color = Color.White.copy(alpha = 0.86f), modifier = Modifier.padding(top = 2.dp))
            if (hint != null) {
                Text(hint, style = COUITheme.textStyles.bodyXS, color = Color(0xFFFDE68A), modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    HeroPill("真实 ${state.device.prjname}")
                    HeroPill("com.oplus.cosa")
                }
                Text(
                    if (state.cloudStatusBusy) "检测中…" else "刷新",
                    style = COUITheme.textStyles.bodyXS,
                    color = if (state.cloudStatusBusy) Color.White.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !state.cloudStatusBusy) { state.refreshCloudStatus(force = true) }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }
    }

    SectionHeader("伪装机型", "选中后应用")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CloudModels.presets.chunked(2).forEach { rowPresets ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowPresets.forEach { preset ->
                    CloudPresetChip(
                        preset = preset,
                        selected = state.cloudSelectedPrjname == preset.code,
                        modifier = Modifier.weight(1f),
                        onClick = { state.selectFakePrjname(preset.code) },
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    ActionButton(
        text = "一键应用并重置云控",
        modifier = Modifier.fillMaxWidth(), enabled = !state.busy && CloudCode.isValid(state.cloudSelectedPrjname),
        style = "primary", onClick = { state.applyCloudReset() },
    )
    Text("写入 LSPosed 配置 → 清空 com.oplus.cosa 数据并写入机型代码 ${state.cloudSelectedPrjname} → 打开云控应用后生效", style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
    state.cloudMessage?.let {
        val err = it.contains("失败") || it.contains("未连接") || it.contains("未写入") || it.contains("不可用") || it.contains("未安装")
        Text(it, style = COUITheme.textStyles.bodyS, color = if (err) cs.error else cs.primary, modifier = Modifier.padding(top = 6.dp))
    }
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
                color = if (state.exportMessageIsError || it.startsWith("导出失败")) cs.error else cs.primary,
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
    val ready = !state.planning && state.plan != null
    val ext = state.externalFlash
    val pendingReboot = state.flashSucceeded
    val confirming = if (ext != null) state.externalConfirm else state.flashConfirm
    val statusLabel = when {
        pendingReboot -> "已完成"
        state.busy || state.planning -> "处理中"
        confirming -> "待确认"
        ext == null && !ready -> "未选择镜像"
        gate != null -> "不可刷入"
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
        state.changes.isEmpty() -> "刷入当前镜像"
        else -> "重签并保存镜像"
    }
    val primaryDanger = !pendingReboot && confirming
    val primaryEnabled = if (pendingReboot) !state.busy else !state.busy && !state.planning && gate == null && (ext != null || ready)
    val targetText = activeSlot?.let { "当前槽 ${it.uppercase()} · dtbo_$it" } ?: "当前槽位未识别"
    val sourceText = when {
        ext != null -> "外部镜像 · ${ext.name}"
        ready && state.changes.isNotEmpty() -> "当前修改结果 · ${state.changes.size} 项改动"
        ready -> "当前镜像原样 · ${state.image?.raw?.size ?: 0} 字节"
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
            FlashInfoRow("校验", "DTBO 结构通过 · ${ext.entries} 条目")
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
            if (ext != null) {
                ActionButton(
                    "改用当前镜像", modifier = Modifier.weight(1f),
                    enabled = !state.busy && !state.planning && !pendingReboot,
                    style = "soft", onClick = { state.clearExternalFlash() },
                )
                ActionButton(
                    "更换外部镜像", modifier = Modifier.weight(1f),
                    enabled = !state.busy && !state.planning && !pendingReboot,
                    style = "tonal", onClick = onPickFlash,
                )
            } else {
                ActionButton(
                    "选择 dtbo.img", modifier = Modifier.weight(1f),
                    enabled = !state.busy && !state.planning && !pendingReboot,
                    style = "tonal", onClick = onPickFlash,
                )
            }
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
private fun SettingsLinksRow(label: String, links: List<Pair<String, String>>) {
    val cs = COUITheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = COUITheme.textStyles.bodyS, color = cs.labelSecondary, modifier = Modifier.width(76.dp))
        Spacer(Modifier.width(8.dp))
        val context = LocalContext.current
        links.forEachIndexed { index, (name, url) ->
            if (index > 0) Text("  ·  ", style = COUITheme.textStyles.bodyS, color = cs.labelSecondary)
            Text(
                name, style = COUITheme.textStyles.bodyS, color = cs.primary,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable { openUrl(context, url) },
            )
        }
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
        subtitle = "项目信息 · 更新 · 开源仓库",
        icon = COUIIcons.Info, tint = AccentViolet,
    ) {
        SettingsInfoRow("项目", "DTBO 工具箱")
        SettingsInfoRow("版本", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        SettingsInfoRow("适配机型", "真我 GT7 Pro（RMX5010）")
        SettingsLinksRow("开源仓库", listOf("GitHub" to GITHUB_REPO_URL, "Gitee" to GITEE_REPO_URL))
        val updateButtonLabel = when (val us = state.updateState) {
            UpdateUiState.Idle -> "检查更新"
            UpdateUiState.Checking -> "正在检查更新…"
            is UpdateUiState.UpToDate -> "已是最新版本"
            is UpdateUiState.Available -> "发现新版本 ${us.release.versionName}"
            is UpdateUiState.Error -> "检查失败，点击重试"
        }
        Spacer(Modifier.height(10.dp))
        ActionButton("更新日志", modifier = Modifier.fillMaxWidth(), style = "soft", onClick = { state.openChangelog() })
        Spacer(Modifier.height(6.dp))
        ActionButton(
            updateButtonLabel, modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy && state.updateState !is UpdateUiState.Checking,
            style = if (state.updateState is UpdateUiState.Available) "primary" else "soft",
            onClick = { state.checkUpdate(force = true) },
        )
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

@Suppress("DEPRECATION")
private fun requestInstall(context: Context, uri: Uri) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
        }
        return
    }
    val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(intent) }
}

private fun formatUpdateSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes > 0 -> "${bytes / 1024} KB"
    else -> "大小未知"
}

private data class UpdateDialogPayload(
    val release: UpdateChecker.ReleaseInfo?,
    val error: String?,
    val upToDate: Boolean,
)

@Composable
private fun UpdateDialog(state: AppState) {
    val cs = COUITheme.colorScheme
    val context = LocalContext.current
    val available = state.updateState as? UpdateUiState.Available
    val error = (state.updateState as? UpdateUiState.Error)?.takeIf { state.updateMessage != null }
    val upToDate = (state.updateState as? UpdateUiState.UpToDate)?.takeIf { it.manual }
    val visible = !state.changelogVisible && (available != null || error != null || upToDate != null)
    val current = if (visible) UpdateDialogPayload(available?.release, error?.message, upToDate != null) else null
    var cached by remember { mutableStateOf<UpdateDialogPayload?>(null) }
    LaunchedEffect(visible, current?.release?.tag, current?.error, current?.upToDate) {
        if (current != null) cached = current
    }
    val payload = current ?: cached
    BackHandler(enabled = visible) { }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140)),
        modifier = Modifier.fillMaxSize(),
    ) {
        val data = payload ?: return@AnimatedVisibility
        val release = data.release
        val title = when {
            release != null -> "发现新版本 ${release.versionName}"
            data.error != null -> "检查更新失败"
            else -> "已是最新版本"
        }
        val subtitle = release?.let { "来源 ${it.source} · ${it.tag} · ${formatUpdateSize(it.sizeBytes)}" }
            ?: if (data.upToDate) "当前版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" else ""
        val scale by animateFloatAsState(
            targetValue = if (visible) 1f else 0.94f,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "updateDialogScale",
        )
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.42f))
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } },
            )
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                cornerRadius = 24.dp, insideMargin = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(if (release != null) COUIIcons.Refresh else COUIIcons.Info, if (release != null) cs.primary else AccentViolet)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), color = cs.labelPrimary, maxLines = 2)
                        if (subtitle.isNotBlank()) Text(subtitle, style = COUITheme.textStyles.bodyS, color = cs.labelSecondary, maxLines = 2)
                    }
                }
                Spacer(Modifier.height(14.dp))
                when {
                    release != null -> {
                        // Hide the machine-readable "versionCode: N" line from the human-facing log.
                        val notes = release.notes.trim().lines()
                            .filterNot { it.trim().matches(Regex("(?i)^versionCode\\s*[:=]?\\s*\\d+$")) }
                            .joinToString("\n").trim()
                        if (notes.isNotBlank()) {
                            Text(
                                notes,
                                style = COUITheme.textStyles.bodyS,
                                color = cs.labelPrimary,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                            )
                            Text(
                                "查看完整更新日志",
                                style = COUITheme.textStyles.bodyXS,
                                color = cs.primary,
                                textDecoration = TextDecoration.Underline,
                                modifier = Modifier.padding(top = 6.dp).clickable { state.openChangelog() },
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        val progress = state.updateProgress
                        if (progress != null) {
                            Box(Modifier.fillMaxWidth().height(6.dp).background(cs.labelSecondary.copy(alpha = 0.25f), RoundedCornerShape(3.dp))) {
                                Box(Modifier.fillMaxWidth(progress / 100f).height(6.dp).background(cs.primary, RoundedCornerShape(3.dp)))
                            }
                            Text("下载并校验中 $progress%", style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary, modifier = Modifier.padding(top = 4.dp))
                            Spacer(Modifier.height(8.dp))
                        }
                        val msg = state.updateMessage
                        if (msg != null) {
                            Text(msg, style = COUITheme.textStyles.bodyXS, color = cs.error)
                            Spacer(Modifier.height(8.dp))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val installUri = state.pendingInstallUri
                            when {
                                installUri != null -> ActionButton("立即安装", modifier = Modifier.weight(1f), style = "primary", onClick = { requestInstall(context, installUri) })
                                release.sha256 != null -> ActionButton(
                                    if (progress == null) "下载并校验" else "校验中…",
                                    modifier = Modifier.weight(1f), enabled = progress == null, style = "primary",
                                    onClick = { state.downloadUpdate(release) },
                                )
                                else -> ActionButton("前往下载", modifier = Modifier.weight(1f), style = "primary", onClick = { openUrl(context, release.releaseUrl) })
                            }
                            if (release.sha256 != null) {
                                ActionButton("浏览器", modifier = Modifier.weight(1f), style = "soft", onClick = { openUrl(context, release.releaseUrl) })
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton("忽略此版本", modifier = Modifier.weight(1f), style = "soft", onClick = { state.dismissUpdate(release.tag) })
                            ActionButton("关闭", modifier = Modifier.weight(1f), style = "soft", onClick = { state.dismissUpdateDialog() })
                        }
                    }
                    data.error != null -> {
                        Text(data.error, style = COUITheme.textStyles.bodyS, color = cs.error, maxLines = 4)
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton("重试", modifier = Modifier.weight(1f), style = "primary", onClick = { state.checkUpdate(force = true) })
                            ActionButton("关闭", modifier = Modifier.weight(1f), style = "soft", onClick = { state.dismissUpdateDialog() })
                        }
                    }
                    else -> {
                        Text("暂无可用更新，当前已是最新版本。", style = COUITheme.textStyles.bodyS, color = cs.labelPrimary)
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton("查看发布页", modifier = Modifier.weight(1f), style = "soft", onClick = { openUrl(context, GITHUB_REPO_URL + "/releases") })
                            ActionButton("关闭", modifier = Modifier.weight(1f), style = "primary", onClick = { state.dismissUpdateDialog() })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangelogDialog(state: AppState) {
    val visible = state.changelogVisible
    val cs = COUITheme.colorScheme
    BackHandler(enabled = visible) { }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140)),
        modifier = Modifier.fillMaxSize(),
    ) {
        val scale by animateFloatAsState(
            targetValue = if (visible) 1f else 0.94f,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "changelogDialogScale",
        )
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.42f))
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } },
            )
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                cornerRadius = 14.dp, insideMargin = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(COUIIcons.Info, AccentViolet)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("更新日志", style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), color = cs.labelPrimary)
                    }
                }
                Spacer(Modifier.height(12.dp))
                val entries = Changelog.history
                Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    entries.forEachIndexed { index, rel ->
                        if (index > 0) Spacer(Modifier.height(14.dp))
                        Text("v${rel.version} (${rel.code}) · ${rel.date}", style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.SemiBold), color = cs.primary)
                        if (rel.features.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text("新功能", style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.Medium), color = cs.labelPrimary)
                            for (line in rel.features) {
                                Text("· $line", style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary, modifier = Modifier.padding(top = 3.dp))
                            }
                        }
                        if (rel.optimizations.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text("优化", style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.Medium), color = cs.labelPrimary)
                            for (line in rel.optimizations) {
                                Text("· $line", style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary, modifier = Modifier.padding(top = 3.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                ActionButton("知道了", modifier = Modifier.fillMaxWidth(), style = "primary", onClick = { state.dismissChangelog() })
            }
        }
    }
}

// ---- Runtime display mode selector + refresh-rate test --------------------------------------

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun DisplayModeDialog(state: AppState) {
    val visible = state.displayModeDialogVisible
    val cs = COUITheme.colorScheme
    BackHandler(enabled = visible) { }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140)),
        modifier = Modifier.fillMaxSize(),
    ) {
        val scale by animateFloatAsState(
            targetValue = if (visible) 1f else 0.94f,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "displayModeDialogScale",
        )
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // Scrim consumes taps: the window closes only through its explicit close button.
            Box(
                modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.42f))
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } },
            )
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                cornerRadius = 20.dp, insideMargin = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(COUIIcons.ScreenCapture, AccentSky)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("选择刷新率与分辨率", style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), color = cs.labelPrimary)
                    }
                }
                Spacer(Modifier.height(10.dp))
                val current = state.appliedDisplayOption ?: state.displayModes.firstOrNull { it.modeId == state.currentDisplayModeId }
                Text(
                    current?.let { "当前：${it.label}" } ?: "当前：未知",
                    style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.Medium), color = cs.primary,
                )
                Spacer(Modifier.height(6.dp))
                Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (state.displayModes.isEmpty()) {
                        Text("未读取到显示模式（部分设备只暴露一个固定模式）。", style = COUITheme.textStyles.bodyS, color = cs.labelSecondary)
                    }
                    state.displayModes.forEach { opt ->
                        val selected = state.appliedDisplayOption?.let { a ->
                            a.width == opt.width && a.height == opt.height && Math.abs(a.refreshRate - opt.refreshRate) < 0.5f
                        } ?: (opt.modeId == state.currentDisplayModeId)
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(if (selected) cs.primary.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable(enabled = !state.displayBusy) { state.applyDisplayMode(opt) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(opt.label, style = COUITheme.textStyles.bodyM, color = if (selected) cs.primary else cs.labelPrimary, modifier = Modifier.weight(1f))
                            if (selected) Pill("当前", cs.primary) else Text("切换", style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary)
                        }
                    }
                }
                state.displayMessage?.let { msg ->
                    val err = msg.startsWith("切换失败") || msg.startsWith("读取")
                    val warn = msg.startsWith("系统仍") || msg.startsWith("系统未") || msg.startsWith("未能确认")
                    Text(
                        msg,
                        style = COUITheme.textStyles.bodyXS,
                        color = when {
                            err -> cs.error
                            warn -> AccentAmber
                            else -> cs.primary
                        },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                ActionButton("关闭", modifier = Modifier.fillMaxWidth(), style = "primary", onClick = { state.dismissDisplayModeDialog() })
            }
        }
    }
}

private fun DrawScope.drawBladeFan(center: Offset, radius: Float, angleDeg: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(BrandTealLight.copy(alpha = 0.14f), Color.Transparent),
            center = center, radius = radius * 1.3f,
        ),
        radius = radius * 1.3f, center = center,
    )
    drawCircle(color = Color(0xFF1E293B), radius = radius, center = center)
    drawCircle(color = Color(0xFF64748B).copy(alpha = 0.6f), radius = radius, center = center, style = Stroke(width = 1.dp.toPx()))
    val bladeD = radius * 1.78f
    val topLeft = Offset(center.x - bladeD * 0.5f, center.y - bladeD * 0.5f)
    val bladeSize = androidx.compose.ui.geometry.Size(bladeD, bladeD)
    for (i in 0 until 5) {
        drawArc(
            color = if (i == 0) Color(0xFF2DD4BF) else Color(0xFF8FA8BC),
            startAngle = angleDeg - 90f + i * 72f,
            sweepAngle = 44f,
            useCenter = true,
            topLeft = topLeft,
            size = bladeSize,
        )
    }
    drawCircle(color = Color(0xFF0F172A), radius = radius * 0.34f, center = center)
    drawCircle(color = Color(0xFF94A3B8), radius = radius * 0.34f, center = center, style = Stroke(width = 1.5.dp.toPx()))
    drawCircle(color = Color(0xFF64748B), radius = radius * 0.18f, center = center)
}

@Composable
private fun RefreshTestDialog(state: AppState) {
    val visible = state.refreshTestDialogVisible
    val cs = COUITheme.colorScheme
    val view = LocalView.current
    var measuredFps by remember { mutableStateOf(0f) }
    var peakFps by remember { mutableStateOf(0f) }
    var fanAngle by remember { mutableStateOf(0f) }

    BackHandler(enabled = visible) { }
    DisposableEffect(visible) {
        val activity = view.context.findActivity()
        if (visible) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { if (visible) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        measuredFps = 0f
        peakFps = 0f
        fanAngle = 0f
        val dm = view.context.getSystemService(android.hardware.display.DisplayManager::class.java)
        val stepDeg = 3f
        val recent = ArrayDeque<Long>()
        var startNs = 0L
        var lastFrameNs = 0L
        var lastRateCheckNs = 0L
        var lastEarlyNs = 0L
        var modeHz = 0f
        var winStartNs = 0L
        var winCount = 0
        var winSumNs = 0L
        while (isActive) {
            val now = withFrameNanos { it }
            if (startNs == 0L) {
                startNs = now
                winStartNs = now
            }
            fanAngle = (fanAngle + stepDeg) % 360f

            if (lastRateCheckNs == 0L || now - lastRateCheckNs >= 500_000_000L) {
                lastRateCheckNs = now
                val hz = dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.mode?.refreshRate ?: 0f
                if (modeHz > 0f && kotlin.math.abs(hz - modeHz) > 0.5f) {
                    winStartNs = now
                    winCount = 0
                    winSumNs = 0L
                    recent.clear()
                    lastFrameNs = 0L
                }
                if (hz > 0f) modeHz = hz
            }

            if (now < startNs + 200_000_000L) {
                lastFrameNs = System.nanoTime()
                winStartNs = now
            } else {
                val execNs = System.nanoTime()
                if (lastFrameNs > 0L) {
                    val dt = execNs - lastFrameNs
                    if (dt in 1_000_000L..200_000_000L) {
                        winCount++
                        winSumNs += dt
                        recent.addLast(dt)
                        if (recent.size > 40) recent.removeFirst()
                    }
                }
                lastFrameNs = execNs
                if (now - winStartNs >= 1_000_000_000L) {
                    val w = FpsEstimator.capped(FpsEstimator.windowFps(winCount, winSumNs), modeHz)
                    if (w > peakFps) peakFps = w
                    winStartNs = now
                    winCount = 0
                    winSumNs = 0L
                }
                if (now - lastEarlyNs >= 200_000_000L && recent.size >= 8) {
                    lastEarlyNs = now
                    val live = FpsEstimator.capped(FpsEstimator.earlyFps(recent.toList()), modeHz)
                    if (live > 0f) measuredFps = live
                }
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140)),
        modifier = Modifier.fillMaxSize(),
    ) {
        val scale by animateFloatAsState(
            targetValue = if (visible) 1f else 0.94f,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "refreshTestDialogScale",
        )
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.42f))
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } },
            )
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                cornerRadius = 20.dp, insideMargin = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(COUIIcons.Refresh, AccentSky)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("刷新率测试", style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.SemiBold), color = cs.labelPrimary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (measuredFps > 0f) String.format(java.util.Locale.US, "%.1f Hz", measuredFps) else "-- Hz",
                            style = COUITheme.textStyles.headlineL.copy(fontWeight = FontWeight.Bold),
                            color = cs.primary,
                        )
                        if (peakFps > 0f) {
                            Text(
                                "峰值 ${String.format(java.util.Locale.US, "%.1f", peakFps)}",
                                style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().height(248.dp).clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF0A1B2C), Color(0xFF103544), Color(0xFF0D2836)))),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawRoundRect(
                            color = cs.primary.copy(alpha = 0.45f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()),
                            style = Stroke(width = 1.dp.toPx()),
                        )
                        drawBladeFan(
                            center = Offset(size.width * 0.5f, size.height * 0.5f),
                            radius = size.height * 0.40f,
                            angleDeg = fanAngle,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                val current = state.displayModes.firstOrNull { it.modeId == state.currentDisplayModeId }
                Text(
                    current?.let { "当前显示模式：${it.width}×${it.height}@${formatRefreshRate(it.refreshRate)}" } ?: "当前显示模式：未知",
                    style = COUITheme.textStyles.bodyS, color = cs.labelSecondary,
                    modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                ActionButton("关闭", modifier = Modifier.fillMaxWidth(), style = "primary", onClick = { state.dismissRefreshTestDialog() })
            }
        }
    }
}
