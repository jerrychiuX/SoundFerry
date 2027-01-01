package com.homepodplus.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.homepodplus.app.AppHaptics
import com.homepodplus.app.AppSettings
import com.homepodplus.app.BuildConfig
import com.homepodplus.app.CastController
import com.homepodplus.app.DetailedLogger
import com.homepodplus.app.LatencyProber
import com.homepodplus.app.LogText
import com.homepodplus.app.NowPlaying
import com.homepodplus.app.R
import com.homepodplus.app.SpeakerChannel
import com.homepodplus.app.ThemeMode
import com.homepodplus.app.UiStyle
import com.homepodplus.app.airplay.RaopSender.LatencyMode
import com.homepodplus.app.update.ReleaseInfo
import com.homepodplus.app.update.UpdateManager
import com.homepodplus.app.update.notesFor

enum class SettingsPage(@StringRes val title: Int) {
    MAIN(R.string.settings),
    SPEAKERS(R.string.page_speakers),
    PLAYBACK(R.string.page_playback),
    ADVANCED(R.string.page_advanced),
    DIAGNOSTICS(R.string.page_diagnostics),
    ABOUT(R.string.page_about),
    CREDITS(R.string.page_credits);

    val parent: SettingsPage?
        get() = when (this) {
            MAIN -> null
            CREDITS -> ABOUT
            else -> MAIN
        }
}

@Composable
fun SettingsScreen(
    page: SettingsPage,
    ui: CastController.UiState,
    onNavigate: (SettingsPage) -> Unit,
    onPickSpeaker: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    contentPadding: PaddingValues = PaddingValues()
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(contentPadding)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier
                .widthIn(max = 640.dp)
                .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 32.dp)
        ) {
            if (LocalGlass.current != null && page == SettingsPage.MAIN) {
                Text(stringResource(page.title), style = LargeTitle, modifier = Modifier.padding(start = 4.dp).semantics { heading() })
            }
            when (page) {
                SettingsPage.MAIN -> MainPage(ui, onNavigate)
                SettingsPage.SPEAKERS -> SpeakersPage(ui, onPickSpeaker)
                SettingsPage.PLAYBACK -> PlaybackPage(ui, onNavigate)
                SettingsPage.ADVANCED -> AdvancedPage(ui)
                SettingsPage.DIAGNOSTICS -> DiagnosticsPage(ui)
                SettingsPage.ABOUT -> AboutPage(ui, onNavigate)
                SettingsPage.CREDITS -> CreditsPage()
            }
        }
    }
}

@Composable
private fun MainPage(ui: CastController.UiState, onNavigate: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val settings by AppSettings.state.collectAsState()
    val dark = isAppInDarkTheme(settings)
    val update by UpdateManager.state.collectAsState()
    @Composable
    fun link(page: SettingsPage, subtitle: String, icon: Int) =
        linkRow(stringResource(page.title), subtitle, icon, R.drawable.ic_chevron_right) { onNavigate(page) }

    SettingsGroup(
        stringResource(R.string.tab_cast),
        listOf(
            link(
                SettingsPage.SPEAKERS,
                ui.dualConfig.activeSpeakers.joinToString(stringResource(R.string.list_separator)) { it.name }.ifEmpty { stringResource(R.string.not_selected) },
                R.drawable.ic_speaker
            ),
            link(
                SettingsPage.PLAYBACK,
                stringResource(R.string.playback_summary, latencyTitle(ui.latencyMode)),
                R.drawable.ic_volume
            ),
            link(SettingsPage.ADVANCED, stringResource(R.string.advanced_summary), R.drawable.ic_tune)
        )
    )
    SettingsGroup(
        stringResource(R.string.appearance),
        buildList {
            add(contentRow {
                Text(stringResource(R.string.ui_style))
                ChoiceGroup(
                    options = listOf(UiStyle.MATERIAL to stringResource(R.string.style_material), UiStyle.GLASS to stringResource(R.string.style_glass)),
                    selected = settings.uiStyle,
                    afterSliding = true,
                    // 用新风格自己的动效
                    onSelect = { style -> if (style != settings.uiStyle) revealTheme(context, style, 100) { AppSettings.setUiStyle(context, style) } }
                )
            })
            add(contentRow {
                Text(stringResource(R.string.theme))
                ChoiceGroup(
                    options = listOf(ThemeMode.SYSTEM to stringResource(R.string.theme_system), ThemeMode.LIGHT to stringResource(R.string.theme_light), ThemeMode.DARK to stringResource(R.string.theme_dark)),
                    selected = settings.themeMode,
                    afterSliding = true,
                    onSelect = { mode ->
                        // 跟随系统时，要等系统通知后才知道是深色还是浅色
                        val settle = if (mode == ThemeMode.SYSTEM) 200L else 50L
                        val apply = { AppSettings.setThemeMode(context, mode) }
                        // 深浅没有变化时不播放动效
                        if (willBeDark(context, mode) == dark) apply()
                        else revealTheme(context, settings.uiStyle, settle, fade = settings.uiStyle == UiStyle.GLASS, change = apply)
                    }
                )
            })
            // 液态玻璃固定用 iOS 配色
            if (supportsDynamicColor && settings.uiStyle == UiStyle.MATERIAL) {
                add(switchRow(stringResource(R.string.dynamic_color), checked = settings.dynamicColor) {
                    revealTheme(context, settings.uiStyle) { AppSettings.setDynamicColor(context, it) }
                })
            }
            if (Build.VERSION.SDK_INT >= 33) {
                add(linkRow(
                    stringResource(R.string.language), stringResource(R.string.language_hint),
                    trailingIcon = R.drawable.ic_chevron_right
                ) {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    )
                })
            }
        }
    )
    SettingsGroup(
        stringResource(R.string.support),
        listOf(
            link(SettingsPage.DIAGNOSTICS, stringResource(R.string.diagnostics_summary), R.drawable.ic_chart),
            link(
                SettingsPage.ABOUT,
                when (val u = update) {
                    is UpdateManager.State.Available -> stringResource(R.string.update_available, u.info.version)
                    is UpdateManager.State.Ready -> stringResource(R.string.update_downloaded)
                    else -> stringResource(R.string.version, BuildConfig.VERSION_NAME)
                },
                R.drawable.ic_info
            )
        )
    )
}

