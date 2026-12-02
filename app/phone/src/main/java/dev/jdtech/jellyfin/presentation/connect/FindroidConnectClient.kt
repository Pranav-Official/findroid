package dev.jdtech.jellyfin.presentation.connect

import dev.jdtech.jellyfin.api.JellyfinApi
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

data class RemoteNowPlaying(
    val id: UUID,
    val name: String,
    val type: String,
    val seriesName: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val runtimeMs: Long,
    val imageUrl: String?,
) {
    val episodeSubtitle: String?
        get() =
            if (type.equals("Episode", ignoreCase = true)) {
                listOfNotNull(
                    seriesName?.takeIf { it.isNotBlank() },
                    if (seasonNumber != null && episodeNumber != null) {
                        "S$seasonNumber · E$episodeNumber"
                    } else null,
                )
                    .joinToString(" · ")
                    .ifBlank { null }
            } else {
                null
            }
}

data class RemoteSession(
    val id: String,
    val deviceId: String,
    val deviceName: String,
    val client: String,
    val userName: String,
    val supportsRemote: Boolean,
    val isPaused: Boolean,
    val isMuted: Boolean,
    val volumeLevel: Int?,
    val positionMs: Long,
    val nowPlaying: RemoteNowPlaying?,
)

sealed interface IncomingConnectEvent {
    data class PlayItem(
        val itemId: UUID,
        val itemKind: String,
        val startPositionMs: Long?,
    ) : IncomingConnectEvent

    data class Playstate(
        val command: String,
        val seekPositionMs: Long?,
    ) : IncomingConnectEvent

    data class GeneralCommand(
        val name: String,
        val arguments: Map<String, String>,
    ) : IncomingConnectEvent
}

