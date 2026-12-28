package com.vizzy.usagereminder.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.vizzy.usagereminder.data.SettingsStore

enum class RefreshBlock(val message: String) {
    OFFLINE("No internet connection. Try refreshing when you're back online."),
    WIFI_REQUIRED("Wi-Fi only is on. Connect to Wi-Fi to refresh usage."),
}

/** Check the default route used by the clients, without probing a server or polling for changes. */
class UsageNetwork(context: Context, private val settingsStore: SettingsStore) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    fun blockReason(): RefreshBlock? {
        val active = connectivity.activeNetwork ?: return RefreshBlock.OFFLINE
        val caps = connectivity.getNetworkCapabilities(active) ?: return RefreshBlock.OFFLINE
        return refreshBlock(
            internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            wifiOnly = settingsStore.settings.value.wifiOnly,
        )
    }
}

internal fun refreshBlock(internet: Boolean, validated: Boolean, wifi: Boolean, wifiOnly: Boolean): RefreshBlock? =
    when {
        !internet || !validated -> RefreshBlock.OFFLINE
        wifiOnly && !wifi -> RefreshBlock.WIFI_REQUIRED
        else -> null
    }
