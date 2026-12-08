package app.lumiq.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.HttpURLConnection
import java.net.URL

object InternetRoute {
    private var manager: ConnectivityManager? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var mobile: Network? = null

    fun init(context: Context) {
        if (manager == null) manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    }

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

    fun hasInternet(): Boolean = network() != null || reaches(manager?.activeNetwork)

    fun open(url: URL): HttpURLConnection {
        val chosen = network()
        return (chosen?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
    }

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
