package com.homepodplus.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.homepodplus.app.AppHaptics
import com.homepodplus.app.R

@Composable
fun AppNavBar(inSettings: Boolean, onCast: () -> Unit, onSettings: () -> Unit) {
    if (LocalGlass.current != null) return GlassNavBar(inSettings, onCast, onSettings)
    val view = LocalView.current
    var castTaps by remember { mutableIntStateOf(0) }
    var settingsTaps by remember { mutableIntStateOf(0) }
    ShortNavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        ShortNavigationBarItem(
            selected = !inSettings,
            onClick = {
                AppHaptics.tick(view)
                castTaps++
                onCast()
            },
            icon = {
                NavIcon(R.drawable.ic_nav_cast, R.drawable.ic_nav_cast_filled, !inSettings, castTaps) { t ->
                    scaleX = 0.7f + 0.3f * t
                    scaleY = scaleX
                }
            },
            label = { Text(stringResource(R.string.tab_cast)) }
        )
        ShortNavigationBarItem(
            selected = inSettings,
            onClick = {
                AppHaptics.tick(view)
                settingsTaps++
                onSettings()
            },
            icon = {
                // 齿轮每 60° 重合一次，转完正好回到原样
                NavIcon(R.drawable.ic_nav_settings, R.drawable.ic_nav_settings_filled, inSettings, settingsTaps) { t ->
                    rotationZ = 60f * t
                }
            },
            label = { Text(stringResource(R.string.settings)) }
        )
    }
}

/** 选中时由线框过渡为实心；每次点按让 [motion] 的参数从 0 弹到 1。 */
@Composable
private fun NavIcon(
    @DrawableRes outlined: Int,
    @DrawableRes filled: Int,
    selected: Boolean,
    taps: Int,
    motion: GraphicsLayerScope.(Float) -> Unit
) {
    val fill by animateFloatAsState(
        if (selected) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "fill"
    )
    val progress = remember { Animatable(1f) }
    LaunchedEffect(taps) {
        if (taps == 0) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
    }
    Box(Modifier.graphicsLayer { motion(progress.value) }) {
        // 线框要同时淡出，否则会填掉实心图标的镂空
        Icon(painterResource(outlined), contentDescription = null, modifier = Modifier.graphicsLayer { alpha = 1f - fill })
        Icon(painterResource(filled), contentDescription = null, modifier = Modifier.graphicsLayer { alpha = fill })
    }
}
