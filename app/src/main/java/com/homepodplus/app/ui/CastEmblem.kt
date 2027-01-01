package com.homepodplus.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.graphics.shapes.Morph
import kotlin.math.PI
import kotlin.math.sin

/**
 * 投送状态图形，点一下等于按标题栏的开始或停止。
 *
 * 待机是圆形；开始投送时像花一样绽开，声波一圈圈向外散；停止时先微微收缩再复原，并换回待机的颜色。
 * 连接中不响应点按，避免连点两下刚开始就取消。
 */
@Composable
fun CastEmblem(live: Boolean, connecting: Boolean, size: Dp, clickLabel: String, onClick: () -> Unit) {
    val status = LocalStatusColors.current
    val colorSpec = tween<Color>(if (live) OPEN_MS else CLOSE_MS)
    val container by animateColorAsState(
        if (live) status.liveContainer else MaterialTheme.colorScheme.primaryContainer, colorSpec, label = "container"
    )
    val content by animateColorAsState(
        if (live) status.onLiveContainer else MaterialTheme.colorScheme.onPrimaryContainer, colorSpec, label = "content"
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 阻尼小，目标值附近会有一次回弹：绽开时略微撑大，停止时略微收缩
    val scale = animateFloatAsState(
        when {
            pressed -> if (live) 0.93f else 0.82f
            live -> 1f
            else -> 0.88f
        },
        if (live && !pressed) spring(0.55f, 30f) else spring(0.35f, 220f),
        label = "scale"
    )
    val bloom = animateFloatAsState(if (live) 1f else 0f, tween(if (live) OPEN_MS else CLOSE_MS, easing = FastOutSlowInEasing), label = "bloom")
    val currentLive by rememberUpdatedState(live)
    // 只在投送和收尾时运行循环动画，待机不耗电
    val moving by remember { derivedStateOf { currentLive || bloom.value > 0f } }
    val loop = if (moving) rememberInfiniteTransition(label = "loop") else null
    val angle = loop?.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "angle")
    val phase = loop?.animateFloat(0f, 1f, infiniteRepeatable(tween(4_800, easing = LinearEasing)), label = "phase")

    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val badge = remember { Path() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = !connecting,
                onClickLabel = clickLabel,
                role = Role.Button,
                onClick = onClick
            )
    ) {
        if (connecting) CircularWavyProgressIndicator(modifier = Modifier.size(size))
        Canvas(Modifier.fillMaxSize()) {
            val open = bloom.value
            val p = phase?.value ?: 0f
            badge.rewind()
            morph.toPath(open, badge)
            rotate(angle?.value ?: 0f) {
                // 花瓣外的光晕：两圈交替向外散，用比花瓣更深的绿色才看得清。会略微画出自身范围
                if (open > 0f) {
                    repeat(2) { i ->
                        val h = (p + i / 2f) % 1f
                        drawBadge(badge, BADGE * haloScale(h, open) * scale.value, status.live.copy(alpha = 0.4f * (1f - h) * open))
                    }
                }
                drawBadge(badge, BADGE * scale.value, container)
            }
            drawBoat(content, open, p)
        }
    }
}

private const val OPEN_MS = 2_000
private const val CLOSE_MS = 600
private const val BADGE = 0.83f
private const val BOAT = 0.35f
private const val WAVES = 3

/** [path] 是边长为 1 的图形，按画布大小放大后居中。 */
private fun DrawScope.drawBadge(path: Path, fraction: Float, color: Color) {
    val side = size.minDimension * fraction
    val c = path.getBounds().center
    translate(center.x - c.x * side, center.y - c.y * side) {
        scale(side, side, Offset.Zero) { drawPath(path, color) }
    }
}

/** 与图标 ic_boat 相同的图形（56×56），待机时完全一致，投送时声波动起来。 */
private fun DrawScope.drawBoat(color: Color, open: Float, phase: Float) {
    val unit = size.minDimension * BOAT / 56f
    translate(center.x - 28f * unit, center.y - 28f * unit) {
        scale(unit, unit, Offset.Zero) {
            drawPath(HULL, color)
            drawCircle(color, 4.5f, SOURCE)
            if (open < 1f) {
                drawWave(color.copy(alpha = color.alpha * (1f - open)), 11f)
                drawWave(color.copy(alpha = color.alpha * (1f - open)), 20.5f)
            }
            if (open > 0f) {
                repeat(WAVES) { i ->
                    val p = (phase + i / WAVES.toFloat()) % 1f
                    drawWave(color.copy(alpha = color.alpha * waveAlpha(p) * open), waveRadius(p, open))
                }
            }
        }
    }
}

private val SOURCE = Offset(28f, 25f)

private val HULL by lazy {
    Path().apply {
        moveTo(3f, 35f)
        lineTo(53f, 35f)
        lineTo(46f, 49f)
        quadraticTo(44f, 53f, 39f, 53f)
        lineTo(17f, 53f)
        quadraticTo(12f, 53f, 10f, 49f)
        close()
    }
}

private fun DrawScope.drawWave(color: Color, radius: Float) = drawArc(
    color = color,
    startAngle = 180f,
    sweepAngle = 180f,
    useCenter = false,
    topLeft = SOURCE - Offset(radius, radius),
    size = Size(radius * 2, radius * 2),
    style = Stroke(5f, cap = StrokeCap.Round)
)

/** 声波从小船上方散到徽章边缘以内；停止时 [open] 变小，声波跟着收回。 */
internal fun waveRadius(phase: Float, open: Float): Float = 7f + 33f * phase * open

/** 光晕从花瓣边缘散到 1.4 倍大；停止时跟着收回花瓣后面。 */
internal fun haloScale(phase: Float, open: Float): Float = 1f + 0.4f * phase * open

/** 声波出现和消失时都是透明的，循环衔接处看不出跳变。 */
internal fun waveAlpha(phase: Float): Float = sin(PI.toFloat() * phase).coerceIn(0f, 1f)
