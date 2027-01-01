package com.homepodplus.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.homepodplus.app.AppSettings
import com.homepodplus.app.CastController
import com.homepodplus.app.DetailedLogger
import com.homepodplus.app.R
import com.homepodplus.app.update.UpdateManager
import kotlinx.coroutines.launch

@Composable
fun AppRoot(onStartCast: () -> Unit, onAllowLocalNetwork: () -> Unit, onAllowNotifications: () -> Unit) {
    val context = LocalContext.current
    val ui by CastController.state.collectAsState()
    val updateState by UpdateManager.state.collectAsState()
    val skipped by UpdateManager.skipped.collectAsState()
    val logger by DetailedLogger.state.collectAsState()

    // null 为投送页；rememberSaveable 保证切换主题或旋转后留在原页面
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var explainingShare by rememberSaveable { mutableStateOf(false) }
    val settings by AppSettings.state.collectAsState()

    if (!settings.setupDone && !ui.dualConfig.isConfigured) {
        SetupScreen(
            onAllowLocalNetwork = onAllowLocalNetwork,
            onAllowNotifications = onAllowNotifications,
            onPickSpeaker = {
                AppSettings.finishSetup(context)
                picking = true
            },
            onSkip = { AppSettings.finishSetup(context) }
        )
        return
    }

    BackHandler(enabled = page != null) {
        page = page?.parent
    }

    val inSettings = page != null
    // 每个页面各自保留滚动位置和标题折叠状态，返回时停在原处
    val homeScroll = rememberScrollState()
    val scrolls = SettingsPage.entries.associateWith { key(it) { rememberScrollState() } }
    val bars = SettingsPage.entries.associateWith { key(it) { rememberTopAppBarState() } }
    val scope = rememberCoroutineScope()
    val open = { to: SettingsPage ->
        // 进入子页时从顶部开始
        if (pageMotion(page, to) == PageMotion.FORWARD) {
            scope.launch { scrolls.getValue(to).scrollTo(0) }
            bars.getValue(to).run { heightOffset = 0f; contentOffset = 0f }
        }
        page = to
    }

    val startCast = { if (settings.shareExplained) onStartCast() else explainingShare = true }

    val recording: @Composable () -> Unit = {
        if (logger.isRecording) {
            TextButton(onClick = { DetailedLogger.stopRecording(context) }) {
                Text(
                    stringResource(R.string.recording_banner, formatClock(logger.remainingSeconds.toLong())),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
    val bottomBar: @Composable () -> Unit = {
        AppNavBar(inSettings, onCast = { page = null }, onSettings = { open(SettingsPage.MAIN) })
    }
    val pageContent: @Composable (SettingsPage?, Modifier, PaddingValues) -> Unit = { current, content, inner ->
        if (current == null) {
            HomeScreen(
                ui = ui,
                update = (updateState as? UpdateManager.State.Available)?.info?.takeIf { it.version != skipped },
                onStart = startCast,
                onStop = { CastController.stop(context) },
                onPickSpeaker = { picking = true },
                onAllowLocalNetwork = onAllowLocalNetwork,
                onOpenLatency = { open(SettingsPage.PLAYBACK) },
                onOpenUpdate = { open(SettingsPage.ABOUT) },
                onSkipUpdate = { UpdateManager.skip(context, it.version) },
                modifier = content,
                scroll = homeScroll,
                contentPadding = inner
            )
        } else {
            SettingsScreen(current, ui, open, { picking = true }, content, scrolls.getValue(current), inner)
        }
    }

    if (LocalGlass.current != null) {
        GlassPage(
            title = stringResource(page?.title ?: R.string.app_name),
            home = !inSettings,
            live = ui.connected,
            largeTitle = page == SettingsPage.MAIN,
            scroll = page?.let { scrolls.getValue(it) } ?: homeScroll,
            onBack = page?.takeIf { it != SettingsPage.MAIN }?.let { { page = it.parent } },
            actions = {
                AnimatedVisibility(!inSettings, enter = fadeIn(), exit = fadeOut()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        recording()
                        CastButton(ui, onStart = startCast, onStop = { CastController.stop(context) })
                    }
                }
            },
            bottomBar = bottomBar
        ) { inner -> AnimatedPage(page) { pageContent(it, Modifier, inner) } }
    } else Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = WindowInsets(0),
        bottomBar = bottomBar
    ) { outer ->
        AnimatedPage(page, Modifier.padding(outer).consumeWindowInsets(outer)) { current ->
            val scroll = current?.let { TopAppBarDefaults.exitUntilCollapsedScrollBehavior(bars.getValue(it)) }
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (scroll != null) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier),
                // 与系统设置一致：页面用 surfaceContainer，卡片用 surfaceBright
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                topBar = {
                    val barColors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                    if (current == null) {
                        TopAppBar(
                            title = { Text(stringResource(R.string.app_name)) },
                            colors = barColors,
                            actions = {
                                recording()
                                CastButton(
                                    ui,
                                    onStart = startCast,
                                    onStop = { CastController.stop(context) },
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                            }
                        )
                    } else {
                        LargeFlexibleTopAppBar(
                            title = { Text(stringResource(current.title)) },
                            navigationIcon = {
                                if (current != SettingsPage.MAIN) {
                                    IconButton(onClick = { page = current.parent }) {
                                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                                    }
                                }
                            },
                            colors = barColors,
                            scrollBehavior = scroll
                        )
                    }
                }
            ) { padding -> pageContent(current, Modifier.padding(padding).consumeWindowInsets(padding), PaddingValues()) }
        }
    }

    if (picking) {
        SpeakerPickerSheet(
            ui = ui,
            onRescan = {
                CastController.stopDiscovery()
                CastController.startDiscovery(context.applicationContext)
            },
            onConfirm = { chosen ->
                picking = false
                val before = ui.dualConfig.activeSpeakers.map { it.host to it.port }
                CastController.editConfig { it.withSelection(chosen) }
                if (ui.connected && before != chosen.map { it.host to it.port }) CastController.retarget(context)
            },
            onAllowLocalNetwork = onAllowLocalNetwork,
            onDismiss = { picking = false }
        )
    }

    if (explainingShare) {
        AlertDialog(
            onDismissRequest = { explainingShare = false },
            title = { Text(stringResource(R.string.share_title)) },
            text = { Text(stringResource(R.string.share_text)) },
            confirmButton = {
                Button(onClick = {
                    explainingShare = false
                    AppSettings.setShareExplained(context)
                    onStartCast()
                }) { Text(stringResource(R.string.continue_action)) }
            },
            dismissButton = {
                TextButton(onClick = { explainingShare = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    ui.pinPrompt?.let { PinDialog(it) }

    if (ui.accessDeniedAlert) {
        AlertDialog(
            onDismissRequest = { CastController.dismissAccessDeniedAlert() },
            title = { Text(stringResource(R.string.access_denied_title)) },
            text = {
                Text(stringResource(R.string.access_denied_steps))
            },
            confirmButton = { Button(onClick = { CastController.dismissAccessDeniedAlert() }) { Text(stringResource(R.string.got_it)) } }
        )
    }
}