@Composable
private fun SpeakersPage(ui: CastController.UiState, onPickSpeaker: () -> Unit) {
    val config = ui.dualConfig
    val speakers = config.activeSpeakers
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    val multi = speakers.size > 1

    if (speakers.isNotEmpty()) {
        SettingsGroup(
            null,
            speakers.mapIndexed { i, s ->
                linkRow(
                    s.name,
                    s.host,
                    R.drawable.ic_speaker,
                    R.drawable.ic_edit
                ) { editingIndex = i }
            }
        )
    }
    Button(onClick = onPickSpeaker, enabled = !ui.streaming || ui.connected, modifier = Modifier.fillMaxWidth()) {
        Text(if (speakers.isEmpty()) stringResource(R.string.choose_speaker) else stringResource(R.string.change_speakers))
    }

    if (multi) {
        speakers.forEachIndexed { i, s ->
            fun edit(change: (com.homepodplus.app.SpeakerItemConfig) -> com.homepodplus.app.SpeakerItemConfig) =
                CastController.editConfig { c ->
                    c.copy(speakers = c.speakers.mapIndexed { idx, sp -> if (idx == i) change(sp) else sp })
                }
            SettingsGroup(
                s.name,
                listOf(contentRow {
                    ChoiceGroup(
                        listOf(
                            SpeakerChannel.STEREO to stringResource(R.string.channel_stereo),
                            SpeakerChannel.LEFT to stringResource(R.string.channel_left),
                            SpeakerChannel.RIGHT to stringResource(R.string.channel_right)
                        ),
                        s.channel,
                        { ch -> edit { it.copy(channel = ch) } }
                    )
                })
            )
        }
    }

    editingIndex?.let { i ->
        val s = config.speakers.getOrNull(i) ?: return@let
        SpeakerEditDialog(stringResource(R.string.edit_speaker), s, onDismiss = { editingIndex = null }) { edited ->
            CastController.editConfig { c ->
                c.copy(speakers = c.speakers.mapIndexed { idx, sp -> if (idx == i) edited else sp })
            }
            editingIndex = null
        }
    }
}

