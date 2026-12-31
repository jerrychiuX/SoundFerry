package com.homepodplus.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.homepodplus.app.AppHaptics
import com.homepodplus.app.CastController
import com.homepodplus.app.MAX_SPEAKERS
import com.homepodplus.app.R
import com.homepodplus.app.SpeakerItemConfig
import com.homepodplus.app.airplay.AirplayDevice
import kotlinx.coroutines.delay

@Composable
fun PinDialog(prompt: CastController.PinPrompt) {
    val view = LocalView.current
    val password = prompt.password
    var pin by remember(prompt.id) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { CastController.answerPin(null) },
        // 点到弹窗外不应中断配对
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(if (password) R.string.password_title else R.string.pin_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(if (password) R.string.password_message else R.string.pin_message, prompt.deviceName))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v -> pin = if (password) v else v.filter { it in '0'..'9' }.take(8) },
                    label = { Text(stringResource(if (password) R.string.password_label else R.string.pin_label)) },
                    singleLine = true,
                    isError = prompt.error != null,
                    supportingText = prompt.error?.let { { Text(stringResource(if (password) R.string.password_wrong else R.string.pin_wrong)) } },
                    visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = if (password) pin.isNotEmpty() else pin.length >= 4,
                onClick = {
                    AppHaptics.confirm(view)
                    CastController.answerPin(pin)
                }
            ) { Text(stringResource(if (password) R.string.connect_speaker else R.string.pair)) }
        },
        dismissButton = { TextButton(onClick = { CastController.answerPin(null) }) { Text(stringResource(R.string.cancel)) } }
    )
}

/** 选择一到四台音箱；勾选顺序决定主音箱。 */
@Composable
fun SpeakerPickerSheet(
    ui: CastController.UiState,
    onRescan: () -> Unit,
    onConfirm: (List<SpeakerItemConfig>) -> Unit,
    onAllowLocalNetwork: () -> Unit,
    onDismiss: () -> Unit
) {
    val view = LocalView.current
    val configured = ui.dualConfig.activeSpeakers
    var picked by remember { mutableStateOf(configured) }
    var editing by remember { mutableStateOf(false) }
    val ready = rememberReadiness()
    var scan by remember { mutableIntStateOf(0) }
    var timedOut by remember { mutableStateOf(false) }
    LaunchedEffect(scan) {
        timedOut = false
        delay(10_000)
        timedOut = true
    }
    // 刚连上 Wi-Fi 或刚得到权限时重新扫描
    val usable = ready.wifi && ready.localNetwork
    var wasUsable by remember { mutableStateOf(usable) }
    LaunchedEffect(usable) {
        if (usable && !wasUsable) {
            onRescan()
            scan++
        }
        wasUsable = usable
    }

    // 已配置但当前没扫描到的音箱也要列出来，否则无法取消选择
    val candidates = (ui.devices.map { SpeakerItemConfig(name = it.name, host = it.host, port = it.port) } + configured + picked)
        .distinctBy { it.host to it.port }
    val online = ui.devices.map { it.host to it.port }.toSet()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.choose_speaker), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    AppHaptics.tick(view)
                    onRescan()
                    scan++
                }) {
                    Icon(painterResource(R.drawable.ic_refresh), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.rescan))
                }
            }
            Text(
                stringResource(R.string.picker_hint, MAX_SPEAKERS),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                itemsIndexed(candidates, key = { _, d -> "${d.host}:${d.port}" }) { i, d ->
                    val order = picked.indexOfFirst { it.host == d.host && it.port == d.port }
                    val model = ui.devices.firstOrNull { it.host == d.host && it.port == d.port }?.model
                    SegmentedListItem(
                        checked = order >= 0,
                        onCheckedChange = { on ->
                            AppHaptics.tick(view)
                            picked = if (on) picked + d else picked.filterIndexed { idx, _ -> idx != order }
                        },
                        enabled = order >= 0 || picked.size < MAX_SPEAKERS,
                        shapes = ListItemDefaults.segmentedShapes(i, candidates.size),
                        colors = rowColors(MaterialTheme.colorScheme.surfaceContainerHigh),
                        leadingContent = { Icon(painterResource(R.drawable.ic_speaker), null) },
                        trailingContent = { Checkbox(checked = order >= 0, onCheckedChange = null) },
                        supportingContent = {
                            val state = when {
                                (d.host to d.port) !in online -> stringResource(R.string.speaker_offline, d.host)
                                order == 0 && picked.size > 1 -> stringResource(R.string.speaker_main, d.host)
                                else -> listOfNotNull(model, d.host).joinToString(" · ")
                            }
                            Text(state)
                        }
                    ) { Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                // 手动添加的音箱没有扫描信息，不能算作已经扫描到
                if (!usable || ui.devices.none { it.txt.isNotEmpty() }) {
                    item { ScanStatus(scanProblem(ready, timedOut), onAllowLocalNetwork) }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 16.dp)
            ) {
                TextButton(onClick = { editing = true }) { Text(stringResource(R.string.enter_ip)) }
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = picked.isNotEmpty(),
                    onClick = {
                        AppHaptics.confirm(view)
                        onConfirm(picked)
                    }
                ) { Text(if (picked.size > 1) stringResource(R.string.use_many, picked.size) else stringResource(R.string.use_one)) }
            }
        }
    }

    if (editing) {
        SpeakerEditDialog(
            title = stringResource(R.string.add_manually),
            initial = SpeakerItemConfig(),
            onDismiss = { editing = false },
            onSave = { s ->
                CastController.addManual(AirplayDevice(name = s.name, host = s.host, port = s.port))
                if (picked.size < MAX_SPEAKERS && picked.none { it.host == s.host && it.port == s.port }) picked = picked + s
                editing = false
            }
        )
    }
}

