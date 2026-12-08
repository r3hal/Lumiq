package app.lumiq.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.HttpURLConnection
import java.net.URL

/**
 * Internet requests (AI Shot, learning) while the phone is on a camera's DIRECT Wi-Fi.
 * That Wi-Fi has no internet but Android may still make it the default network, so requests
 * would fail as "offline". While a camera is connected, mobile data is kept up and requests
 * go over a network that actually reaches the internet.
 */
object InternetRoute {
    private var manager: ConnectivityManager? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var mobile: Network? = null

    fun init(context: Context) {
        if (manager == null) manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    }

    /** Keeps mobile data available while a camera's Wi-Fi (no internet) is in use. */
    @Synchronized fun holdMobileData(hold: Boolean) {
        val cm = manager ?: return
        if (hold && callback == null) {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { mobile = network }
                override fun onLost(network: Network) { if (mobile == network) mobile = null }
            }
            runCatching { cm.requestNetwork(request, cb) }.onSuccess { callback = cb }
        } else if (!hold) {
            callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
            callback = null; mobile = null
        }
    }

    /** True when the default network reaches the internet, or another network that does is available. */
    fun hasInternet(): Boolean = network() != null || reaches(manager?.activeNetwork)

    /** Opens [url] on a network that reaches the internet. */
    fun open(url: URL): HttpURLConnection {
        val chosen = network()
        return (chosen?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
    }

    /** Null means the default network is fine (or nothing better exists). */
    private fun network(): Network? {
        val cm = manager ?: return null
        if (reaches(cm.activeNetwork)) return null
        mobile?.takeIf { usable(it) }?.let { return it }
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { reaches(it) } ?: cm.allNetworks.firstOrNull { usable(it) && isCellular(it) }
    }

    private fun caps(network: Network?) = network?.let { manager?.getNetworkCapabilities(it) }

    private fun reaches(network: Network?): Boolean {
        val c = caps(network) ?: return false
        return c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun usable(network: Network) = caps(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    private fun isCellular(network: Network) = caps(network)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
}
