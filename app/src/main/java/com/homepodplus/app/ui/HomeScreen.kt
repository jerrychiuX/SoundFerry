package com.homepodplus.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.homepodplus.app.AppHaptics
import com.homepodplus.app.CastController
import com.homepodplus.app.R
import com.homepodplus.app.update.ReleaseInfo
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    ui: CastController.UiState,
    update: ReleaseInfo?,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPickSpeaker: () -> Unit,
    onAllowLocalNetwork: () -> Unit,
    onOpenLatency: () -> Unit,
    onOpenUpdate: () -> Unit,
    onSkipUpdate: (ReleaseInfo) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val busy = ui.streaming || ui.connecting
    val names = if (busy && ui.targetNames.isNotEmpty()) ui.targetNames else ui.dualConfig.activeSpeakers.map { it.name }
    val configured = ui.dualConfig.isConfigured
    val error = if (busy) null else explainError(ui.lastError, rememberReadiness())

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // 内容不足一屏时撑满，让主按钮留在拇指区；横屏或大字体时可滚动
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .widthIn(max = 560.dp)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (update != null) UpdateBanner(update, onOpenUpdate) { onSkipUpdate(update) }
                AnimatedVisibility(visible = error != null) {
                    if (error != null) ErrorCard(error, onPickSpeaker, onStart, onAllowLocalNetwork)
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(vertical = 24.dp)
            ) {
                // 有提示卡片时让出空间，主按钮才不会被挤出屏幕
                if (error == null) {
                    CastEmblem(live = ui.connected, connecting = busy && !ui.connected)
                    Spacer(Modifier.size(28.dp))
                }
                Text(
                    text = names.joinToString(stringResource(R.string.list_separator)).ifEmpty { stringResource(R.string.no_speaker_title) },
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = when {
                        ui.connected -> stringResource(R.string.status_casting)
                        busy && ui.pinPrompt != null ->
                            stringResource(if (ui.pinPrompt.password) R.string.status_wait_password else R.string.status_wait_pin)
                        busy -> stringResource(R.string.status_connecting)
                        configured -> stringResource(R.string.status_ready)
                        else -> stringResource(R.string.no_speaker_hint)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (ui.connected) LocalStatusColors.current.live else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                if (ui.connected) {
                    Text(
                        text = formatClock(ui.currentDurationSeconds),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (ui.connected && ui.silent) {
                    Spacer(Modifier.size(12.dp))
                    Text(
                        text = stringResource(R.string.no_sound_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.size(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (names.isNotEmpty()) {
                        AssistChip(
                            onClick = onPickSpeaker,
                            // 握手期间切换会打断 PIN 输入
                            enabled = !busy || ui.connected,
                            label = { Text(stringResource(R.string.switch_speaker)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_speaker), null, Modifier.size(18.dp)) }
                        )
                    }
                    AssistChip(
                        onClick = onOpenLatency,
                        label = {
                            Text("${latencyTitle(ui.latencyMode)} · ${latencyDelay(ui.latencyMode, ui.customLatencyMs)}")
                        },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_tune), null, Modifier.size(18.dp)) }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                VolumeCard(ui.volume)
                Button(
                    onClick = {
                        AppHaptics.confirm(view)
                        when {
                            busy -> onStop()
                            configured -> onStart()
                            else -> onPickSpeaker()
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = if (busy) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    } else ButtonDefaults.buttonColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                ) {
                    Icon(
                        painterResource(
                            when {
                                busy -> R.drawable.ic_stop
                                configured -> R.drawable.ic_play
                                else -> R.drawable.ic_speaker
                            }
                        ),
                        contentDescription = null
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            ui.connected -> stringResource(R.string.stop_cast)
                            busy -> stringResource(R.string.cancel_connect)
                            configured -> stringResource(R.string.start_cast)
                            else -> stringResource(R.string.choose_speaker)
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

/** 投送状态图形：待机为静止的圆角形，连接中外圈波动，投送中变绿并缓慢旋转。 */
@Composable
private fun CastEmblem(live: Boolean, connecting: Boolean) {
    val status = LocalStatusColors.current
    val container by animateColorAsState(
        if (live) status.liveContainer else MaterialTheme.colorScheme.primaryContainer, label = "container"
    )
    val content by animateColorAsState(
        if (live) status.onLiveContainer else MaterialTheme.colorScheme.onPrimaryContainer, label = "content"
    )
    val scale by animateFloatAsState(
        if (live) 1f else 0.88f, MaterialTheme.motionScheme.slowSpatialSpec(), label = "scale"
    )
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(184.dp)) {
        if (connecting) CircularWavyProgressIndicator(modifier = Modifier.size(184.dp))
        // 只在投送时运行动画，待机不耗电
        val angle = if (live) {
            val spin = rememberInfiniteTransition(label = "spin")
            spin.animateFloat(
                0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Restart), label = "angle"
            )
        } else null
        Box(
            Modifier
                .size(152.dp)
                .graphicsLayer {
                    rotationZ = angle?.value ?: 0f
                    scaleX = scale
                    scaleY = scale
                }
                .background(container, MaterialShapes.Cookie9Sided.toShape())
        )
        Icon(
            painterResource(R.drawable.ic_boat),
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(64.dp)
        )
    }
}

@Composable
private fun VolumeCard(volume: Float) {
    val volumeLabel = stringResource(R.string.volume)
    val view = LocalView.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Icon(painterResource(R.drawable.ic_volume), contentDescription = null)
            Slider(
                value = volume,
                onValueChange = {
                    if (it.roundToInt() != volume.roundToInt()) AppHaptics.tick(view)
                    CastController.setVolume(it)
                },
                valueRange = 0f..100f,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = volumeLabel }
            )
            Text(
                "${volume.roundToInt()}%",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 48.dp)
            )
        }
    }
}

@Composable
private fun ErrorCard(
    error: ErrorText,
    onPickSpeaker: () -> Unit,
    onRetry: () -> Unit,
    onAllowLocalNetwork: () -> Unit
) {
    val context = LocalContext.current
    val textColors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        ),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
                Text(
                    stringResource(error.title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp)
                )
                IconButton(onClick = { CastController.dismissError() }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.dismiss_notice))
                }
            }
            Text(stringResource(error.hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.align(Alignment.End)) {
                if (error.action != ErrorAction.CHOOSE_SPEAKER) {
                    TextButton(
                        colors = textColors,
                        onClick = {
                            when (error.action) {
                                ErrorAction.WIFI -> openWifiSettings(context)
                                ErrorAction.PERMISSION -> onAllowLocalNetwork()
                                ErrorAction.ACCESS_STEPS -> CastController.triggerAccessDeniedAlert()
                                else -> onRetry()
                            }
                        }
                    ) {
                        Text(
                            stringResource(
                                when (error.action) {
                                    ErrorAction.WIFI -> R.string.connect
                                    ErrorAction.PERMISSION -> R.string.allow
                                    ErrorAction.ACCESS_STEPS -> R.string.show_steps
                                    else -> R.string.try_again_cast
                                }
                            )
                        )
                    }
                }
                TextButton(onClick = onPickSpeaker, colors = textColors) { Text(stringResource(R.string.rechoose_speaker)) }
            }
        }
    }
}

@Composable
private fun UpdateBanner(info: ReleaseInfo, onOpen: () -> Unit, onSkip: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 4.dp, bottom = 6.dp)
        ) {
            Text(
                stringResource(R.string.new_version, info.version),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(onClick = onOpen) { Text(stringResource(R.string.view)) }
            IconButton(onClick = onSkip) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.skip_version))
            }
        }
    }
}
