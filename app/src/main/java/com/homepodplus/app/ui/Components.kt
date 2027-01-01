package com.homepodplus.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.homepodplus.app.AppHaptics
import kotlin.math.roundToInt

/** 一行设置；形状由所在分组按首、中、尾位置给出。 */
typealias SettingRow = @Composable (ListItemShapes) -> Unit

@Composable
fun SettingsGroup(title: String?, rows: List<SettingRow>, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                    .semantics { heading() }
            )
        }
        val glass = LocalGlass.current
        if (glass != null) {
            // 一整张玻璃卡片，行间用细线分隔
            val square = RectangleShape
            val shapes = ListItemDefaults.shapes(square, square, square, square, square, square)
            Column(Modifier.glassCard(RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp))) {
                rows.forEachIndexed { i, row ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, glass.separator)
                    row(shapes)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                rows.forEachIndexed { i, row -> row(ListItemDefaults.segmentedShapes(i, rows.size)) }
            }
        }
    }
}

@Composable
private fun Leading(@DrawableRes icon: Int) {
    Icon(painterResource(icon), contentDescription = null)
}

fun linkRow(
    title: String,
    subtitle: String? = null,
    @DrawableRes icon: Int? = null,
    @DrawableRes trailingIcon: Int? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
): SettingRow = { shapes ->
    val view = LocalView.current
    SegmentedListItem(
        onClick = {
            AppHaptics.tick(view)
            onClick()
        },
        shapes = shapes,
        enabled = enabled,
        colors = rowColors(),
        leadingContent = icon?.let { { Leading(it) } },
        trailingContent = trailingIcon?.let { { Leading(it) } },
        supportingContent = subtitle?.let { { Text(it) } }
    ) { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

fun switchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit
): SettingRow = { shapes ->
    val view = LocalView.current
    SegmentedListItem(
        checked = checked,
        onCheckedChange = {
            AppHaptics.tick(view)
            onChange(it)
        },
        shapes = shapes.copy(selectedShape = shapes.shape),
        colors = rowColors(highlight = false),
        // 整行即开关，内部 Switch 只负责显示
        trailingContent = { if (LocalGlass.current != null) GlassSwitch(checked) else Switch(checked = checked, onCheckedChange = null) },
        supportingContent = subtitle?.let { { Text(it) } }
    ) { Text(title) }
}

/** 默认行底色与页面背景相同，分组会看不出边界。[highlight] 为 false 时选中也不变色，用于开关行。 */
@Composable
fun rowColors(
    container: Color = if (LocalGlass.current != null) Color.Transparent else MaterialTheme.colorScheme.surfaceBright,
    highlight: Boolean = true
) = ListItemDefaults.segmentedColors(
    containerColor = container,
    disabledContainerColor = container,
    selectedContainerColor = if (highlight) MaterialTheme.colorScheme.secondaryContainer else container,
    selectedContentColor = if (highlight) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
    selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant
)

/** 静态内容行，用于放滑块、选项组等。 */
fun contentRow(content: @Composable () -> Unit): SettingRow = { shapes ->
    SegmentedListItem(shapes = shapes, colors = rowColors()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

/** 拖动时只更新显示，松手后才提交。 */
fun sliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: @Composable (Int) -> String,
    subtitle: String? = null,
    onCommit: (Float) -> Unit
): SettingRow = contentRow {
    val view = LocalView.current
    var local by remember(value) { mutableFloatStateOf(value) }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, modifier = Modifier.weight(1f))
        Text(format(local.roundToInt()), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (subtitle != null) {
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    AppSlider(
        value = local,
        onValueChange = {
            if (it.roundToInt() != local.roundToInt()) AppHaptics.tick(view)
            local = it
        },
        onValueChangeFinished = { onCommit(local.roundToInt().toFloat()) },
        valueRange = range,
        modifier = Modifier.semantics { contentDescription = title }
    )
}

/** 随界面风格切换的滑块。 */
@Composable
fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {}
) {
    if (LocalGlass.current != null) GlassSlider(value, onValueChange, valueRange, modifier, onValueChangeFinished)
    else Slider(value, onValueChange, modifier, valueRange = valueRange, onValueChangeFinished = onValueChangeFinished)
}

/** 相连的单选按钮组。[afterSliding] 见 [GlassChoiceGroup]。 */
@Composable
fun <T> ChoiceGroup(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    afterSliding: Boolean = false
) {
    val view = LocalView.current
    if (LocalGlass.current != null) return GlassChoiceGroup(options, selected, onSelect, modifier, afterSliding)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        options.forEachIndexed { i, (value, label) ->
            ToggleButton(
                checked = value == selected,
                onCheckedChange = {
                    if (value != selected) {
                        AppHaptics.tick(view)
                        onSelect(value)
                    }
                },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton }
            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}
