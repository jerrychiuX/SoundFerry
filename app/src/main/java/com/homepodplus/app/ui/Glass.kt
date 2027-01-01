package com.homepodplus.app.ui

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.homepodplus.app.AppHaptics
import com.homepodplus.app.R
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs
import kotlinx.coroutines.launch

/*
 * 液态玻璃风格。标题栏按钮、标签栏、主要控件和设置卡片都用玻璃材质；卡片的底色更浓一些，保证文字清楚。
 *
 * 折射需要 Android 13，模糊需要 Android 12；更旧的系统上玻璃会自动变成不透明的浅色面板。
 * 标签栏、滑块、开关的按压效果参考了 Kyant0/AndroidLiquidGlass 的示例（Apache-2.0）。
 */

@Immutable
data class GlassColors(
    val dark: Boolean,
    /** 玻璃表面的底色。 */
    val surface: Color,
    /** 玻璃卡片的底色，文字多，所以比 [surface] 浓。 */
    val card: Color,
    /** 后面没有画面可折射时（弹窗、引导页）的卡片底色。 */
    val cardSolid: Color,
    val separator: Color,
    val track: Color,
    val switchOn: Color,
    val background: Color
)

private val solid = Build.VERSION.SDK_INT < 31

internal val LightGlass = GlassColors(
    dark = false,
    surface = Color.White.copy(alpha = if (solid) 0.92f else 0.42f),
    card = Color.White.copy(alpha = if (solid) 0.86f else 0.5f),
    cardSolid = Color.White.copy(alpha = 0.86f),
    separator = Color(0x293C3C43),
    track = Color(0x33787878),
    switchOn = Color(0xFF34C759),
    background = Color(0xFFF2F2F7)
)
internal val DarkGlass = GlassColors(
    dark = true,
    surface = if (solid) Color(0xF02C2C2E) else Color(0xFF1C1C1E).copy(alpha = 0.42f),
    card = Color(0xFF242428).copy(alpha = if (solid) 0.86f else 0.5f),
    cardSolid = Color(0xFF242428).copy(alpha = 0.86f),
    separator = Color(0x52545458),
    track = Color(0x5C787880),
    switchOn = Color(0xFF30D158),
    background = Color(0xFF08080C)
)

/** 当前是液态玻璃风格时不为空。 */
val LocalGlass = staticCompositionLocalOf<GlassColors?> { null }

/** 玻璃后面的画面；弹窗等独立窗口里为空。 */
private val LocalGlassBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** 只在 [LocalGlass] 不为空时使用。 */
@Composable
private fun glassColors() = LocalGlass.current ?: LightGlass

@Composable
fun Modifier.glass(
    shape: CornerBasedShape,
    tint: Color = Color.Unspecified,
    blurRadius: Dp = 8.dp,
    refraction: Dp = 16.dp,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null
): Modifier {
    val colors = glassColors()
    val fill = if (tint == Color.Unspecified) colors.surface else tint
    val backdrop = LocalGlassBackdrop.current
        ?: return (if (layerBlock != null) graphicsLayer(layerBlock) else this).clip(shape).background(fill)
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(blurRadius.toPx())
            lens(refraction.toPx(), refraction.toPx() * 1.5f)
        },
        highlight = { if (colors.dark) Highlight.Default.copy(alpha = 0.6f) else Highlight.Default },
        shadow = { Shadow(radius = 16.dp, color = Color.Black.copy(alpha = if (colors.dark) 0.3f else 0.1f)) },
        layerBlock = layerBlock,
        onDrawSurface = { drawRect(fill) }
    )
}

/** 设置分组的玻璃卡片。背景本来就是柔和的渐变，不再模糊，滚动时更省。 */
@Composable
fun Modifier.glassCard(shape: CornerBasedShape): Modifier {
    val colors = glassColors()
    return if (LocalGlassBackdrop.current == null) clip(shape).background(colors.cardSolid)
    else glass(shape, tint = colors.card, blurRadius = 0.dp, refraction = 20.dp)
}

