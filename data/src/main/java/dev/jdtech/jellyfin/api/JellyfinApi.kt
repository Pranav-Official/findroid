package dev.jdtech.jellyfin.api

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.SupplicantState
import android.net.wifi.WifiManager
import android.os.SystemClock
import dev.jdtech.jellyfin.data.BuildConfig
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.Server
import dev.jdtech.jellyfin.models.User
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.Constants
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import kotlinx.coroutines.CompletableDeferred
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
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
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
        // Share one OkHttp base client (connection pool + 32 MB HTTP cache) with the
        // background workers instead of letting the SDK build a bare client per instance.
        apiClientFactory = OkHttpFactory(SharedHttpClient.get(androidContext))
    }
    @Volatile
    private var client =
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
    private var requestTimeoutMs: Long = requestTimeout
    private var connectTimeoutMs: Long = connectTimeout
    private var socketTimeoutMs: Long = socketTimeout

    // Cache of the last resolved base address. Resolving touches WifiManager.getConnectionInfo,
    // a synchronous Binder IPC, and every mapped item/cast member reads getBaseUrl(), so only
    // re-resolve at most once per [ADDRESS_CACHE_TTL_MS].
    private var cachedAddress: String? = null
    private var cachedAddressAt: Long = 0L

    // Completes once the initial server/user configuration has been attempted (successfully
    // or not) so requests racing startup can await it on IO instead of observing a blank client.
    private val configurationGate = CompletableDeferred<Unit>()
    private val configurationStarted = AtomicBoolean(false)

    val api: ApiClient
        @Synchronized
        get() {
            val server = configuredServer
            val main = mainAddress
            if (server != null && main != null) {
                val now = SystemClock.elapsedRealtime()
                var address = cachedAddress
                if (address == null || now - cachedAddressAt > ADDRESS_CACHE_TTL_MS) {
                    address = addressForNetwork(server, main)
                    cachedAddress = address
                    cachedAddressAt = now
                }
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
        val address = addressForNetwork(server, mainAddress)
        cachedAddress = address
        cachedAddressAt = SystemClock.elapsedRealtime()
        client.update(
            baseUrl = address,
            accessToken = user?.accessToken,
        )
        userId = user?.id
    }

    @Synchronized
    fun updateServerAddresses(server: Server, mainAddress: String) {
        if (configuredServer?.id != server.id) return
        configuredServer = server
        this.mainAddress = mainAddress
        val address = addressForNetwork(server, mainAddress)
        cachedAddress = address
        cachedAddressAt = SystemClock.elapsedRealtime()
        client.update(baseUrl = address)
    }

    @Synchronized
    fun useLoginAddress(address: String) {
        configuredServer = null
        mainAddress = null
        cachedAddress = null
        client.update(baseUrl = address, accessToken = null)
        userId = null
    }

    /**
     * Applies the current network timeout preferences, rebuilding the underlying API client
     * when they changed. The singleton is otherwise kept as-is.
     */
    @Synchronized
    fun updateTimeouts(requestTimeout: Long, connectTimeout: Long, socketTimeout: Long) {
        if (
            requestTimeout == requestTimeoutMs &&
                connectTimeout == connectTimeoutMs &&
                socketTimeout == socketTimeoutMs
        ) {
            return
        }
        requestTimeoutMs = requestTimeout
        connectTimeoutMs = connectTimeout
        socketTimeoutMs = socketTimeout
        val previous = client
        client =
            jellyfin.createApi(
                baseUrl = previous.baseUrl,
                accessToken = previous.accessToken,
                httpClientOptions =
                    HttpClientOptions(
                        requestTimeout = requestTimeout.toDuration(DurationUnit.MILLISECONDS),
                        connectTimeout = connectTimeout.toDuration(DurationUnit.MILLISECONDS),
                        socketTimeout = socketTimeout.toDuration(DurationUnit.MILLISECONDS),
                    ),
            )
    }

    /**
     * Resolves the stored server/address/user once (first call wins, concurrent callers await
     * the in-flight attempt). Safe to call from any thread; performs IO and must not run on
     * the main thread.
     */
    suspend fun ensureConfigured(database: ServerDatabaseDao, appPreferences: AppPreferences) {
        if (!configurationStarted.compareAndSet(false, true)) {
            configurationGate.await()
            return
        }
        try {
            val serverId = appPreferences.getValue(appPreferences.currentServer) ?: return
            val serverWithAddressAndUser =
                database.getServerWithAddressAndUser(serverId) ?: return
            val serverAddress = serverWithAddressAndUser.address ?: return
            useServer(
                serverWithAddressAndUser.server,
                serverAddress.address,
                serverWithAddressAndUser.user,
            )
        } finally {
            configurationGate.complete(Unit)
        }
    }

    /** Suspends until [ensureConfigured] has been attempted. No-op once configured. */
    suspend fun awaitConfigured() {
        configurationGate.await()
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
        const val ADDRESS_CACHE_TTL_MS = 5_000L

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
                } else {
                    // Timeouts previously ignored once an instance existed, so Network settings
                    // never applied. Apply them now so a changed timeout rebuilds the client.
                    // Calls that pass every default are treated as "unspecified" and do not
                    // clobber explicitly configured values.
                    val isDefaultTimeouts =
                        requestTimeout == Constants.NETWORK_DEFAULT_REQUEST_TIMEOUT &&
                            connectTimeout == Constants.NETWORK_DEFAULT_CONNECT_TIMEOUT &&
                            socketTimeout == Constants.NETWORK_DEFAULT_SOCKET_TIMEOUT
                    if (!isDefaultTimeouts) {
                        instance.updateTimeouts(requestTimeout, connectTimeout, socketTimeout)
                    }
                }
                return instance
            }
        }
    }
}
