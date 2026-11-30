package dev.jdtech.jellyfin.api

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.SupplicantState
import android.net.wifi.WifiManager
import dev.jdtech.jellyfin.data.BuildConfig
import dev.jdtech.jellyfin.models.Server
import dev.jdtech.jellyfin.models.User
import dev.jdtech.jellyfin.settings.domain.Constants
import java.util.UUID
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.extensions.authenticationApi
import org.jellyfin.sdk.api.client.extensions.brandingApi
import org.jellyfin.sdk.api.client.extensions.deviceApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.api.client.extensions.suggestionApi
import org.jellyfin.sdk.api.client.extensions.systemApi
import org.jellyfin.sdk.api.client.extensions.trickPlayApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.client.extensions.userDataApi
import org.jellyfin.sdk.api.client.extensions.userViewApi
import org.jellyfin.sdk.api.client.extensions.videoApi
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo

/**
 * Jellyfin API class using org.jellyfin.sdk:jellyfin-core
 *
 * @param androidContext The context
 * @param socketTimeout The socket timeout
 * @constructor Creates a new [JellyfinApi] instance
 */
class JellyfinApi(
    androidContext: Context,
    requestTimeout: Long = Constants.NETWORK_DEFAULT_REQUEST_TIMEOUT,
    connectTimeout: Long = Constants.NETWORK_DEFAULT_CONNECT_TIMEOUT,
    socketTimeout: Long = Constants.NETWORK_DEFAULT_SOCKET_TIMEOUT,
) {
    val jellyfin = createJellyfin {
        clientInfo =
            ClientInfo(
                name =
                    androidContext.applicationInfo
                        .loadLabel(androidContext.packageManager)
                        .toString(),
                version = BuildConfig.VERSION_NAME,
            )
        context = androidContext
    }
    private val client =
        jellyfin.createApi(
            httpClientOptions =
                HttpClientOptions(
                    requestTimeout = requestTimeout.toDuration(DurationUnit.MILLISECONDS),
                    connectTimeout = connectTimeout.toDuration(DurationUnit.MILLISECONDS),
                    socketTimeout = socketTimeout.toDuration(DurationUnit.MILLISECONDS),
                ),
        )
    private val appContext = androidContext.applicationContext
    private val wifiManager = appContext.getSystemService(WifiManager::class.java)
    private var configuredServer: Server? = null
    private var mainAddress: String? = null

    val api: ApiClient
        @Synchronized
        get() {
            val server = configuredServer
            val main = mainAddress
            if (server != null && main != null) {
                val address = addressForNetwork(server, main)
                if (client.baseUrl != address) client.update(baseUrl = address)
            }
            return client
        }

    var userId: UUID? = null
        private set

    fun createServerClient(server: Server, mainAddress: String, accessToken: String): ApiClient =
        jellyfin.createApi(
            baseUrl = addressForNetwork(server, mainAddress),
            accessToken = accessToken,
            httpClientOptions = client.httpClientOptions,
        )

    @Synchronized
    fun createPlaybackClient(address: String): ApiClient =
        jellyfin.createApi(
            baseUrl = address,
            accessToken = client.accessToken,
            httpClientOptions = client.httpClientOptions,
        )

    @Synchronized
    fun useServer(server: Server, mainAddress: String, user: User?) {
        this.configuredServer = server
        this.mainAddress = mainAddress
        client.update(
            baseUrl = addressForNetwork(server, mainAddress),
            accessToken = user?.accessToken,
        )
        userId = user?.id
    }

    @Synchronized
    fun updateServerAddresses(server: Server, mainAddress: String) {
        if (configuredServer?.id != server.id) return
        configuredServer = server
        this.mainAddress = mainAddress
        client.update(baseUrl = addressForNetwork(server, mainAddress))
    }

    @Synchronized
    fun useLoginAddress(address: String) {
        configuredServer = null
        mainAddress = null
        client.update(baseUrl = address, accessToken = null)
        userId = null
    }

    private fun addressForNetwork(server: Server, mainAddress: String): String {
        val local = server.localAddress ?: return mainAddress
        val ssid = server.localWifiSsid ?: return mainAddress
        return if (connectedWifiSsid() == ssid) local else mainAddress
    }

    @Suppress("DEPRECATION")
    private fun connectedWifiSsid(): String? {
        if (
            appContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED
        )
            return null

        // Read the primary Wi-Fi connection at request time, including after network handoffs.
        val info =
            try {
                wifiManager?.connectionInfo
            } catch (_: SecurityException) {
                null
            }
        if (info?.supplicantState != SupplicantState.COMPLETED) return null
        return info.ssid?.takeUnless { it == WifiManager.UNKNOWN_SSID }?.removeSurrounding("\"")
    }

    val brandingApi
        get() = api.brandingApi

    val authenticationApi
        get() = api.authenticationApi

    val deviceApi
        get() = api.deviceApi

    val libraryApi
        get() = api.libraryApi

    val mediaInfoApi
        get() = api.mediaInfoApi

    val mediaSegmentApi
        get() = api.mediaSegmentApi

    val sessionApi
        get() = api.sessionApi

    val showApi
        get() = api.showApi

    val suggestionApi
        get() = api.suggestionApi

    val systemApi
        get() = api.systemApi

    val trickPlayApi
        get() = api.trickPlayApi

    val userApi
        get() = api.userApi

    val userDataApi
        get() = api.userDataApi

    val videoApi
        get() = api.videoApi

    val userViewApi
        get() = api.userViewApi

    companion object {
        @Volatile private var INSTANCE: JellyfinApi? = null

        fun getInstance(
            context: Context,
            requestTimeout: Long = Constants.NETWORK_DEFAULT_REQUEST_TIMEOUT,
            connectTimeout: Long = Constants.NETWORK_DEFAULT_CONNECT_TIMEOUT,
            socketTimeout: Long = Constants.NETWORK_DEFAULT_SOCKET_TIMEOUT,
        ): JellyfinApi {
            synchronized(this) {
                var instance = INSTANCE
                if (instance == null) {
                    instance =
                        JellyfinApi(
                            androidContext = context.applicationContext,
                            requestTimeout = requestTimeout,
                            connectTimeout = connectTimeout,
                            socketTimeout = socketTimeout,
                        )
                    INSTANCE = instance
                }
                return instance
            }
        }
    }
}