/** 胶囊形玻璃按钮，按下时像液滴一样略微鼓起。[tint] 用于主要操作。 */
@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    height: Dp = 44.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press = animateFloatAsState(if (pressed) 1f else 0f, spring(0.5f, 500f), label = "press")
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .glass(CircleShape, tint, blurRadius = 4.dp, refraction = 12.dp) {
                scaleX = 1f + 6.dp.toPx() / size.width.coerceAtLeast(1f) * press.value
                scaleY = 1f + 6.dp.toPx() / size.height.coerceAtLeast(1f) * press.value
            }
            .drawBehind {
                if (press.value > 0f) {
                    drawRoundRect(
                        Color.White.copy(alpha = 0.15f * press.value.coerceIn(0f, 1f)),
                        cornerRadius = CornerRadius(size.height / 2)
                    )
                }
            }
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .height(height)
            .padding(contentPadding)
    ) {
        CompositionLocalProvider(
            LocalContentColor provides contentColor,
            LocalTextStyle provides MaterialTheme.typography.labelLarge
        ) { content() }
    }
}

/**
 * 页面框架：内容从标题栏和悬浮标签栏下面穿过，玻璃才有东西可以折射。
 *
 * [largeTitle] 为真时大标题由内容自己显示，滚走后标题栏中间才出现小标题。
 */
@Composable
fun GlassPage(
    title: String,
    home: Boolean,
    live: Boolean,
    largeTitle: Boolean,
    scroll: ScrollState,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    bottomBar: @Composable () -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    val colors = glassColors()
    val insets = WindowInsets.systemBars.asPaddingValues()
    val top = insets.calculateTopPadding() + BAR
    val bottom = insets.calculateBottomPadding() + TAB_BAR + 20.dp
    // 内容里的玻璃只折射背景；标题栏和标签栏折射整页。分成两层才不会把自己也画进去
    val scenery = rememberLayerBackdrop()
    val page = rememberLayerBackdrop()

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().layerBackdrop(page)) {
                GlassScenery(live, if (home) 1f else 0.85f, Modifier.fillMaxSize().layerBackdrop(scenery))
                CompositionLocalProvider(LocalGlassBackdrop provides scenery) {
                    Box(Modifier.windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal))) {
                        content(PaddingValues(top = top, bottom = bottom))
                    }
                }
                // 滚动时让标题栏后面的内容淡出
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(top + 16.dp)
                        .graphicsLayer { alpha = (scroll.value / 32.dp.toPx()).coerceIn(0f, 1f) }
                        .background(
                            Brush.verticalGradient(
                                0f to colors.background.copy(alpha = 0.96f),
                                0.7f to colors.background.copy(alpha = 0.8f),
                                1f to colors.background.copy(alpha = 0f)
                            )
                        )
                )
            }

            CompositionLocalProvider(LocalGlassBackdrop provides page) {
                Box(
                    Modifier
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .fillMaxWidth()
                        .height(BAR)
                        .padding(horizontal = 16.dp)
                ) {
                    val goBack by rememberUpdatedState(onBack)
                    AnimatedVisibility(onBack != null, Modifier.align(Alignment.CenterStart), fadeIn(tween(200)), fadeOut(tween(150))) {
                        val back = stringResource(R.string.back)
                        GlassButton(
                            onClick = { goBack?.invoke() },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier
                                .width(44.dp)
                                .semantics { contentDescription = back }
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_chevron_right),
                                contentDescription = null,
                                modifier = Modifier.graphicsLayer { rotationZ = 180f }
                            )
                        }
                    }
                    AnimatedContent(
                        targetState = BarTitle(title, home, largeTitle),
                        transitionSpec = { ContentTransform(fadeIn(tween(220, delayMillis = 60)), fadeOut(tween(120)), sizeTransform = null) },
                        modifier = Modifier.fillMaxSize(),
                        label = "title"
                    ) { bar ->
                        Box(Modifier.fillMaxSize(), contentAlignment = if (bar.home) Alignment.CenterStart else Alignment.Center) {
                            Text(
                                bar.text,
                                style = if (bar.home) LargeTitle else MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .padding(horizontal = if (bar.home) 4.dp else 56.dp)
                                    .graphicsLayer {
                                        alpha = when {
                                            !bar.fades -> 1f
                                            // 离开这一页时，滚动位置已经属于新页面
                                            !largeTitle -> 0f
                                            else -> ((scroll.value - 28.dp.toPx()) / 16.dp.toPx()).coerceIn(0f, 1f)
                                        }
                                    }
                                    .then(if (bar.fades) Modifier.clearAndSetSemantics {} else Modifier.semantics { heading() })
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        content = actions
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom))
                        .padding(bottom = 8.dp)
                ) { bottomBar() }
            }
        }
    }
}

