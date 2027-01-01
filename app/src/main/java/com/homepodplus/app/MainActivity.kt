package com.homepodplus.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PointF
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import com.homepodplus.app.ui.AppRoot
import com.homepodplus.app.ui.AppTheme
import com.homepodplus.app.ui.LastTouch
import com.homepodplus.app.ui.isAppInDarkTheme
import com.homepodplus.app.ui.openAppSettings
import com.homepodplus.app.update.UpdateManager

class MainActivity : ComponentActivity() {

    /** 系统不再弹出附近设备权限，只能去应用设置里打开。 */
    private var localNetworkBlocked = false

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            // 授权弹窗期间 Activity 可能重建，因此回来后再读配置
            val config = CastController.state.value.dualConfig
            if (config.isConfigured && result.resultCode == RESULT_OK && result.data != null) {
                val intent = Intent(this, CastService::class.java)
                    .setAction(CastService.ACTION_START)
                    .putExtra(CastService.EXTRA_RESULT_CODE, result.resultCode)
                    .putExtra(CastService.EXTRA_DATA, result.data)
                    .putExtra(CastService.EXTRA_HOST, config.speaker1Host)
                    .putExtra(CastService.EXTRA_PORT, config.speaker1Port)
                    .putExtra(CastService.EXTRA_NAME, config.speaker1Name)
                    .putExtra(CastService.EXTRA_IS_DUAL, true)
                ContextCompat.startForegroundService(this, intent)
            } else {
                CastController.addLog("未获得屏幕/音频捕获授权")
                if (config.isConfigured) CastController.resetConnection("未获得共享授权")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppSettings.load(applicationContext)
        enableEdgeToEdge()
        CastController.loadManual(applicationContext)
        val firstUse = !AppSettings.state.value.setupDone && !CastController.state.value.dualConfig.isConfigured
        // 首次使用由引导页说明用途后再请求
        if (savedInstanceState == null && !firstUse) requestMissingPermissions()
        CastController.startDiscovery(applicationContext)
        if (savedInstanceState == null) UpdateManager.autoCheck(applicationContext)

        // 重建（如旋转）时不能再次弹出投送授权
        if (savedInstanceState == null) handleAutoStart(intent)

        setContent {
            val settings by AppSettings.state.collectAsState()
            val dark = isAppInDarkTheme(settings)
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            AppTheme(dark, settings.dynamicColor, settings.uiStyle) {
                AppRoot(
                    onStartCast = ::startCast,
                    onAllowLocalNetwork = ::allowLocalNetwork,
                    onAllowNotifications = ::allowNotifications
                )
            }
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) LastTouch.point = PointF(event.x, event.y)
        return super.dispatchTouchEvent(event)
    }

    /** 深浅色变化时不重建界面，避免闪屏；Compose 会自行更新，这里只需更新窗口背景。 */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        window.setBackgroundDrawableResource(R.color.window_background)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // 首次启动时扫描早于授权，会直接失败，授权后要重新开始
        val i = permissions.indexOf(Permissions.LOCAL_NETWORK)
        val granted = i >= 0 && grantResults.getOrNull(i) == PackageManager.PERMISSION_GRANTED
        if (i >= 0) localNetworkBlocked = !granted && !shouldShowRequestPermissionRationale(Permissions.LOCAL_NETWORK)
        if (granted) {
            CastController.stopDiscovery()
            CastController.startDiscovery(applicationContext)
        }
    }

    private fun requestMissingPermissions() {
        val missing = buildList {
            if (!Permissions.hasNotifications(this@MainActivity)) add(Manifest.permission.POST_NOTIFICATIONS)
            if (!Permissions.hasLocalNetwork(this@MainActivity)) add(Permissions.LOCAL_NETWORK)
        }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 100)
    }

    private fun allowLocalNetwork() {
        if (localNetworkBlocked) openAppSettings(this)
        else requestPermissions(arrayOf(Permissions.LOCAL_NETWORK), 100)
    }

    private fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
    }

    private fun startCast() {
        if (!CastController.state.value.dualConfig.isConfigured) return
        if (!Permissions.hasLocalNetwork(this)) {
            CastController.resetConnection("没有附近设备权限")
            return
        }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        // 直接请求整个屏幕，跳过容易选错的「选择应用」一步
        projectionLauncher.launch(
            if (Build.VERSION.SDK_INT >= 34) {
                mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else mpm.createScreenCaptureIntent()
        )
    }

    private fun handleAutoStart(intent: Intent) {
        if (!intent.getBooleanExtra("auto_start", false)) return
        val state = CastController.state.value
        if (state.streaming || !state.dualConfig.isConfigured) return
        CastController.setVolume(minOf(state.volume, state.dualConfig.defaultVolume))
        startCast()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutoStart(intent)
    }

    override fun onDestroy() {
        if (isFinishing) {
            CastController.stopDiscovery()
            LatencyProber.stopProbing()
        }
        super.onDestroy()
    }
}