@Composable
private fun PlaybackPage(ui: CastController.UiState, onNavigate: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val config = ui.dualConfig
    SettingsGroup(
        stringResource(R.string.latency),
        LatencyMode.entries.map { mode ->
            val row: SettingRow = { shapes ->
                SegmentedListItem(
                    selected = ui.latencyMode == mode,
                    onClick = {
                        AppHaptics.tick(view)
                        if (mode != LatencyMode.CUSTOM) LatencyProber.stopProbing()
                        CastController.setLatencyMode(mode)
                    },
                    shapes = shapes,
                    colors = rowColors(),
                    leadingContent = { RadioButton(selected = ui.latencyMode == mode, onClick = null) },
                    supportingContent = { Text(latencyHint(mode)) }
                ) { Text("${latencyTitle(mode)} · ${latencyDelay(mode, ui.customLatencyMs)}") }
            }
            row
        }
    )
    if (ui.latencyMode == LatencyMode.CUSTOM) {
        SettingsGroup(
            stringResource(R.string.fast_mode),
            listOf(
                sliderRow(
                    stringResource(R.string.target_latency), ui.customLatencyMs.toFloat(), 80f..240f, { stringResource(R.string.ms_value, it) },
                    subtitle = stringResource(R.string.target_latency_hint)
                ) { CastController.setCustomLatencyMs(it.toInt()) },
                linkRow(stringResource(R.string.measure_link), trailingIcon = R.drawable.ic_chevron_right) {
                    onNavigate(SettingsPage.DIAGNOSTICS)
                }
            )
        )
    }
    SettingsGroup(
        stringResource(R.string.volume),
        listOf(
            switchRow(
                stringResource(R.string.volume_keys), stringResource(R.string.volume_keys_hint), config.hardwareVolControl
            ) { on -> CastController.editConfig { it.copy(hardwareVolControl = on) } },
            sliderRow(
                stringResource(R.string.start_volume), config.defaultVolume, 0f..100f, { "$it%" },
                subtitle = stringResource(R.string.start_volume_hint)
            ) { v ->
                CastController.editConfig { it.copy(defaultVolume = v) }
                if (!ui.streaming) CastController.setVolume(v)
            }
        )
    )
    val app by AppSettings.state.collectAsState()
    // 从系统设置返回时重新检查
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val songAccess = remember(lifecycle) { NowPlaying.hasAccess(context) }
    SettingsGroup(
        stringResource(R.string.song_info_group),
        listOf(
            switchRow(
                stringResource(R.string.song_info), stringResource(R.string.song_info_hint), app.songInfo && songAccess
            ) { on ->
                AppSettings.setSongInfo(context, on)
                if (on && !songAccess) runCatching { context.startActivity(NowPlaying.accessSettings(context)) }
            }
        )
    )
    if (app.songInfo && songAccess) {
        SettingsGroup(
            stringResource(R.string.experimental),
            listOf(
                switchRow(
                    stringResource(R.string.homepod_volume), stringResource(R.string.homepod_volume_hint), app.homePodVolume
                ) { AppSettings.setHomePodVolume(context, it) }
            )
        )
    }
    SettingsGroup(
        stringResource(R.string.notification),
        listOf(
            switchRow(
                stringResource(R.string.notif_volume), stringResource(R.string.notif_volume_hint), config.showPersistentNotification
            ) { on -> CastController.editConfig { it.copy(showPersistentNotification = on) } }
        )
    )
}

@Composable
private fun AdvancedPage(ui: CastController.UiState) {
    val context = LocalContext.current
    val view = LocalView.current
    val config = ui.dualConfig
    SettingsGroup(
        stringResource(R.string.weak_network),
        listOf(
            switchRow(stringResource(R.string.redundancy), stringResource(R.string.redundancy_hint), ui.robustMode) {
                CastController.setRobustMode(it)
            },
            switchRow(stringResource(R.string.lossless), stringResource(R.string.lossless_hint), ui.alacOn) { CastController.setAlac(it) }
        )
    )
    SettingsGroup(
        stringResource(R.string.long_playback),
        buildList {
            add(switchRow(stringResource(R.string.scheduled_reconnect), stringResource(R.string.scheduled_reconnect_hint), config.autoReconnectEnabled) { on ->
                CastController.editConfig { it.copy(autoReconnectEnabled = on) }
            })
            if (config.autoReconnectEnabled) {
                add(contentRow {
                    Text(stringResource(R.string.reconnect_every, config.autoReconnectMinutes))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        listOf(30, 45, 50, 60, 90, 120).forEach { m ->
                            FilterChip(
                                selected = config.autoReconnectMinutes == m,
                                onClick = {
                                    AppHaptics.tick(view)
                                    CastController.editConfig { it.copy(autoReconnectMinutes = m) }
                                },
                                label = { Text("$m") }
                            )
                        }
                    }
                })
            }
        }
    )
    SettingsGroup(
        stringResource(R.string.test),
        listOf(
            linkRow(
                if (ui.testToneOn) stringResource(R.string.tone_stop) else stringResource(R.string.tone_play),
                if (ui.connected) stringResource(R.string.tone_hint) else stringResource(R.string.tone_unavailable),
                enabled = ui.connected
            ) { CastController.toggleTestTone(context) }
        )
    )
}