private data class BarTitle(val text: String, val home: Boolean, val fades: Boolean)

private val BAR = 56.dp
private val TAB_BAR = 64.dp

internal val LargeTitle
    @Composable get() = MaterialTheme.typography.headlineLarge

/** 柔和的彩色背景，投送时偏绿。[strength] 在设置页略低，避免干扰阅读。 */
@Composable
private fun GlassScenery(live: Boolean, strength: Float, modifier: Modifier) {
    val colors = glassColors()
    val k = (if (colors.dark) 0.42f else 0.5f) * animateFloatAsState(strength, tween(400), label = "strength").value
    val a by animateColorAsState(if (live) Color(0xFF3DDC84) else Color(0xFF4DA3FF), tween(1500), label = "a")
    val b by animateColorAsState(if (live) Color(0xFF38C6D9) else Color(0xFF9B8CFF), tween(1500), label = "b")
    val c by animateColorAsState(if (live) Color(0xFF7BE0A0) else Color(0xFF5FD4E8), tween(1500), label = "c")
    Canvas(modifier) {
        drawRect(colors.background)
        fun blob(color: Color, x: Float, y: Float, r: Float) {
            val center = Offset(size.width * x, size.height * y)
            val radius = size.maxDimension * r
            drawRect(Brush.radialGradient(listOf(color.copy(alpha = k), color.copy(alpha = 0f)), center, radius))
        }
        blob(a, 0.9f, 0.08f, 0.45f)
        blob(b, 0f, 0.45f, 0.42f)
        blob(c, 0.85f, 0.9f, 0.45f)
    }
}

/** 悬浮标签栏：滑块可以拖动，按住时变成透明的放大镜。 */
@Composable
fun GlassNavBar(inSettings: Boolean, onCast: () -> Unit, onSettings: () -> Unit) {
    val colors = glassColors()
    val backdrop = LocalGlassBackdrop.current ?: return
    val view = LocalView.current
    val current = if (inSettings) 1 else 0
    val jelly = remember { JellyMotion(current.toFloat()) }
    val held = { jelly.press.coerceIn(0f, 1f) }
    LaunchedEffect(Unit) { jelly.run() }
    // 按返回键等方式切换时也要移动
    LaunchedEffect(current) { if (jelly.target != current.toFloat()) jelly.settle(current.toFloat()) }
    val swell: GraphicsLayerScope.() -> Unit = {
        scaleX = 1f + 0.03f * jelly.press
        scaleY = 1f + 0.05f * jelly.press
    }
    val select by rememberUpdatedState { i: Int ->
        AppHaptics.tick(view)
        if (i == 0) onCast() else onSettings()
    }
    val latest by rememberUpdatedState(current)
    val tabs = rememberLayerBackdrop()

    Box(Modifier.size(TAB_WIDTH * 2 + 8.dp, TAB_BAR)) {
        Box(Modifier.fillMaxSize().glass(CircleShape, refraction = 20.dp, layerBlock = swell)) {
            NavTabs(MaterialTheme.colorScheme.onSurface, filled = false, current, { select(it) })
        }
        // 看不见的强调色副本：滑块从这里取画面，于是滑到哪个标签，哪个就变色
        Box(
            Modifier
                .fillMaxSize()
                .clearAndSetSemantics {}
                .alpha(0f)
                .layerBackdrop(tabs)
                .glass(CircleShape, refraction = 20.dp, layerBlock = swell)
        ) {
            NavTabs(MaterialTheme.colorScheme.primary, filled = true, current, null)
        }
        Box(
            Modifier
                .padding(4.dp)
                .graphicsLayer { translationX = jelly.position * TAB_WIDTH.toPx() }
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(backdrop, tabs),
                    shape = { CircleShape },
                    effects = { lens(10.dp.toPx() * held(), 14.dp.toPx() * held(), chromaticAberration = true) },
                    highlight = { Highlight.Default.copy(alpha = held()) },
                    shadow = { Shadow(alpha = held()) },
                    innerShadow = { InnerShadow(radius = 8.dp * held(), alpha = held()) },
                    layerBlock = {
                        scaleX = jelly.scaleX
                        scaleY = jelly.scaleY
                    },
                    onDrawSurface = {
                        drawRect((if (colors.dark) Color.White else Color.Black).copy(alpha = 0.1f * (1f - held())))
                    }
                )
                .size(TAB_WIDTH, TAB_BAR - 8.dp)
        )
        // 手势放在最上层，整条栏都能拖
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    val tab = TAB_WIDTH.toPx()
                    val edge = 4.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        jelly.press()
                        var x = down.position.x
                        var dragging = false
                        var released = false
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            x = change.position.x
                            if (change.changedToUp()) {
                                released = true
                                change.consume()
                                break
                            }
                            if (!change.pressed) break
                            if (abs(x - down.position.x) > viewConfiguration.touchSlop) dragging = true
                            if (dragging) {
                                jelly.dragTo((x - edge) / tab - 0.5f)
                                change.consume()
                            }
                        }
                        val index = if (released) ((x - edge) / tab).toInt().coerceIn(0, 1) else latest
                        jelly.settle(index.toFloat())
                        if (released) select(index)
                    }
                }
        )
    }
}

