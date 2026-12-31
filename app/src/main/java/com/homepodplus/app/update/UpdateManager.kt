package com.homepodplus.app.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.homepodplus.app.AppSettings
import com.homepodplus.app.BuildConfig
import com.homepodplus.app.CastController
import com.homepodplus.app.R
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** 从 GitHub Release 检查、下载并校验新版本；安装始终由用户在系统界面确认。 */
object UpdateManager {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val info: ReleaseInfo) : State
        data class Downloading(val info: ReleaseInfo, val progress: Float) : State
        data class Ready(val info: ReleaseInfo, val file: File) : State
        data class Failed(@StringRes val message: Int, val info: ReleaseInfo?) : State
    }

    private const val PREFS = "update"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val KEY_SKIPPED = "skipped_version"
    private const val KEY_DOWNLOAD = "download_id"
    private const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
    private const val CHECK_TIMEOUT_MS = 20_000L
    private const val USER_AGENT = "Android-App-Updater"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** 首页横幅已被忽略的版本。 */
    private val _skipped = MutableStateFlow<String?>(null)
    val skipped: StateFlow<String?> = _skipped

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 每天最多一次；失败时不打扰用户。 */
    fun autoCheck(context: Context) {
        _skipped.value = prefs(context).getString(KEY_SKIPPED, null)
        if (!AppSettings.state.value.autoCheckUpdate || _state.value != State.Idle) return
        val elapsed = System.currentTimeMillis() - prefs(context).getLong(KEY_LAST_CHECK, 0L)
        // 系统时间被调回过去时 elapsed 为负，同样重新检查
        if (elapsed in 0 until CHECK_INTERVAL_MS) return
        check(context, silent = true)
    }

    fun check(context: Context, silent: Boolean = false) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        _state.value = State.Checking
        job = scope.launch {
            _state.value = try {
                // 阻塞式网络调用无法取消，逐个地址超时累加会很久，这里到点就不再等
                val request = scope.async { fetchLatest() }
                val info = withTimeout(CHECK_TIMEOUT_MS) { request.await() }
                prefs(app).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
                if (info != null && isNewerVersion(info.version, BuildConfig.VERSION_NAME)) State.Available(info)
                else State.UpToDate
            } catch (e: Exception) {
                CastController.addLog("检查更新失败: ${e.message}")
                if (silent) State.Idle else State.Failed(R.string.update_check_failed, null)
            }
        }
    }

    fun skip(context: Context, version: String) {
        prefs(context).edit().putString(KEY_SKIPPED, version).apply()
        _skipped.value = version
    }

    fun download(context: Context, info: ReleaseInfo) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        _state.value = State.Downloading(info, 0f)
        job = scope.launch {
            val dir = File(app.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "update.apk")
            try {
                fetchApk(app, info, file) { p -> _state.value = State.Downloading(info, p) }
                verify(app, file)
                _state.value = State.Ready(info, file)
            } catch (e: CancellationException) {
                file.delete()
                _state.value = State.Available(info)
                throw e
            } catch (e: Exception) {
                file.delete()
                CastController.addLog("下载更新失败: ${e.message}")
                val message = if (e is UntrustedApkException) e.text else R.string.update_download_failed
                _state.value = State.Failed(message, info)
            }
        }
    }

    fun cancelDownload() {
        if (_state.value is State.Downloading) job?.cancel()
    }

    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private class UntrustedApkException(@StringRes val text: Int, reason: String) : IOException(reason)

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", USER_AGENT)
        }

    /** 仓库还没有发布过版本时返回 null。 */
    private fun fetchLatest(): ReleaseInfo? {
        val conn = open("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            return when (val code = conn.responseCode) {
                200 -> parseRelease(conn.inputStream.bufferedReader().use { it.readText() })
                404 -> null
                else -> throw IOException("HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 交给系统下载管理器：锁屏或切到后台后本进程的网络会被断开，系统下载不受影响，断网后也会续传。
     * 下载位置在共享存储，其他应用可能改动，所以先复制到内部目录，再对复制的内容做校验。
     */
    private suspend fun fetchApk(context: Context, info: ReleaseInfo, file: File, onProgress: (Float) -> Unit) {
        val manager = context.getSystemService(DownloadManager::class.java)
        // 上次下载时应用被关闭的话，清掉遗留的任务
        prefs(context).getLong(KEY_DOWNLOAD, -1L).takeIf { it >= 0 }?.let { manager.remove(it) }
        val dir = context.getExternalFilesDir(null) ?: throw IOException("存储不可用")
        val temp = File(dir, "update.apk").apply { delete() }
        val id = manager.enqueue(
            DownloadManager.Request(Uri.parse(info.apkUrl))
                .setTitle("${context.getString(R.string.app_name)} ${info.version}")
                .setDestinationUri(Uri.fromFile(temp))
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .addRequestHeader("User-Agent", USER_AGENT)
        )
        prefs(context).edit().putLong(KEY_DOWNLOAD, id).apply()
        try {
            while (!isDownloaded(manager, id, info, onProgress)) delay(500)
            val digest = MessageDigest.getInstance("SHA-256")
            temp.inputStream().use { input ->
                DigestOutputStream(file.outputStream(), digest).use { input.copyTo(it) }
            }
            if (info.apkSize > 0 && file.length() != info.apkSize) throw IOException("文件不完整 (${file.length()}/${info.apkSize})")
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (info.sha256 != null && actual != info.sha256) throw UntrustedApkException(R.string.apk_corrupt, "SHA-256 不一致")
        } finally {
            // 同时删除共享存储中的文件；取消下载也走这里
            manager.remove(id)
            prefs(context).edit().remove(KEY_DOWNLOAD).apply()
        }
    }

    private fun isDownloaded(manager: DownloadManager, id: Long, info: ReleaseInfo, onProgress: (Float) -> Unit): Boolean =
        manager.query(DownloadManager.Query().setFilterById(id)).use { c ->
            // 用户可能在通知中取消了下载
            if (c == null || !c.moveToFirst()) throw IOException("下载任务已被移除")
            fun value(column: String) = c.getLong(c.getColumnIndexOrThrow(column))
            when (value(DownloadManager.COLUMN_STATUS).toInt()) {
                DownloadManager.STATUS_SUCCESSFUL -> true
                DownloadManager.STATUS_FAILED -> throw IOException("系统下载失败 (${value(DownloadManager.COLUMN_REASON)})")
                else -> {
                    val done = value(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    if (info.apkSize > 0) onProgress((done.toFloat() / info.apkSize).coerceIn(0f, 1f))
                    false
                }
            }
        }

    /** 包名、版本和签名都必须与当前应用匹配，避免把用户带到必然失败或来源不明的安装。 */
    private fun verify(context: Context, file: File) {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val apk = pm.getPackageArchiveInfo(file.path, flags) ?: throw UntrustedApkException(R.string.apk_unreadable, "无法解析安装包")
        val self = pm.getPackageInfo(context.packageName, flags)
        if (apk.packageName != self.packageName) throw UntrustedApkException(R.string.apk_other_app, "包名不一致: ${apk.packageName}")
        if (PackageInfoCompat.getLongVersionCode(apk) <= PackageInfoCompat.getLongVersionCode(self)) {
            throw UntrustedApkException(R.string.apk_not_newer, "版本不高于当前版本")
        }
        val signers = signerDigests(apk)
        if (signers.isEmpty() || signers != signerDigests(self)) {
            throw UntrustedApkException(R.string.apk_other_signer, "签名不一致")
        }
    }

    private fun signerDigests(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
}
