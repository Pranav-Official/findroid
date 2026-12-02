package dev.jdtech.jellyfin.presentation.pairing

import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.Server
import dev.jdtech.jellyfin.models.ServerAddress
import dev.jdtech.jellyfin.models.User
import dev.jdtech.jellyfin.presentation.connect.FindroidConnectClient
import dev.jdtech.jellyfin.presentation.seerr.SeerrClient
import dev.jdtech.jellyfin.presentation.seerr.SeerrConnection
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class PairingResult(
    val serverName: String,
    val userName: String,
    val seerrSynced: Boolean,
)

@Singleton
internal class PairingManager
@Inject
constructor(
    private val database: ServerDatabaseDao,
    private val setupRepository: SetupRepository,
    private val seerrClient: SeerrClient,
    private val connectClient: FindroidConnectClient,
) {
    private val http =
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

    suspend fun apply(payload: PairingPayload): PairingResult =
        withContext(Dispatchers.IO) {
            val jf = payload.jellyfin
            val resolvedInfo = fetchPublicInfo(jf.serverUrl)
            val serverId =
                jf.serverId
                    ?: resolvedInfo?.first
                    ?: UUID.nameUUIDFromBytes(jf.serverUrl.toByteArray()).toString().replace("-", "")
            val serverName = jf.serverName.ifBlank { resolvedInfo?.second ?: "Jellyfin" }

            val existing = database.getServerWithAddressesAndUsers(serverId)
            val normalizedUrl = jf.serverUrl.trimEnd('/')
            val existingAddress =
                existing?.addresses?.firstOrNull {
                    it.address.trimEnd('/').equals(normalizedUrl, ignoreCase = true)
                }

            val addressId = existingAddress?.id ?: UUID.randomUUID()
            if (existing == null) {
                database.addServerWithMainAddress(
                    Server(
                        id = serverId,
                        name = serverName,
                        currentServerAddressId = addressId,
                        currentUserId = jf.userId,
                    ),
                    ServerAddress(
                        id = addressId,
                        serverId = serverId,
                        address = normalizedUrl,
                    ),
                )
            } else {
                if (existingAddress == null) {
                    database.insertServerAddress(
                        ServerAddress(
                            id = addressId,
                            serverId = serverId,
                            address = normalizedUrl,
                        ),
                    )
                }
                database.updateServerAddresses(
                    serverId = serverId,
                    mainId = addressId,
                    localAddress = existing.server.localAddress,
                    ssid = existing.server.localWifiSsid,
                )
            }

            database.insertUser(
                User(
                    id = jf.userId,
                    name = jf.userName,
                    serverId = serverId,
                    accessToken = jf.accessToken,
                ),
            )
            database.updateServerCurrentUser(serverId, jf.userId)
            setupRepository.setCurrentServer(serverId)

            val seerrSynced =
                payload.seerr?.let { s ->
                    val profileKey = "$serverId/${jf.userId}"
                    seerrClient.importConnection(
                        profile = profileKey,
                        connection =
                            SeerrConnection(
                                address = s.address,
                                name = s.name,
                                userId = s.userId,
                                partial = s.partial,
                                specials = s.specials,
                                cookies = s.cookies,
                                followJellyfin = s.followJellyfin,
                                port = s.port,
                            ),
                    )
                    true
                } ?: false

            connectClient.startMonitoring()

            PairingResult(
                serverName = serverName,
                userName = jf.userName,
                seerrSynced = seerrSynced,
            )
        }

    private fun fetchPublicInfo(baseUrl: String): Pair<String, String>? {
        val req = Request.Builder().url("${baseUrl.trimEnd('/')}/System/Info/Public").get().build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body.string())
                val id = json.optString("Id").takeIf { it.isNotBlank() } ?: return@use null
                val name = json.optString("ServerName").ifBlank { "Jellyfin" }
                id to name
            }
        }
            .getOrNull()
    }
}