private val TAB_WIDTH = 104.dp

/** [onSelect] 只供读屏使用，触摸由标签栏统一处理。 */
@Composable
private fun NavTabs(color: Color, filled: Boolean, current: Int, onSelect: ((Int) -> Unit)?) {
    @Composable
    fun tab(index: Int, @DrawableRes outline: Int, @DrawableRes solid: Int, label: String) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .size(TAB_WIDTH, TAB_BAR - 8.dp)
                .semantics(mergeDescendants = true) {
                    role = Role.Tab
                    selected = index == current
                    onClick { onSelect?.invoke(index); true }
                }
        ) {
            Icon(painterResource(if (filled) solid else outline), contentDescription = null, tint = color)
            Text(label, color = color, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
    Row(Modifier.padding(4.dp)) {
        tab(0, R.drawable.ic_nav_cast, R.drawable.ic_nav_cast_filled, stringResource(R.string.tab_cast))
        tab(1, R.drawable.ic_nav_settings, R.drawable.ic_nav_settings_filled, stringResource(R.string.settings))
    }
}

/** 白色滑块，按住时变成玻璃，能看到下面放大的轨道。 */
@Composable
private fun GlassThumb(track: Backdrop, press: () -> Float, modifier: Modifier) {
    val colors = glassColors()
    val card = if (colors.dark) Color(0xFF242428) else Color.White
    val under = rememberCanvasBackdrop(remember(card) { { drawRect(card) } })
    val magnified = rememberBackdrop(track, remember {
        { draw: DrawScope.() -> Unit ->
            val p = press()
            scale(lerp(0.67f, 1f, p), lerp(0f, 1f, p)) { draw() }
        }
    })
    Box(
        modifier
            .drawBackdrop(
                backdrop = rememberCombinedBackdrop(under, magnified),
                shape = { CircleShape },
                effects = {
                    val p = press()
                    blur(8.dp.toPx() * (1f - p))
                    lens(10.dp.toPx() * p, 14.dp.toPx() * p, chromaticAberration = true)
                },
                highlight = { Highlight.Ambient.copy(alpha = press()) },
                shadow = { Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.15f)) },
                innerShadow = { InnerShadow(radius = 4.dp * press(), alpha = press()) },
                layerBlock = {
                    scaleX = lerp(1f, 1.45f, press())
                    scaleY = scaleX
                },
                onDrawSurface = { drawRect(Color.White.copy(alpha = 1f - press())) }
            )
            .size(THUMB_WIDTH, 24.dp)
    )
}

private val THUMB_WIDTH = 38.dp

