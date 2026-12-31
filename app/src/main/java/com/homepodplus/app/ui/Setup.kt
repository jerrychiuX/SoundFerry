package com.homepodplus.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.homepodplus.app.Permissions
import com.homepodplus.app.R
import com.homepodplus.app.Readiness
import kotlinx.coroutines.delay

/** 前台时每秒刷新，用户从系统设置返回后能马上看到结果。 */
@Composable
fun rememberReadiness(): Readiness {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var value by remember { mutableStateOf(Permissions.readiness(context)) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = Permissions.readiness(context)
                delay(1000)
            }
        }
    }
    return value
}

fun openWifiSettings(context: Context) {
    context.startActivity(Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS))
}

fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    )
}

/** 找不到音箱时最值得先处理的一件事。 */
enum class ScanProblem(@StringRes val title: Int, @StringRes val hint: Int) {
    PERMISSION(R.string.scan_permission, R.string.scan_permission_hint),
    WIFI(R.string.scan_wifi, R.string.scan_wifi_hint),
    NOT_FOUND(R.string.scan_not_found, R.string.scan_not_found_hint),
    NOT_FOUND_VPN(R.string.scan_not_found, R.string.scan_not_found_vpn_hint)
}

/** 仍在正常扫描时返回 null。 */
fun scanProblem(ready: Readiness, timedOut: Boolean): ScanProblem? = when {
    !ready.localNetwork -> ScanProblem.PERMISSION
    !ready.wifi -> ScanProblem.WIFI
    timedOut && ready.vpn -> ScanProblem.NOT_FOUND_VPN
    timedOut -> ScanProblem.NOT_FOUND
    else -> null
}

/** 首次使用：逐项说明为什么需要，再由用户自己点按触发系统弹窗。 */
@Composable
fun SetupScreen(
    onAllowLocalNetwork: () -> Unit,
    onAllowNotifications: () -> Unit,
    onPickSpeaker: () -> Unit,
    onSkip: () -> Unit
) {
    val context = LocalContext.current
    val ready = rememberReadiness()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 20.dp, vertical = 40.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.displaySmall)
                    Text(
                        stringResource(R.string.setup_intro),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SettingsGroup(
                    null,
                    listOf(
                        setupRow(
                            R.drawable.ic_wifi, R.string.setup_wifi, R.string.setup_wifi_hint,
                            ready.wifi, R.string.connect
                        ) { openWifiSettings(context) },
                        setupRow(
                            R.drawable.ic_speaker, R.string.setup_local, R.string.setup_local_hint,
                            ready.localNetwork, R.string.allow, onAllowLocalNetwork
                        ),
                        setupRow(
                            R.drawable.ic_notifications, R.string.setup_notification, R.string.setup_notification_hint,
                            ready.notifications, R.string.allow, onAllowNotifications
                        )
                    )
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onPickSpeaker,
                        // 手机开热点给音箱用时没有连接 Wi-Fi，因此只要求权限
                        enabled = ready.localNetwork,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                    ) { Text(stringResource(R.string.choose_speaker), style = MaterialTheme.typography.titleMedium) }
                    TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.setup_later))
                    }
                }
            }
        }
    }
}

private fun setupRow(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    @StringRes hint: Int,
    done: Boolean,
    @StringRes action: Int,
    onAction: () -> Unit
): SettingRow = { shapes ->
    SegmentedListItem(
        shapes = shapes,
        colors = rowColors(),
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        trailingContent = {
            if (done) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = stringResource(R.string.done),
                    tint = LocalStatusColors.current.live
                )
            } else {
                FilledTonalButton(onClick = onAction) { Text(stringResource(action)) }
            }
        },
        supportingContent = { Text(stringResource(hint)) }
    ) { Text(stringResource(title)) }
}