@Singleton
class FindroidConnectClient
@Inject
constructor(
    private val jellyfinApi: JellyfinApi,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http =
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()

    private val _sessions = MutableStateFlow<List<RemoteSession>>(emptyList())
    val sessions: StateFlow<List<RemoteSession>> = _sessions.asStateFlow()

    private val _incoming = MutableSharedFlow<IncomingConnectEvent>(extraBufferCapacity = 16)
    val incoming: SharedFlow<IncomingConnectEvent> = _incoming.asSharedFlow()

    private var activeSocket: WebSocket? = null
    private var connectedKey: String? = null
    private var keepAliveJob: Job? = null
    private var pollJob: Job? = null

    private data class AuthSnapshot(
        val baseUrl: String,
        val token: String,
        val userId: UUID,
        val deviceId: String,
        val authHeader: String,
    )

    private fun auth(): AuthSnapshot? {
        val api = jellyfinApi.api
        val base = api.baseUrl?.trimEnd('/') ?: return null
        val token = api.accessToken?.takeIf { it.isNotBlank() } ?: return null
        val userId = jellyfinApi.userId ?: return null
        val deviceId = api.deviceInfo.id
        val clientName = api.clientInfo.name
        val clientVersion = api.clientInfo.version
        val deviceName = api.deviceInfo.name
        val header =
            """MediaBrowser Client="$clientName", Device="$deviceName", DeviceId="$deviceId", Version="$clientVersion", Token="$token""""
        return AuthSnapshot(base, token, userId, deviceId, header)
    }

    fun startMonitoring() {
        if (pollJob?.isActive == true) {
            scope.launch { ensureSocket() }
            return
        }
        pollJob =
            scope.launch {
                while (isActive) {
                    ensureSocket()
                    refreshSessions()
                    delay(6_000)
                }
            }
    }

    fun stopMonitoring() {
        pollJob?.cancel()
        pollJob = null
        keepAliveJob?.cancel()
        keepAliveJob = null
        activeSocket?.close(1000, "Stopped")
        activeSocket = null
        connectedKey = null
        _sessions.value = emptyList()
    }

    private suspend fun ensureSocket() {
        val a = auth() ?: return
        val key = "${a.baseUrl}|${a.userId}|${a.token}"
        if (connectedKey == key && activeSocket != null) return
        connectedKey = key
        activeSocket?.close(1000, "Reconnecting")
        activeSocket = null
        keepAliveJob?.cancel()

        val wsBase =
            when {
                a.baseUrl.startsWith("https://") -> "wss://" + a.baseUrl.removePrefix("https://")
                a.baseUrl.startsWith("http://") -> "ws://" + a.baseUrl.removePrefix("http://")
                else -> return
            }
        val encodedToken = URLEncoder.encode(a.token, "UTF-8")
        val encodedDev = URLEncoder.encode(a.deviceId, "UTF-8")
        val wsUrl = "$wsBase/socket?api_key=$encodedToken&deviceId=$encodedDev"

        val request =
            Request.Builder()
                .url(wsUrl)
                .header("Authorization", a.authHeader)
                .build()
        val socket =
            http.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        scope.launch { registerCapabilities(a) }
                        keepAliveJob?.cancel()
                        keepAliveJob =
                            scope.launch {
                                while (isActive) {
                                    delay(25_000)
                                    webSocket.send("""{"MessageType":"KeepAlive"}""")
                                }
                            }
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (text.contains("\"ForceKeepAlive\"")) {
                            webSocket.send("""{"MessageType":"KeepAlive"}""")
                        }
                        scope.launch { handleMessage(text) }
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        Timber.d(t, "Findroid Connect WebSocket closed")
                        if (activeSocket === webSocket) {
                            activeSocket = null
                            connectedKey = null
                        }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        if (activeSocket === webSocket) {
                            activeSocket = null
                            connectedKey = null
                        }
                    }
                },
            )
        activeSocket = socket
    }

    private fun registerCapabilities(a: AuthSnapshot) {
        val json =
            JSONObject()
                .put("PlayableMediaTypes", JSONArray().put("Video"))
                .put(
                    "SupportedCommands",
                    JSONArray(
                        listOf(
                            "SetVolume",
                            "ToggleMute",
                            "SendString",
                            "DisplayMessage",
                            "GoHome",
                            "Back",
                        ),
                    ),
                )
                .put("SupportsMediaControl", true)
                .put("SupportsPersistentIdentifier", true)
        val req =
            Request.Builder()
                .url("${a.baseUrl}/Sessions/Capabilities/Full")
                .header("Authorization", a.authHeader)
                .post(json.toString().toRequestBody(JSON_MEDIA))
                .build()
        runCatching { http.newCall(req).execute().close() }
    }

    private suspend fun handleMessage(raw: String) {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val type = obj.optString("MessageType")
        val data = obj.optJSONObject("Data") ?: return
        when (type) {
            "Play" -> {
                val ids = data.optJSONArray("ItemIds") ?: return
                val idStr = ids.optString(0).takeIf { it.isNotBlank() } ?: return
                val uuid = runCatching { UUID.fromString(normalizeUuid(idStr)) }.getOrNull() ?: return
                val startTicks = if (data.has("StartPositionTicks") && !data.isNull("StartPositionTicks")) {
                    data.optLong("StartPositionTicks")
                } else {
                    null
                }
                val kind = fetchItemKind(uuid) ?: "Movie"
                _incoming.tryEmit(
                    IncomingConnectEvent.PlayItem(
                        itemId = uuid,
                        itemKind = kind,
                        startPositionMs = startTicks?.div(10_000L),
                    ),
                )
            }
            "Playstate" -> {
                val cmd = data.optString("Command").takeIf { it.isNotBlank() } ?: return
                val seekMs =
                    if (data.has("SeekPositionTicks") && !data.isNull("SeekPositionTicks")) {
                        data.optLong("SeekPositionTicks") / 10_000L
                    } else {
                        null
                    }
                _incoming.tryEmit(IncomingConnectEvent.Playstate(cmd, seekMs))
            }
            "GeneralCommand" -> {
                val name = data.optString("Name").takeIf { it.isNotBlank() } ?: return
                val argsObj = data.optJSONObject("Arguments")
                val args = buildMap {
                    if (argsObj != null) {
                        val keys = argsObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            put(k, argsObj.optString(k))
                        }
                    }
                }
                _incoming.tryEmit(IncomingConnectEvent.GeneralCommand(name, args))
            }
        }
    }

    private suspend fun fetchItemKind(itemId: UUID): String? =
        withContext(Dispatchers.IO) {
            val a = auth() ?: return@withContext null
            val req =
                Request.Builder()
                    .url("${a.baseUrl}/Users/${a.userId}/Items/$itemId")
                    .header("Authorization", a.authHeader)
                    .get()
                    .build()
            runCatching {
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body.string()
                    JSONObject(body).optString("Type").takeIf { it.isNotBlank() }
                }
            }
                .getOrNull()
        }

    suspend fun refreshSessions(): List<RemoteSession> =
        withContext(Dispatchers.IO) {
            val a = auth() ?: return@withContext emptyList()
            val req =
                Request.Builder()
                    .url("${a.baseUrl}/Sessions?ControllableByUserId=${a.userId}")
                    .header("Authorization", a.authHeader)
                    .get()
                    .build()
            val controllable =
                runCatching {
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList()
                        parseSessions(JSONArray(resp.body.string()), a)
                    }
                }
                    .getOrDefault(emptyList())
            val merged = controllable.toMutableList()
            // Also surface same-user active playing sessions (e.g., for Pull here) even if remote control is off
            val activeReq =
                Request.Builder()
                    .url("${a.baseUrl}/Sessions?ActiveWithinSeconds=120")
                    .header("Authorization", a.authHeader)
                    .get()
                    .build()
            runCatching {
                http.newCall(activeReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val rawArr = JSONArray(resp.body.string())
                    val ownPlaying = JSONArray()
                    val uidStr = a.userId.toString().replace("-", "")
                    for (i in 0 until rawArr.length()) {
                        val entry = rawArr.optJSONObject(i) ?: continue
                        val entryUid = entry.optString("UserId").replace("-", "")
                        if (entryUid.equals(uidStr, ignoreCase = true) && entry.optJSONObject("NowPlayingItem") != null) {
                            ownPlaying.put(entry)
                        }
                    }
                    for (extra in parseSessions(ownPlaying, a)) {
                        if (merged.none { it.id == extra.id }) {
                            merged += extra
                        }
                    }
                }
            }
            val sorted =
                merged.sortedWith(
                    compareByDescending<RemoteSession> { it.nowPlaying != null }
                        .thenBy { it.deviceName },
                )
            _sessions.value = sorted
            sorted
        }

    private fun parseSessions(array: JSONArray, a: AuthSnapshot): List<RemoteSession> {
        val out = mutableListOf<RemoteSession>()
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val id = entry.optString("Id").takeIf { it.isNotBlank() } ?: continue
            val deviceId = entry.optString("DeviceId")
            if (deviceId == a.deviceId) continue
            val supportsRemote = entry.optBoolean("SupportsRemoteControl", false)
            val nowObj = entry.optJSONObject("NowPlayingItem")
            if (!supportsRemote && nowObj == null) continue
            val playState = entry.optJSONObject("PlayState")
            val nowPlaying =
                nowObj?.let { item ->
                    val rawId = item.optString("Id")
                    val uuid = runCatching { UUID.fromString(normalizeUuid(rawId)) }.getOrNull()
                    if (uuid == null) {
                        null
                    } else {
                        val backdropId =
                            item.optString("ParentBackdropItemId").takeIf { it.isNotBlank() }
                                ?: rawId
                        val imageUrl =
                            "${a.baseUrl}/Items/$backdropId/Images/Backdrop?maxWidth=640&api_key=${URLEncoder.encode(a.token, "UTF-8")}"
                        RemoteNowPlaying(
                            id = uuid,
                            name = item.optString("Name", "Playing"),
                            type = item.optString("Type", "Movie"),
                            seriesName = item.optString("SeriesName").takeIf { it.isNotBlank() },
                            seasonNumber =
                                if (item.has("ParentIndexNumber") && !item.isNull("ParentIndexNumber")) {
                                    item.optInt("ParentIndexNumber")
                                } else null,
                            episodeNumber =
                                if (item.has("IndexNumber") && !item.isNull("IndexNumber")) {
                                    item.optInt("IndexNumber")
                                } else null,
                            runtimeMs = item.optLong("RunTimeTicks", 0L) / 10_000L,
                            imageUrl = imageUrl,
                        )
                    }
                }
            out +=
                RemoteSession(
                    id = id,
                    deviceId = deviceId,
                    deviceName = entry.optString("DeviceName").ifBlank { "Jellyfin Device" },
                    client = entry.optString("Client").ifBlank { "Jellyfin" },
                    userName = entry.optString("UserName"),
                    supportsRemote = supportsRemote,
                    isPaused = playState?.optBoolean("IsPaused", false) ?: false,
                    isMuted = playState?.optBoolean("IsMuted", false) ?: false,
                    volumeLevel =
                        if (playState != null && playState.has("VolumeLevel") && !playState.isNull("VolumeLevel")) {
                            playState.optInt("VolumeLevel")
                        } else null,
                    positionMs = (playState?.optLong("PositionTicks", 0L) ?: 0L) / 10_000L,
                    nowPlaying = nowPlaying,
                )
        }
        return out.sortedWith(
            compareByDescending<RemoteSession> { it.nowPlaying != null }
                .thenBy { it.deviceName },
        )
    }

    suspend fun handoffPlayback(
        sessionId: String,
        itemId: UUID,
        positionMs: Long,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val a = auth() ?: return@withContext false
            val ticks = positionMs.coerceAtLeast(0L) * 10_000L
            val url =
                "${a.baseUrl}/Sessions/$sessionId/Playing?PlayCommand=PlayNow&ItemIds=$itemId&StartPositionTicks=$ticks"
            val req =
                Request.Builder()
                    .url(url)
                    .header("Authorization", a.authHeader)
                    .post(ByteArray(0).toRequestBody(null))
                    .build()
            runCatching { http.newCall(req).execute().use { it.isSuccessful } }.getOrDefault(false)
        }

    suspend fun sendPlaystate(
        sessionId: String,
        command: String,
        seekPositionMs: Long? = null,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val a = auth() ?: return@withContext false
            val query =
                if (seekPositionMs != null) {
                    "?SeekPositionTicks=${seekPositionMs.coerceAtLeast(0L) * 10_000L}"
                } else ""
            val req =
                Request.Builder()
                    .url("${a.baseUrl}/Sessions/$sessionId/Playing/$command$query")
                    .header("Authorization", a.authHeader)
                    .post(ByteArray(0).toRequestBody(null))
                    .build()
            runCatching { http.newCall(req).execute().use { it.isSuccessful } }.getOrDefault(false)
        }

    suspend fun sendCommand(
        sessionId: String,
        name: String,
        arguments: Map<String, String> = emptyMap(),
    ): Boolean =
        withContext(Dispatchers.IO) {
            val a = auth() ?: return@withContext false
            val argsJson = JSONObject()
            arguments.forEach { (k, v) -> argsJson.put(k, v) }
            val body = JSONObject().put("Name", name).put("Arguments", argsJson)
            val req =
                Request.Builder()
                    .url("${a.baseUrl}/Sessions/$sessionId/Command")
                    .header("Authorization", a.authHeader)
                    .post(body.toString().toRequestBody(JSON_MEDIA))
                    .build()
            runCatching { http.newCall(req).execute().use { it.isSuccessful } }.getOrDefault(false)
        }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        private fun normalizeUuid(raw: String): String {
            if (raw.contains('-') || raw.length != 32) return raw
            return "${raw.substring(0, 8)}-${raw.substring(8, 12)}-${raw.substring(12, 16)}-${raw.substring(16, 20)}-${raw.substring(20, 32)}"
        }
    }
}