@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {}
) {
    val colors = glassColors()
    val accent = MaterialTheme.colorScheme.primary
    val span = valueRange.endInclusive - valueRange.start
    val now by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val done by rememberUpdatedState(onValueChangeFinished)
    var held by remember { mutableStateOf(false) }
    val press = animateFloatAsState(if (held) 1f else 0f, spring(0.7f, 500f), label = "press")
    val shown = animateFloatAsState(((value - valueRange.start) / span).coerceIn(0f, 1f), spring(1f, 1500f), label = "value")
    val track = rememberLayerBackdrop()
    // 列表行会测量固有尺寸，不能用 BoxWithConstraints
    var width by remember { mutableIntStateOf(0) }

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .onSizeChanged { width = it.width }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(valueRange), valueRange)
                setProgress { target ->
                    change(target.coerceIn(valueRange))
                    done()
                    true
                }
            }
            .pointerInput(valueRange) {
                val thumb = THUMB_WIDTH.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    held = true
                    try {
                        val travel = (size.width - thumb).coerceAtLeast(1f)
                        var v = now
                        fun move(dx: Float) {
                            v = (v + dx / travel * span).coerceIn(valueRange)
                            change(v)
                        }
                        // 竖向滑动留给页面滚动
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, over ->
                            c.consume()
                            move(over)
                        }
                        if (drag != null) {
                            horizontalDrag(drag.id) {
                                move(it.positionChange().x)
                                it.consume()
                            }
                            done()
                        } else {
                            val up = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (up != null && up.changedToUp()) {
                                v = valueRange.start + ((up.position.x - thumb / 2) / travel).coerceIn(0f, 1f) * span
                                change(v)
                                done()
                            }
                        }
                    } finally {
                        held = false
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxWidth().height(24.dp).layerBackdrop(track)) {
            val h = 6.dp.toPx()
            val y = (size.height - h) / 2
            val r = CornerRadius(h / 2)
            drawRoundRect(colors.track, Offset(0f, y), Size(size.width, h), r)
            val filled = THUMB_WIDTH.toPx() / 2 + (size.width - THUMB_WIDTH.toPx()) * shown.value
            if (shown.value > 0f) drawRoundRect(accent, Offset(0f, y), Size(filled, h), r)
        }
        GlassThumb(track, { press.value.coerceIn(0f, 1f) }, Modifier.graphicsLayer { translationX = (width - THUMB_WIDTH.toPx()) * shown.value })
    }
}

/** 只负责显示，点按由所在的整行处理。 */
@Composable
fun GlassSwitch(checked: Boolean) {
    val colors = glassColors()
    val position = remember { Animatable(if (checked) 1f else 0f) }
    val press = remember { Animatable(0f) }
    LaunchedEffect(checked) {
        val target = if (checked) 1f else 0f
        if (position.value == target) return@LaunchedEffect
        launch {
            press.animateTo(1f, spring(1f, 1500f))
            press.animateTo(0f, spring(1f, 300f))
        }
        position.animateTo(target, spring(0.8f, 320f))
    }
    val track = rememberLayerBackdrop()
    Box(contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .layerBackdrop(track)
                .size(64.dp, 28.dp)
                .clip(CircleShape)
                .drawBehind { drawRect(lerp(colors.track, colors.switchOn, position.value.coerceIn(0f, 1f))) }
        )
        GlassThumb(track, { press.value }, Modifier.graphicsLayer { translationX = lerp(2.dp.toPx(), 24.dp.toPx(), position.value) })
    }
}

/**
 * 分段选择器：滑块可以点按或拖动，按住时变成玻璃，放大下面的文字。
 *
 * [afterSliding] 为真时，等滑块滑到位再通知，用于会截图换主题的选项，否则会截到滑到一半的滑块。
 */