@Composable
fun SpeakerEditDialog(
    title: String,
    initial: SpeakerItemConfig,
    onDismiss: () -> Unit,
    onSave: (SpeakerItemConfig) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var host by remember { mutableStateOf(initial.host) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    val address = normalizeHost(host)
    val portValue = port.toIntOrNull()?.takeIf { it in 1..65535 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.field_name)) }, singleLine = true)
                OutlinedTextField(
                    host, { host = it }, label = { Text(stringResource(R.string.field_ip)) }, singleLine = true,
                    isError = host.isNotBlank() && address == null,
                    supportingText = { if (host.isNotBlank() && address == null) Text(stringResource(R.string.ip_invalid)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                OutlinedTextField(
                    port, { v -> port = v.filter { it in '0'..'9' }.take(5) }, label = { Text(stringResource(R.string.field_port)) }, singleLine = true,
                    isError = portValue == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        },
        confirmButton = {
            Button(
                enabled = address != null && portValue != null,
                onClick = { 
                    val h = address ?: return@Button
                    val typed = name.trim()
                    // 改过名字才算自定义；清空后恢复跟随音箱
                    val custom = typed.isNotEmpty() && (initial.customName || typed != initial.name)
                    onSave(initial.copy(name = typed.ifEmpty { h }, host = h, port = portValue ?: 7000, customName = custom))
                }
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** 还没扫描到音箱时，说明进度或该做什么。 */
@Composable
private fun ScanStatus(problem: ScanProblem?, onAllowLocalNetwork: () -> Unit) {
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp)
    ) {
        // 超时后仍在后台继续扫描
        if (problem != ScanProblem.PERMISSION && problem != ScanProblem.WIFI) CircularWavyProgressIndicator()
        Text(stringResource(problem?.title ?: R.string.searching), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(problem?.hint ?: R.string.searching_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        when (problem) {
            ScanProblem.PERMISSION -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAllowLocalNetwork) { Text(stringResource(R.string.allow)) }
                TextButton(onClick = { openAppSettings(context) }) { Text(stringResource(R.string.open_settings)) }
            }
            ScanProblem.WIFI -> Button(onClick = { openWifiSettings(context) }) { Text(stringResource(R.string.connect)) }
            else -> Unit
        }
    }
}
