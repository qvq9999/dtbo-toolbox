package dev.dtbo.toolbox

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme

/**
 * DTBO Toolbox adapter around the official LiquidBottomTabs from
 * Kyant0/AndroidLiquidGlass (Apache-2.0). The ported implementation keeps the real
 * damped drag gesture, velocity-based spring, press-scale/lens/highlight animations and
 * the layer-backdrop refraction; only the accent colour follows the COUI theme.
 *
 * - Tap a tab to select it.
 * - Press and drag horizontally across the bar: the glass lens follows the finger, tabs scale
 *   under the press, and releasing settles on the nearest tab with a spring (onTabSelected).
 */
@Composable
internal fun LiquidNavBar(
    pages: List<PageSpec>,
    selected: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    val colors = COUITheme.colorScheme
    val contentColor = if (colors.isDark) Color.White else Color.Black
    Box(
        modifier = modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        LiquidBottomTabs(
            selectedTabIndex = { selected },
            onTabSelected = { index -> onSelect(index) },
            backdrop = backdrop,
            tabsCount = pages.size,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(66.dp),
        ) {
            pages.forEachIndexed { index, page ->
                LiquidBottomTab(
                    onClick = { onSelect(index) },
                ) {
                    Icon(
                        imageVector = if (index == selected) page.selectedIcon else page.icon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(23.dp),
                    )
                    Text(
                        text = page.label,
                        style = COUITheme.textStyles.bodyXS,
                        color = contentColor,
                    )
                }
            }
        }
    }
}
