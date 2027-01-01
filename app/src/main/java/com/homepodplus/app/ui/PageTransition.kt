package com.homepodplus.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset

internal enum class PageMotion { TAB, FORWARD, BACK }

/** null 是投送页。点标签是平级切换；进入子页前进，返回上级后退。 */
internal fun pageMotion(from: SettingsPage?, to: SettingsPage?): PageMotion {
    if (to == null || (from == null && to == SettingsPage.MAIN)) return PageMotion.TAB
    return if (pageDepth(to) >= pageDepth(from)) PageMotion.FORWARD else PageMotion.BACK
}

private fun pageDepth(page: SettingsPage?): Int = generateSequence(page) { it.parent }.count()

/** 页面切换的过渡动画；液态玻璃风格像 iOS 那样整页推入，Material 风格是小幅位移加淡入淡出。 */
@Composable
internal fun AnimatedPage(page: SettingsPage?, modifier: Modifier = Modifier, content: @Composable (SettingsPage?) -> Unit) {
    val glass = LocalGlass.current != null
    AnimatedContent(
        targetState = page,
        modifier = modifier,
        transitionSpec = {
            when (val motion = pageMotion(initialState, targetState)) {
                PageMotion.TAB -> ContentTransform(
                    fadeIn(tween(220, delayMillis = 70)) + scaleIn(tween(290, easing = Emphasized), initialScale = 0.96f),
                    fadeOut(tween(90)),
                    sizeTransform = null
                )
                else -> {
                    val side = if (motion == PageMotion.FORWARD) 1 else -1
                    if (glass) {
                        val push = spring(Spring.DampingRatioNoBouncy, 380f, IntOffset.VisibilityThreshold)
                        ContentTransform(
                            slideInHorizontally(push) { it * side } + fadeIn(tween(200)),
                            slideOutHorizontally(push) { -it * side / 2 } + fadeOut(tween(180)),
                            sizeTransform = null
                        )
                    } else {
                        ContentTransform(
                            slideInHorizontally(tween(350, easing = Emphasized)) { it / 6 * side } + fadeIn(tween(210, delayMillis = 70)),
                            slideOutHorizontally(tween(350, easing = Emphasized)) { -it / 6 * side } + fadeOut(tween(90)),
                            sizeTransform = null
                        )
                    }
                }
            }
        },
        label = "page"
    ) { content(it) }
}

private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
