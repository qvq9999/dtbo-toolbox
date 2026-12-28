package dev.dtbo.toolbox

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.InfiniteProgressIndicator
import io.github.suqi8.coui.kmp.basic.RadioButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ScreenCapture
import io.github.suqi8.coui.kmp.theme.COUITheme

/** Keep the title and explicit close action reachable while the middle scrolls on short screens. */
@Composable
internal fun DisplayPanel(
    visible: Boolean,
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = COUITheme.colorScheme
    BackHandler(enabled = visible) {}
    AnimatedVisibility(
        visible = visible, modifier = Modifier.fillMaxSize(),
        enter = fadeIn(tween(180)), exit = fadeOut(tween(140)),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.42f))
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    },
            )
            Card(
                modifier = Modifier.safeDrawingPadding().padding(horizontal = 22.dp, vertical = 16.dp)
                    .widthIn(max = 428.dp).fillMaxWidth()
                    .animateEnterExit(
                        enter = scaleIn(tween(220), initialScale = 0.94f),
                        exit = scaleOut(tween(140), targetScale = 0.96f),
                    ).semantics { paneTitle = title },
                cornerRadius = 24.dp,
                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconBubble(icon, cs.primary, 40.dp)
                    Column(Modifier.weight(1f)) {
                        Text(title, style = COUITheme.textStyles.headlineS, color = cs.labelPrimary)
                        Text(subtitle, style = COUITheme.textStyles.bodyS, color = cs.labelSecondary)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Column(
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = content,
                )
                Spacer(Modifier.height(16.dp))
                ActionButton("关闭", Modifier.fillMaxWidth(), style = "primary", onClick = onClose)
            }
        }
    }
}

@Composable
internal fun DisplayModeDialog(state: AppState) {
    val cs = COUITheme.colorScheme
    val modes = state.displayModes
    val currentId = state.currentDisplayModeId
    val groups = remember(modes, currentId) { groupDisplayModes(modes, currentId) }
    val current = modes.firstOrNull { it.modeId == currentId }
    val loading = state.loadingDisplayModes
    val switching = state.switchingDisplayMode
    val restoring = state.restoringDisplay
    val message = state.displayMessage
    DisplayPanel(
        visible = state.displayModeDialogVisible,
        title = "显示模式",
        subtitle = when {
            loading -> "正在读取屏幕信息…"
            current != null -> "当前  ${current.width} × ${current.height}  ·  ${displayRateLabel(current.refreshRate)}"
            else -> "刷新率与分辨率"
        },
        icon = COUIIcons.ScreenCapture,
        onClose = state::dismissDisplayModeDialog,
    ) {
        if (loading) {
            Box(Modifier.fillMaxWidth().height(112.dp), contentAlignment = Alignment.Center) {
                InfiniteProgressIndicator(size = 28.dp)
            }
        } else if (groups.isEmpty()) {
            Text(message ?: "未读取到可用显示模式", style = COUITheme.textStyles.bodyM, color = cs.labelSecondary)
            Spacer(Modifier.height(12.dp))
            ActionButton("重新读取", style = "soft", enabled = !restoring, onClick = state::refreshDisplayModes)
        } else {
            Column(
                Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                groups.forEach { group ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            "${group.width} × ${group.height}", modifier = Modifier.padding(start = 4.dp, bottom = 7.dp),
                            style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.Medium),
                            color = cs.labelSecondary,
                        )
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cs.fillThin)) {
                            group.options.forEachIndexed { index, option ->
                                val selected = option.modeId == currentId
                                if (index > 0 && !selected && group.options[index - 1].modeId != currentId) {
                                    Spacer(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.5.dp).background(cs.divider))
                                }
                                ModeRow(
                                    option, selected, switching?.modeId == option.modeId, switching == null && !restoring,
                                    onSelect = { state.applyDisplayMode(option) },
                                )
                            }
                        }
                    }
                }
            }
            val feedback = when {
                restoring -> "正在恢复原显示设置…"
                switching != null -> "正在切换至 ${switching.label}…"
                message != null -> message
                else -> "点选后立即切换系统显示模式"
            }
            Text(
                feedback, modifier = Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp, end = 4.dp),
                style = COUITheme.textStyles.bodyXS,
                color = when {
                    restoring || switching != null || feedback.startsWith("已") -> cs.primary
                    message != null -> cs.error
                    else -> cs.labelSecondary
                },
            )
        }
        if (state.canRestoreDisplay && !loading) {
            Spacer(Modifier.height(10.dp))
            ActionButton(
                if (restoring) "正在恢复…" else "恢复首次切换前的设置",
                modifier = Modifier.fillMaxWidth(), style = "soft",
                enabled = switching == null && !restoring, onClick = state::restoreDisplaySettings,
            )
        }
    }
}

@Composable
private fun ModeRow(
    option: DisplayModeOption, selected: Boolean, switching: Boolean, enabled: Boolean, onSelect: () -> Unit,
) {
    val cs = COUITheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) cs.primary.copy(alpha = 0.10f) else Color.Transparent)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            displayRateLabel(option.refreshRate),
            style = COUITheme.textStyles.bodyXL.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = if (selected) cs.primary else cs.labelPrimary,
            modifier = Modifier.weight(1f),
        )
        if (selected) Text("使用中", style = COUITheme.textStyles.bodyXS, color = cs.primary)
        if (switching) {
            InfiniteProgressIndicator(size = 22.dp)
        } else {
            RadioButton(selected = selected, onClick = null, enabled = enabled || selected)
        }
    }
}