@Composable
fun <T> GlassChoiceGroup(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    afterSliding: Boolean = false
) {
    val colors = glassColors()
    val view = LocalView.current
    val index = options.indexOfFirst { it.first == selected }
    // 滑块所在的格子；可能比 selected 先变
    var shown by remember { mutableIntStateOf(index) }
    val jelly = remember(options.size) { JellyMotion(index.coerceAtLeast(0).toFloat(), options.lastIndex.toFloat()) }
    val held = { jelly.press.coerceIn(0f, 1f) }
    LaunchedEffect(jelly) { jelly.run() }
    LaunchedEffect(index) {
        shown = index
        if (index >= 0 && jelly.target != index.toFloat()) jelly.settle(index.toFloat())
    }
    val pending = remember { arrayOfNulls<Runnable>(1) }
    val current by rememberUpdatedState(index)
    val preview = { i: Int ->
        if (i != shown) {
            AppHaptics.tick(view)
            shown = i
        }
    }
    val choose by rememberUpdatedState { i: Int ->
        preview(i)
        jelly.settle(i.toFloat())
        pending[0]?.let { view.removeCallbacks(it) }
        pending[0] = null
        if (i != current) {
            val value = options[i].first
            if (afterSliding) {
                // 离开页面也要生效，所以不用协程
                pending[0] = Runnable { onSelect(value) }.also { view.postDelayed(it, 320) }
            } else onSelect(value)
        }
    }

    // 玻璃滑块要盖住下面没放大的文字，所以先垫上与卡片相同的底
    val scenery = LocalGlassBackdrop.current
    val base = rememberCanvasBackdrop(remember(colors, scenery) { { drawRect(if (scenery == null) colors.cardSolid.copy(alpha = 1f) else colors.card) } })
    val card = if (scenery == null) base else rememberCombinedBackdrop(scenery, base)
    val content = rememberLayerBackdrop()
    val deform: GraphicsLayerScope.() -> Unit = {
        scaleX = (1f + 12.dp.toPx() / size.width.coerceAtLeast(1f) * jelly.press) * jelly.stretchX
        scaleY = (1f + 10.dp.toPx() / size.height.coerceAtLeast(1f) * jelly.press) * jelly.stretchY
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(options.size) {
                val edge = 3.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val cell = (size.width - edge * 2) / options.size
                    fun at(x: Float) = ((x - edge) / cell).toInt().coerceIn(0, options.lastIndex)
                    fun drag(x: Float) {
                        jelly.dragTo((x - edge) / cell - 0.5f)
                        preview(at(x))
                    }
                    var picked = -1
                    jelly.press()
                    try {
                        // 竖向滑动留给页面滚动
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ ->
                            c.consume()
                            drag(c.position.x)
                        }
                        if (drag != null) {
                            var x = drag.position.x
                            val finished = horizontalDrag(drag.id) {
                                x = it.position.x
                                drag(x)
                                it.consume()
                            }
                            if (finished) picked = at(x)
                        } else {
                            val up = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (up != null && up.changedToUp()) picked = at(up.position.x)
                        }
                    } finally {
                        if (picked >= 0) choose(picked)
                        else {
                            shown = current
                            jelly.settle(current.coerceAtLeast(0).toFloat())
                        }
                    }
                }
            }
    ) {
        Box(Modifier.fillMaxSize().layerBackdrop(content)) {
            Box(Modifier.fillMaxSize().background(colors.track, CircleShape))
            if (shown >= 0) {
                Box(
                    Modifier
                        .padding(3.dp)
                        .fillMaxWidth(1f / options.size)
                        .height(34.dp)
                        .graphicsLayer {
                            translationX = size.width * jelly.position
                            alpha = 1f - held()
                            deform()
                        }
                        .background(if (colors.dark) Color(0xFF636368) else Color.White, CircleShape)
                )
            }
            Row(Modifier.padding(3.dp)) {
                options.forEachIndexed { i, (_, label) ->
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            // 触摸由整条统一处理，这里只供读屏使用
                            .semantics(mergeDescendants = true) {
                                role = Role.RadioButton
                                this.selected = i == shown
                                onClick { choose(i); true }
                            }
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (i == shown) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }
        if (shown >= 0) {
            Box(
                Modifier
                    .padding(3.dp)
                    .graphicsLayer {
                        translationX = size.width * jelly.position
                        // 静止时完全不显示，露出下面的白色滑块
                        alpha = (held() * 4f).coerceAtMost(1f)
                    }
                    .drawBackdrop(
                        backdrop = rememberCombinedBackdrop(card, content),
                        shape = { CircleShape },
                        effects = { lens(8.dp.toPx() * held(), 12.dp.toPx() * held(), chromaticAberration = true) },
                        highlight = { Highlight.Default.copy(alpha = held()) },
                        shadow = { Shadow(radius = 8.dp, color = Color.Black.copy(alpha = 0.12f), alpha = held()) },
                        innerShadow = { InnerShadow(radius = 6.dp * held(), alpha = held()) },
                        layerBlock = deform
                    )
                    .fillMaxWidth(1f / options.size)
                    .height(34.dp)
            )
        }
    }
}

/** 首页上的小按钮。 */
@Composable
fun GlassChip(label: String, @DrawableRes icon: Int, enabled: Boolean = true, onClick: () -> Unit) {
    GlassButton(onClick, enabled = enabled, height = 40.dp, contentPadding = PaddingValues(start = 12.dp, end = 16.dp)) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
