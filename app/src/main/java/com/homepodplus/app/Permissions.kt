package com.homepodplus.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build

/** 投送前需要满足的条件；系统没有对应权限时视为已允许。 */
data class Readiness(
    val localNetwork: Boolean = true,
    val notifications: Boolean = true,
    val wifi: Boolean = true,
    val vpn: Boolean = false
)

object Permissions {
    const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    private fun granted(context: Context, name: String) =
        context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    private fun exists(context: Context, name: String) =
        runCatching { context.packageManager.getPermissionInfo(name, 0) }.isSuccess

    fun hasLocalNetwork(context: Context) = !exists(context, LOCAL_NETWORK) || granted(context, LOCAL_NETWORK)

    fun hasNotifications(context: Context) =
        Build.VERSION.SDK_INT < 33 || granted(context, Manifest.permission.POST_NOTIFICATIONS)

    fun readiness(context: Context): Readiness {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION") // 开着 VPN 时默认网络不是 Wi-Fi，需要查看全部网络
        val networks = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
        return Readiness(
            localNetwork = hasLocalNetwork(context),
            notifications = hasNotifications(context),
            wifi = networks.any {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            },
            vpn = networks.any { it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
        )
    }
}
