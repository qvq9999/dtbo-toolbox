package dev.dtbo.toolbox

import android.view.Display
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.util.Locale
import kotlinx.coroutines.isActive

@Composable
internal fun RefreshTestDialog(state: AppState) {
    val visible = state.refreshTestDialogVisible
    val view = LocalView.current
    var measuredFps by remember { mutableFloatStateOf(0f) }
    var peakFps by remember { mutableFloatStateOf(0f) }
    val angle = remember { mutableFloatStateOf(0f) }
    var mode by remember { mutableStateOf<Display.Mode?>(null) }

    val activity = LocalActivity.current
    DisposableEffect(visible, activity) {
        val window = activity?.window
        val keepScreenOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val added = visible && window?.attributes?.flags?.and(keepScreenOn) == 0
        if (added) window.addFlags(keepScreenOn)
        onDispose { if (added) window.clearFlags(keepScreenOn) }
    }
    LaunchedEffect(visible, view) {
        if (!visible) return@LaunchedEffect
        measuredFps = 0f
        peakFps = 0f
        angle.floatValue = 0f
        mode = view.display?.mode
        val dm = view.context.getSystemService(android.hardware.display.DisplayManager::class.java)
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
            angle.floatValue = sweepDegrees(now - startNs)

            if (lastRateCheckNs == 0L || now - lastRateCheckNs >= 500_000_000L) {
                lastRateCheckNs = now
                mode = view.display?.mode ?: dm?.getDisplay(Display.DEFAULT_DISPLAY)?.mode
                val hz = mode?.refreshRate ?: 0f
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

    val active = mode
    DisplayPanel(
        visible = visible, title = "刷新率测试",
        subtitle = active?.let { "${it.physicalWidth} × ${it.physicalHeight}" } ?: "正在读取屏幕信息…",
        icon = COUIIcons.Refresh, onClose = state::dismissRefreshTestDialog,
    ) {
        FrameDial(measuredFps, angle)
        Spacer(Modifier.height(14.dp))
        val cs = COUITheme.colorScheme
        Row(
            Modifier.fillMaxWidth().background(cs.fillThin, RoundedCornerShape(16.dp)).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val hz = active?.refreshRate?.let(::displayRateLabel) ?: "—"
            FrameStat("屏幕刷新率", hz, Modifier.weight(1f))
            Spacer(Modifier.width(1.dp).height(26.dp).background(cs.divider))
            FrameStat("本次峰值", if (peakFps > 0f) "${fpsText(peakFps)} FPS" else "—", Modifier.weight(1f))
        }
    }
}

private fun fpsText(fps: Float) = String.format(Locale.US, "%.1f", fps)

@Composable
private fun FrameStat(label: String, value: String, modifier: Modifier) {
    val cs = COUITheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = COUITheme.textStyles.bodyXS, color = cs.labelSecondary)
        Text(value, style = COUITheme.textStyles.headlineXS, color = cs.labelPrimary)
    }
}

@Composable
private fun FrameDial(fps: Float, angle: FloatState) {
    val cs = COUITheme.colorScheme
    val primary = cs.primary
    val base = cs.cardBackground
    val ink = cs.labelPrimary
    BoxWithConstraints(
        Modifier.widthIn(max = 240.dp).fillMaxWidth().aspectRatio(1f),
        contentAlignment = Alignment.Center,
    ) {
        // Keep the scale static. Only the separate sweep layer moves on each frame.
        Spacer(Modifier.matchParentSize().drawWithCache {
            val radius = size.minDimension / 2f
            val trackRadius = radius * 0.895f
            val face = Brush.radialGradient(
                0f to primary.copy(alpha = 0.025f), 0.75f to primary.copy(alpha = 0.075f),
                1f to primary.copy(alpha = 0f), radius = radius,
            )
            val track = Stroke(radius * 0.058f)
            onDrawBehind {
                drawCircle(face, radius)
                drawCircle(primary.copy(alpha = 0.10f), trackRadius, style = track)
                repeat(60) { tick ->
                    val major = tick % 5 == 0
                    rotate(tick * 6f) {
                        drawLine(
                            color = if (major) primary.copy(alpha = 0.78f) else ink.copy(alpha = 0.15f),
                            start = center - Offset(0f, radius * 0.795f),
                            end = center - Offset(0f, radius * if (major) 0.73f else 0.765f),
                            strokeWidth = if (major) 2.dp.toPx() else 1.dp.toPx(), cap = StrokeCap.Round,
                        )
                    }
                }
            }
        })
        Spacer(
            Modifier.matchParentSize().graphicsLayer { rotationZ = angle.floatValue - 90f }
                .drawWithCache {
                    val radius = size.minDimension / 2f
                    val orbit = radius * 0.895f
                    val pivot = Offset(size.width / 2f, size.height / 2f)
                    val head = pivot + Offset(orbit, 0f)
                    val trail = Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.30f to primary.copy(alpha = 0f),
                        0.66f to primary.copy(alpha = 0.36f),
                        1f to primary,
                    )
                    val stroke = Stroke(radius * 0.058f)
                    val bounds = Size(orbit * 2f, orbit * 2f)
                    val origin = pivot - Offset(orbit, orbit)
                    onDrawBehind {
                        drawArc(trail, 108f, 252f, false, origin, bounds, style = stroke)
                        drawCircle(primary.copy(alpha = 0.16f), radius * 0.10f, head)
                        drawCircle(primary, radius * 0.064f, head)
                        drawCircle(base, radius * 0.030f, head)
                    }
                },
        )
        // Fit the longest reading (three integer digits and a decimal) inside the inner ticks.
        val sizeSp = (maxWidth.value * 0.215f / LocalDensity.current.fontScale).coerceAtMost(52f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (fps > 0f) fpsText(fps) else "—",
                style = COUITheme.textStyles.display.copy(
                    fontSize = sizeSp.sp, lineHeight = (sizeSp * 1.14f).sp, fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum", letterSpacing = (-1).sp,
                ),
                color = ink, maxLines = 1,
            )
            Text(
                if (fps > 0f) "实时 FPS" else "采样中",
                style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.Medium),
                color = cs.labelSecondary, maxLines = 1,
            )
        }
    }
}
