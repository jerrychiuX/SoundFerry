package com.homepodplus.app.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.homepodplus.app.AppSettings
import com.homepodplus.app.BuildConfig
import com.homepodplus.app.CastController
import com.homepodplus.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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
                fetchApk(info, file) { p -> _state.value = State.Downloading(info, p) }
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

    private suspend fun fetchApk(info: ReleaseInfo, file: File, onProgress: (Float) -> Unit) {
        val conn = open(info.apkUrl)
        val digest = MessageDigest.getInstance("SHA-256")
        var done = 0L
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (info.apkSize > 0) onProgress((done.toFloat() / info.apkSize).coerceIn(0f, 1f))
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (info.apkSize > 0 && done != info.apkSize) throw IOException("文件不完整 ($done/${info.apkSize})")
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (info.sha256 != null && actual != info.sha256) throw UntrustedApkException(R.string.apk_corrupt, "SHA-256 不一致")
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