@Composable
private fun DiagnosticsPage(ui: CastController.UiState) {
    val context = LocalContext.current
    val view = LocalView.current
    val prober by LatencyProber.state.collectAsState()
    val logger by DetailedLogger.state.collectAsState()
    val target = ui.dualConfig.activeSpeakers.firstOrNull()

    SettingsGroup(
        stringResource(R.string.network_latency),
        buildList {
            add(contentRow {
                LatencyChart(
                    points = prober.historyPoints,
                    probing = prober.isProbing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                )
                if (prober.isProbing) {
                    OutlinedButton(onClick = { LatencyProber.stopProbing() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.measure_stop)) }
                } else {
                    FilledTonalButton(
                        // 没有真实目标时测量结果没有意义
                        enabled = target != null,
                        onClick = {
                            AppHaptics.tick(view)
                            target?.let { LatencyProber.startProbing(it.host, it.port) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (target != null) stringResource(R.string.measure_start, target.name) else stringResource(R.string.choose_first)) }
                }
            })
            if (prober.historyPoints.isNotEmpty()) {
                listOf(
                    Triple(stringResource(R.string.result_lower), prober.p50Ms, stringResource(R.string.result_lower_hint)),
                    Triple(stringResource(R.string.result_recommended), prober.p90Ms, stringResource(R.string.result_recommended_hint)),
                    Triple(stringResource(R.string.result_stable), prober.p99Ms, stringResource(R.string.result_stable_hint))
                ).forEach { (label, ms, hint) ->
                    add(linkRow("$label · ${stringResource(R.string.ms_value, ms)}", hint) {
                        CastController.setCustomLatencyMs(ms)
                        CastController.setLatencyMode(LatencyMode.CUSTOM)
                        Toast.makeText(context, context.getString(R.string.fast_mode_set, ms), Toast.LENGTH_SHORT).show()
                    })
                }
            }
        }
    )
    SettingsGroup(
        stringResource(R.string.detailed_log),
        listOf(
            contentRow {
                Text(
                    if (logger.isRecording) stringResource(R.string.recording_left, formatClock(logger.remainingSeconds.toLong()))
                    else stringResource(R.string.recording_intro)
                )
                Text(
                    stringResource(R.string.recording_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        AppHaptics.confirm(view)
                        if (logger.isRecording) DetailedLogger.stopRecording(context) else DetailedLogger.startRecording(context)
                    }) { Text(if (logger.isRecording) stringResource(R.string.recording_stop) else stringResource(R.string.recording_start)) }
                    OutlinedButton(
                        enabled = logger.savedSessions.isNotEmpty(),
                        onClick = { DetailedLogger.shareZip(context) }
                    ) { Text(stringResource(R.string.export_logs, logger.savedSessions.size)) }
                }
            }
        )
    )
    SettingsGroup(
        stringResource(R.string.run_log),
        listOf(contentRow {
            Text(
                ui.logs.takeLast(40).joinToString("\n") { LogText.localized(context, it) }.ifEmpty { stringResource(R.string.log_empty) },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
            )
            Row {
                TextButton(
                    enabled = ui.logs.isNotEmpty(),
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("log", ui.logs.joinToString("\n") { LogText.localized(context, it) }))
                        Toast.makeText(context, context.getString(R.string.log_copied), Toast.LENGTH_SHORT).show()
                    }
                ) { Text(stringResource(R.string.copy)) }
                TextButton(enabled = ui.logs.isNotEmpty(), onClick = { CastController.clearLogs() }) { Text(stringResource(R.string.clear)) }
            }
        })
    )
}

