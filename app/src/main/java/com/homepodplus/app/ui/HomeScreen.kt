package com.homepodplus.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.homepodplus.app.AppHaptics
import com.homepodplus.app.CastController
import com.homepodplus.app.DualConfig
import com.homepodplus.app.SpeakerLinks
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
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    /** 液态玻璃风格下，内容要从标题栏和标签栏下面穿过。 */
    contentPadding: PaddingValues = PaddingValues()
) {
    val view = LocalView.current
    val busy = ui.streaming || ui.connecting
    val names = if (busy && ui.targetNames.isNotEmpty()) ui.targetNames else ui.dualConfig.activeSpeakers.map { it.name }
    val configured = ui.dualConfig.isConfigured
    // 多台音箱的音量滑块要占不少高度
    val compact = ui.dualConfig.activeSpeakers.size > 1
    val needSpeaker = !configured && !busy
    val glass = LocalGlass.current != null
    val error = if (busy) null else explainError(ui.lastError, rememberReadiness())

    Column(modifier = modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            // 内容多时只滚动这一部分
            Column(
                modifier = Modifier
                    .verticalScroll(scroll)
                    .heightIn(min = maxHeight)
                    .widthIn(max = 560.dp)
                    .padding(top = contentPadding.calculateTopPadding(), bottom = if (needSpeaker) 0.dp else contentPadding.calculateBottomPadding())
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
                    modifier = Modifier.padding(vertical = if (compact) 12.dp else 24.dp)
                ) {
                    // 有提示卡片时让出空间
                    if (error == null) {
                        CastEmblem(
                            live = ui.connected,
                            connecting = busy && !ui.connected,
                            size = if (compact) 148.dp else 184.dp,
                            clickLabel = stringResource(
                                when {
                                    ui.connected -> R.string.stop_cast
                                    configured -> R.string.start_cast
                                    else -> R.string.choose_speaker
                                }
                            )
                        ) {
                            AppHaptics.confirm(view)
                            when {
                                ui.connected -> onStop()
                                configured -> onStart()
                                else -> onPickSpeaker()
                            }
                        }
                        Spacer(Modifier.size(if (compact) 20.dp else 28.dp))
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
                        val latency = "${latencyTitle(ui.latencyMode)} · ${latencyDelay(ui.latencyMode, ui.customLatencyMs)}"
                        if (glass) {
                            if (names.isNotEmpty()) {
                                GlassChip(stringResource(R.string.switch_speaker), R.drawable.ic_speaker, !busy || ui.connected, onPickSpeaker)
                            }
                            GlassChip(latency, R.drawable.ic_tune, onClick = onOpenLatency)
                            return@Row
                        }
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
                            label = { Text(latency) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_tune), null, Modifier.size(18.dp)) }
                        )
                    }
                }

                VolumeCard(ui.volume, ui.dualConfig, if (ui.connected) ui.lostSpeakers else emptyMap())
            }
        }
        // 投送按钮在标题栏；还没选音箱时，先引导去选
        if (needSpeaker) {
            Button(
                onClick = {
                    AppHaptics.confirm(view)
                    onPickSpeaker()
                },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp + contentPadding.calculateBottomPadding())
                    .heightIn(min = 56.dp)
            ) {
                Icon(painterResource(R.drawable.ic_speaker), contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.choose_speaker), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** 标题栏右侧的开始、取消、停止按钮。 */
@Composable
fun CastButton(ui: CastController.UiState, onStart: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val busy = ui.streaming || ui.connecting
    if (!busy && !ui.dualConfig.isConfigured) return
    val description = stringResource(
        when {
            ui.connected -> R.string.stop_cast
            busy -> R.string.cancel_connect
            else -> R.string.start_cast
        }
    )
    val content: @Composable RowScope.() -> Unit = {
        Icon(
            painterResource(if (busy) R.drawable.ic_stop else R.drawable.ic_play),
            contentDescription = null,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(
                when {
                    ui.connected -> R.string.stop_short
                    busy -> R.string.cancel
                    else -> R.string.start_short
                }
            )
        )
    }
    val onClick = {
        AppHaptics.confirm(view)
        if (busy) onStop() else onStart()
    }
    if (LocalGlass.current != null) {
        val scheme = MaterialTheme.colorScheme
        return GlassButton(
            onClick,
            modifier = modifier.semantics { contentDescription = description },
            tint = (if (busy) scheme.error else scheme.primary).copy(alpha = 0.88f),
            contentColor = scheme.onPrimary,
            contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
            content = content
        )
    }
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        colors = if (busy) {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            )
        } else ButtonDefaults.buttonColors(),
        contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
        modifier = modifier.semantics { contentDescription = description },
        content = content
    )
}

@Composable
private fun VolumeCard(volume: Float, config: DualConfig, lost: Map<Int, SpeakerLinks.Link>) {
    val context = LocalContext.current
    val speakers = config.activeSpeakers
    val glass = LocalGlass.current != null
    Card(
        colors = if (glass) CardDefaults.cardColors(Color.Transparent, MaterialTheme.colorScheme.onSurface)
        else CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (glass) Modifier.glass(RoundedCornerShape(34.dp)) else Modifier)
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(painterResource(R.drawable.ic_volume), contentDescription = null)
                VolumeSlider(stringResource(R.string.volume), volume, onChange = CastController::setVolume)
            }
            // 多台音箱时，上面是总音量，下面逐台单独调
            if (speakers.size > 1) {
                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                speakers.forEachIndexed { i, s ->
                    Text(
                        s.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = if (i == 0) 0.dp else 6.dp)
                    )
                    val link = lost[i]
                    if (link != null) {
                        val reconnecting = link == SpeakerLinks.Link.RECONNECTING
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(
                                    when (link) {
                                        SpeakerLinks.Link.RECONNECTING -> R.string.speaker_reconnecting
                                        SpeakerLinks.Link.BUSY -> R.string.speaker_busy
                                        else -> R.string.speaker_lost
                                    }
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }
                            )
                            TextButton(onClick = { CastController.reconnectSpeaker(context, i) }, enabled = !reconnecting) {
                                Text(stringResource(R.string.reconnect))
                            }
                        }
                        return@forEachIndexed
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        VolumeSlider(
                            s.name,
                            config.calculateVolume(i, volume),
                            onChange = { CastController.setSpeakerVolume(i, it) },
                            onDone = CastController::saveSpeakerVolumes
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.VolumeSlider(label: String, volume: Float, onChange: (Float) -> Unit, onDone: () -> Unit = {}) {
    val view = LocalView.current
    AppSlider(
        value = volume,
        onValueChange = {
            if (it.roundToInt() != volume.roundToInt()) AppHaptics.tick(view)
            onChange(it)
        },
        onValueChangeFinished = onDone,
        valueRange = 0f..100f,
        modifier = Modifier
            .weight(1f)
            .semantics { contentDescription = label }
    )
    Text(
        "${volume.roundToInt()}%",
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.End,
        modifier = Modifier.widthIn(min = 48.dp)
    )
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
