package com.homepodplus.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.homepodplus.app.R
import kotlin.math.roundToInt

private const val MIN_MS = 80f
private const val MAX_MS = 240f

/** 推荐延迟随时间的变化，纵轴固定为 80–240 毫秒。 */
@Composable
fun LatencyChart(points: List<Float>, probing: Boolean, modifier: Modifier = Modifier) {
    val line = LocalStatusColors.current.live
    val grid = MaterialTheme.colorScheme.outlineVariant
    val labelStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val summary = if (points.isEmpty()) stringResource(R.string.chart_empty_desc) else stringResource(R.string.chart_desc, points.last().roundToInt())

    Box(modifier.semantics { contentDescription = summary }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val labels = listOf(100, 150, 200).map { it to measurer.measure("$it", labelStyle) }
            val left = labels.maxOf { it.second.size.width } + 8.dp.toPx()
            fun y(ms: Float) = size.height * (1f - (ms.coerceIn(MIN_MS, MAX_MS) - MIN_MS) / (MAX_MS - MIN_MS))

            labels.forEach { (ms, text) ->
                val gy = y(ms.toFloat())
                drawText(text, topLeft = Offset(0f, gy - text.size.height / 2f))
                drawLine(
                    grid, Offset(left, gy), Offset(size.width, gy), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                )
            }
            if (points.isEmpty()) return@Canvas

            val end = size.width - 6.dp.toPx()
            val step = if (points.size > 1) (end - left) / (points.size - 1) else 0f
            fun at(i: Int) = Offset(left + i * step, y(points[i]))
            val path = Path().apply {
                moveTo(at(0).x, at(0).y)
                for (i in 1 until points.size) {
                    val a = at(i - 1)
                    val b = at(i)
                    val mid = (a.x + b.x) / 2
                    cubicTo(mid, a.y, mid, b.y, b.x, b.y)
                }
            }
            val last = at(points.lastIndex)
            val fill = Path().apply {
                addPath(path)
                lineTo(last.x, size.height)
                lineTo(left, size.height)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.2f), line.copy(alpha = 0f))))
            drawPath(path, line, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(line, 4.5.dp.toPx(), last)
        }
        if (points.isEmpty()) {
            Text(
                if (probing) stringResource(R.string.chart_collecting) else stringResource(R.string.chart_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