@Composable
private fun AboutPage(ui: CastController.UiState, onNavigate: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val settings by AppSettings.state.collectAsState()
    val update by UpdateManager.state.collectAsState()
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    SettingsGroup(
        stringResource(R.string.updates),
        listOf(
            contentRow { UpdatePanel(update, ui.streaming, ::open) },
            switchRow(stringResource(R.string.auto_update), stringResource(R.string.auto_update_hint), settings.autoCheckUpdate) {
                AppSettings.setAutoCheckUpdate(context, it)
            }
        )
    )
    SettingsGroup(
        stringResource(R.string.about),
        listOf(
            linkRow(stringResource(R.string.source_code), BuildConfig.UPDATE_REPO, trailingIcon = R.drawable.ic_chevron_right) {
                open("https://github.com/${BuildConfig.UPDATE_REPO}")
            },
            linkRow(
                stringResource(R.string.page_credits), stringResource(R.string.credits_summary),
                trailingIcon = R.drawable.ic_chevron_right
            ) { onNavigate(SettingsPage.CREDITS) }
        )
    )
    Text(
        stringResource(R.string.trademark),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

private class Credit(val name: String, @StringRes val note: Int, val url: String)

private val CREDITS = listOf(
    R.string.credits_based_on to listOf(
        Credit("HomePod-Plus", R.string.credit_homepod_plus, "https://github.com/M-Pennn/HomePod-Plus"),
        Credit("AirBridge", R.string.credit_airbridge, "https://github.com/kerrybob46644-commits/AirBridge")
    ),
    R.string.credits_inspired to listOf(
        Credit("home-pod-link", R.string.credit_home_pod_link, "https://gitee.com/hello_unibody/home-pod-link")
    ),
    R.string.credits_protocol to listOf(
        Credit("airplay2-sender-cpp", R.string.credit_airplay2_sender, "https://github.com/akustikrausch/airplay2-sender-cpp"),
        Credit("pair_ap", R.string.credit_pair_ap, "https://github.com/ejurgensen/pair_ap"),
        Credit("pyatv", R.string.credit_pyatv, "https://github.com/postlund/pyatv"),
        Credit("OwnTone", R.string.credit_owntone, "https://github.com/owntone/owntone-server"),
        Credit("FFmpeg", R.string.credit_ffmpeg, "https://github.com/FFmpeg/FFmpeg")
    ),
    R.string.credits_libraries to listOf(
        Credit("AndroidLiquidGlass", R.string.credit_glass, "https://github.com/Kyant0/AndroidLiquidGlass"),
    Credit("AndroidX · Jetpack Compose", R.string.credit_androidx, "https://github.com/androidx/androidx"),
        Credit("Material Symbols", R.string.credit_androidx, "https://github.com/google/material-design-icons"),
        Credit("Bouncy Castle", R.string.credit_bouncycastle, "https://github.com/bcgit/bc-java")
    )
)

@Composable
private fun CreditsPage() {
    val context = LocalContext.current
    CREDITS.forEach { (title, credits) ->
        SettingsGroup(
            stringResource(title),
            credits.map { c ->
                linkRow(c.name, stringResource(c.note), trailingIcon = R.drawable.ic_chevron_right) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.url)))
                }
            }
        )
    }
    Text(
        stringResource(R.string.credits_license),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun UpdatePanel(state: UpdateManager.State, streaming: Boolean, open: (String) -> Unit) {
    val context = LocalContext.current
    val info: ReleaseInfo? = when (state) {
        is UpdateManager.State.Available -> state.info
        is UpdateManager.State.Downloading -> state.info
        is UpdateManager.State.Ready -> state.info
        is UpdateManager.State.Failed -> state.info
        else -> null
    }
    Text(
        if (info != null) stringResource(R.string.new_version, info.version) else stringResource(R.string.version, BuildConfig.VERSION_NAME),
        style = MaterialTheme.typography.titleLarge
    )
    if (info != null) {
        if (info.notes.isNotEmpty()) {
            Text(
                notesFor(info.notes, LocalConfiguration.current.locales[0].language),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .heightIn(max = 240.dp)
                    .verticalScroll(rememberScrollState())
            )
        }
        TextButton(onClick = { open(info.pageUrl) }) { Text(stringResource(R.string.view_on_github)) }
    }
    when (state) {
        UpdateManager.State.Idle, UpdateManager.State.UpToDate -> {
            if (state == UpdateManager.State.UpToDate) Text(stringResource(R.string.up_to_date))
            FilledTonalButton(onClick = { UpdateManager.check(context) }) { Text(stringResource(R.string.check_update)) }
        }
        UpdateManager.State.Checking -> {
            Text(stringResource(R.string.checking_update))
            LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        }
        is UpdateManager.State.Available ->
            Button(onClick = { UpdateManager.download(context, state.info) }) {
                Text(stringResource(R.string.download_size, "%.1f".format(state.info.apkSize / 1048576f)))
            }
        is UpdateManager.State.Downloading -> {
            Text(stringResource(R.string.downloading, (state.progress * 100).toInt()))
            LinearWavyProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = { UpdateManager.cancelDownload() }) { Text(stringResource(R.string.cancel_download)) }
        }
        is UpdateManager.State.Ready -> {
            if (streaming) Text(stringResource(R.string.install_stops_cast), color = MaterialTheme.colorScheme.error)
            Button(onClick = { UpdateManager.install(context, state.file) }) { Text(stringResource(R.string.install)) }
        }
        is UpdateManager.State.Failed -> {
            Text(stringResource(state.message), color = MaterialTheme.colorScheme.error)
            FilledTonalButton(onClick = {
                state.info?.let { UpdateManager.download(context, it) } ?: UpdateManager.check(context)
            }) { Text(stringResource(R.string.retry)) }
        }
    }
}
