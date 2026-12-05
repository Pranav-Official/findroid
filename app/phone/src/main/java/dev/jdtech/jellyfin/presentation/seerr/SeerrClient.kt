package dev.jdtech.jellyfin.presentation.seerr

import android.content.Context
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.api.JellyfinApi
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal enum class SeerrFeed(val endpoint: String, val kind: String? = null) {
    Trending("discover/trending"),
    Movies("discover/movies", "movie"),
    Shows("discover/tv", "tv"),
    Requests("request"),
}

internal data class SeerrQualityProfile(val id: Int, val name: String)

internal data class SeerrQuality(
    val serverId: Int,
    val defaultProfileId: Int?,
    val profiles: List<SeerrQualityProfile>,
)

internal data class SeerrQualityChoice(val serverId: Int, val profileId: Int)

internal data class SeerrSeason(
    val number: Int,
    val status: Int,
    val name: String = "",
    val poster: String? = null,
    val episodeCount: Int = 0,
)

internal data class SeerrTitle(
    val id: Int,
    val kind: String,
    val name: String,
    val overview: String,
    val poster: String?,
    val backdrop: String?,
    val year: String,
    val status: Int,
    val seasons: List<SeerrSeason>,
    val anime: Boolean = false,
    val metadata: String = "{}",
) {
    val key
        get() = "$kind-$id"

    fun canRequest(): Boolean =
        when {
            status == 5 || status == 6 -> false
            kind == "movie" -> status !in 2..4
            else -> seasons.any { it.status !in 2..5 }
        }
}

internal data class SeerrRequest(
    val id: Int,
    val title: SeerrTitle,
    val status: Int,
    val seasons: List<Int>,
)

internal data class SeerrPage<T>(
    val results: List<T>,
    val more: Boolean,
    val consumed: Int = results.size,
)

internal data class SeerrConnection(
    val address: String,
    val name: String,
    val userId: Int,
    val partial: Boolean,
    val specials: Boolean,
    val cookies: Map<String, String>,
    val followJellyfin: Boolean = false,
    val port: Int = 5055,
)

private val allowedCookies = setOf("connect.sid", "_csrf", "XSRF-TOKEN")

@Singleton
internal class SeerrClient
@Inject
constructor(@ApplicationContext context: Context, private val jellyfin: JellyfinApi) {
    private val preferences = context.getSharedPreferences("findroid_seerr", Context.MODE_PRIVATE)
    private val reads = SeerrReadCache()
    private val _changes = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val changes: SharedFlow<String> = _changes.asSharedFlow()
    private val http =
        OkHttpClient.Builder()
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    suspend fun saved(profile: String): SeerrConnection? =
        withContext(Dispatchers.IO) {
            runCatching {
                    val json = JSONObject(preferences.getString(profile, null) ?: return@runCatching null)
                    val cookies = json.getJSONObject("cookies")
                    SeerrConnection(
                        json.getString("address"),
                        json.getString("name"),
                        json.getInt("id"),
                        json.getBoolean("partial"),
                        json.optBoolean("specials"),
                        cookies
                            .keys()
                            .asSequence()
                            .filter { it in allowedCookies }
                            .associateWith(cookies::getString),
                        json.optBoolean("followJellyfin"),
                        json.optInt("port", 5055),
                    )
                }
                .getOrNull()
        }

    suspend fun connect(
        profile: String,
        address: String,
        account: String,
        password: String,
        local: Boolean,
        followJellyfin: Boolean,
        port: Int,
    ): SeerrConnection {
        val input = if (followJellyfin) jellyfinAddress(port) else address.trim()
        val base = (if ("://" in input) input else "http://$input").toHttpUrlOrNull()
        require(
            base != null &&
                base.username.isEmpty() &&
                base.password.isEmpty() &&
                base.query == null &&
                base.fragment == null,
        ) {
            "Enter a valid Seerr address."
        }
        val canonical = base.toString().trimEnd('/')
        val cookies = mutableMapOf<String, String>()
        val public =
            fetch(canonical, cookies, "settings/public", collect = cookies, signingIn = true)
        check(public.optBoolean("initialized", true)) {
            "Finish setting up Seerr before connecting Findroid."
        }
        check(public.optBoolean(if (local) "localLogin" else "mediaServerLogin", true)) {
            "This sign-in method is turned off on your Seerr server."
        }
        val user =
            fetch(
                canonical,
                cookies,
                if (local) "auth/local" else "auth/jellyfin",
                body =
                    JSONObject()
                        .put(if (local) "email" else "username", account.trim())
                        .put("password", password),
                collect = cookies,
                signingIn = true,
            )
        val id = user.optInt("id")
        check(id > 0) { "Seerr did not return a user account." }
        check("connect.sid" in cookies) {
            "Seerr did not return a session cookie. Check its HTTPS or reverse proxy setup."
        }
        val connection =
            SeerrConnection(
                canonical,
                user.nonBlank("displayName") ?: account.trim(),
                id,
                public.optBoolean("partialRequestsEnabled", true),
                public.optBoolean("enableSpecialEpisodes"),
                cookies.toMap(),
                followJellyfin,
                port,
            )
        save(profile, connection)
        return connection
    }

    private fun jellyfinAddress(port: Int): String {
        require(port in 1..65535) { "Enter a port from 1 to 65535." }
        val base =
            jellyfin.api.baseUrl?.toHttpUrlOrNull()
                ?: throw IOException("Connect to Jellyfin first.")
        return base
            .newBuilder()
            .port(port)
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
    }

    fun endpoint(connection: SeerrConnection): String =
        if (connection.followJellyfin) jellyfinAddress(connection.port) else connection.address

    suspend fun configure(
        profile: String,
        followJellyfin: Boolean,
        port: Int,
        address: String,
    ): SeerrConnection {
        val current = saved(profile) ?: throw IOException("Connect to Seerr first.")
        require(port in 1..65535) { "Enter a port from 1 to 65535." }
        val manual = address.trim().toHttpUrlOrNull()
        require(
            followJellyfin ||
                (manual != null &&
                    manual.username.isEmpty() &&
                    manual.password.isEmpty() &&
                    manual.query == null &&
                    manual.fragment == null),
        ) {
            "Enter a valid Seerr address."
        }
        val next =
            current.copy(
                address =
                    if (followJellyfin) jellyfinAddress(port) else manual.toString().trimEnd('/'),
                followJellyfin = followJellyfin,
                port = port,
            )
        save(profile, next)
        return next
    }

    suspend fun importConnection(profile: String, connection: SeerrConnection) {
        save(profile, connection)
    }

    private suspend fun save(profile: String, connection: SeerrConnection) {
        saved(profile)?.let(reads::clear)
        preferences
            .edit()
            .putString(
                profile,
                JSONObject()
                    .put("address", connection.address)
                    .put("name", connection.name)
                    .put("id", connection.userId)
                    .put("partial", connection.partial)
                    .put("specials", connection.specials)
                    .put("cookies", JSONObject(connection.cookies))
                    .put("followJellyfin", connection.followJellyfin)
                    .put("port", connection.port)
                    .toString(),
            )
            .apply()
        _changes.tryEmit(profile)
    }

    suspend fun disconnect(profile: String, connection: SeerrConnection) {
        saved(profile)?.let(reads::clear)
        preferences.edit().remove(profile).apply()
        reads.clear(connection)
        try {
            fetch(
                endpoint(connection),
                connection.cookies,
                "auth/logout",
                body = JSONObject(),
                timeout = 3,
            )
        } catch (_: IOException) {
            // The local sign-out is complete even if Seerr is offline.
        }
    }

    suspend fun browse(
        connection: SeerrConnection,
        feed: SeerrFeed,
        query: String,
        page: Int,
        filters: Map<String, String> = emptyMap(),
    ): SeerrPage<SeerrTitle> {
        val params = mutableMapOf("page" to page.toString())
        if (query.isNotBlank()) params["query"] = query
        else if (feed in listOf(SeerrFeed.Movies, SeerrFeed.Shows)) params.putAll(filters)
        val data =
            fetch(
                endpoint(connection),
                connection.cookies,
                if (query.isNotBlank()) "search" else feed.endpoint,
                params,
            )
        val titles =
            data.objects("results").mapNotNull { it.toTitle(feed.kind, connection.specials) }
        return SeerrPage(titles, data.optInt("totalPages", page) > page)
    }

    suspend fun title(connection: SeerrConnection, kind: String, id: Int): SeerrTitle {
        val data = fetch(endpoint(connection), connection.cookies, "$kind/$id")
        return data.toTitle(kind, connection.specials)
            ?: throw IOException("Seerr did not return this title.")
    }

    suspend fun resolveTitle(
        connection: SeerrConnection,
        kind: String,
        tmdbId: Int?,
        name: String,
        year: Int?,
    ): SeerrTitle? {
        require(kind in listOf("movie", "tv"))
        if (tmdbId != null && tmdbId > 0) {
            return title(connection, kind, tmdbId)
        }
        val query = name.trim()
        if (query.isEmpty()) return null
        val page = browse(connection, if (kind == "tv") SeerrFeed.Shows else SeerrFeed.Movies, query, 1)
        val matched = pickSeerrSearchMatch(page.results, kind, query, year) ?: return null
        return title(connection, kind, matched.id)
    }

    suspend fun filterOptions(
        connection: SeerrConnection,
        kind: String,
        section: String,
        query: String = "",
        region: String = "US",
    ): JSONObject {
        require(kind in listOf("movie", "tv"))
        val path =
            when (section) {
                "genres",
                "certifications" -> "$section/$kind"
                "languages" -> "languages"
                "regions" -> "watchproviders/regions"
                "providers" -> "watchproviders/${if (kind == "movie") "movies" else "tv"}"
                "keywords" -> "search/keyword"
                "company" -> "search/company"
                else -> error("Unsupported filter options")
            }
        val params =
            when (section) {
                "keywords",
                "company" -> mapOf("query" to query)
                "providers" -> mapOf("watchRegion" to region)
                else -> emptyMap()
            }
        return fetchDecoded(endpoint(connection), connection.cookies, path, params) {
            if (it.trimStart().startsWith("[")) JSONObject().put("results", JSONArray(it))
            else JSONObject(it)
        }
    }

    suspend fun details(
        connection: SeerrConnection,
        kind: String,
        id: Int,
        section: String,
        number: Int = 0,
        page: Int = 1,
    ): JSONObject {
        require(kind in listOf("movie", "tv") && id > 0)
        val path =
            when (section) {
                "recommendations",
                "similar" -> "$kind/$id/$section"
                "ratings" -> if (kind == "movie") "movie/$id/ratingscombined" else "tv/$id/ratings"
                "person" -> "person/$id"
                "credits" -> "person/$id/combined_credits"
                "collection" -> "collection/$id"
                "season" -> {
                    require(kind == "tv" && number >= 0)
                    "tv/$id/season/$number"
                }
                else -> error("Unsupported detail section")
            }
        return try {
            fetch(
                endpoint(connection),
                connection.cookies,
                path,
                if (section in listOf("recommendations", "similar"))
                    mapOf("page" to page.toString())
                else emptyMap(),
            )
        } catch (error: SeerrHttpError) {
            if (section == "ratings" && error.status == 404) JSONObject() else throw error
        }
    }

    suspend fun quality(connection: SeerrConnection, title: SeerrTitle): SeerrQuality? {
        val address = endpoint(connection)
        val cookies = connection.cookies
        val user = fetch(address, cookies, "auth/me")
        // ADMIN, MANAGE_REQUESTS and REQUEST_ADVANCED match Seerr's request form.
        if (user.optInt("permissions") and (2 or 16 or 8192) == 0) return null

        val service = if (title.kind == "movie") "service/radarr" else "service/sonarr"
        val serverId =
            fetchDecoded(address, cookies, service, decode = ::JSONArray)
                .objects()
                .firstOrNull { it.optBoolean("isDefault") && !it.optBoolean("is4k") }
                ?.nonNegativeId("id") ?: return null
        val details = fetch(address, cookies, "$service/$serverId")
        val profiles =
            details.objects("profiles").mapNotNull { profile ->
                val id = profile.nonNegativeId("id") ?: return@mapNotNull null
                val name = profile.nonBlank("name") ?: return@mapNotNull null
                SeerrQualityProfile(id, name)
            }
        if (profiles.isEmpty()) return null
        val server = details.optJSONObject("server")
        val default = if (title.anime) server?.nonNegativeId("activeAnimeProfileId") else null
        val rule =
            try {
                fetch(
                        address,
                        cookies,
                        "overrideRule/advancedRequest",
                        timeout = 4,
                        body =
                            JSONObject()
                                .put("mediaType", title.kind)
                                .put("tmdbId", title.id)
                                .put("is4k", false)
                                .put("serviceId", serverId)
                                .put("requestUser", connection.userId),
                    )
                    .nonNegativeId("profileId")
            } catch (_: IOException) {
                null
            }
        return SeerrQuality(
            serverId,
            rule ?: default ?: server?.nonNegativeId("activeProfileId"),
            profiles,
        )
    }

    suspend fun request(
        connection: SeerrConnection,
        title: SeerrTitle,
        seasons: List<Int>,
        quality: SeerrQualityChoice?,
    ): Int {
        val body = JSONObject().put("mediaType", title.kind).put("mediaId", title.id)
        if (quality != null) {
            body
                .put("serverId", quality.serverId)
                .put("profileId", quality.profileId)
                .put("is4k", false)
        }
        if (title.kind == "tv") {
            require(!connection.partial || seasons.isNotEmpty()) { "Select at least one season." }
            body.put("seasons", if (connection.partial) JSONArray(seasons) else "all")
        }
        val receipt =
            try {
                fetch(endpoint(connection), connection.cookies, "request", body = body)
            } finally {
                // The server may have created the request before the connection failed.
                reads.clear(connection)
            }
        if (receipt.optInt("id") <= 0) {
            throw IOException(
                "Seerr did not confirm this request. Check My requests before retrying.",
            )
        }
        return receipt.optInt("status")
    }

    suspend fun requests(connection: SeerrConnection, offset: Int): SeerrPage<SeerrRequest> =
        coroutineScope {
            val data =
                fetch(
                    endpoint(connection),
                    connection.cookies,
                    "request",
                    mapOf(
                        "requestedBy" to connection.userId.toString(),
                        "take" to "15",
                        "skip" to offset.toString(),
                        "sort" to "added",
                    ),
                )
            val results = data.objects("results")
            val permits = Semaphore(5)
            val requests =
                results
                    .map { entry ->
                        async {
                            val media = entry.optJSONObject("media") ?: return@async null
                            val kind = entry.nonBlank("type") ?: media.nonBlank("mediaType")
                            val id = media.optInt("tmdbId")
                            if (kind !in listOf("movie", "tv") || id <= 0) return@async null
                            val item = permits.withPermit {
                                try {
                                    title(connection, kind!!, id)
                                } catch (_: IOException) {
                                    SeerrTitle(
                                        id,
                                        kind!!,
                                        if (kind == "tv") "TV show" else "Movie",
                                        "",
                                        null,
                                        null,
                                        "",
                                        media.optInt("status"),
                                        emptyList(),
                                    )
                                }
                            }
                            SeerrRequest(
                                entry.optInt("id"),
                                item,
                                entry.optInt("status"),
                                entry.objects("seasons").map { it.optInt("seasonNumber") },
                            )
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
            val total = data.optJSONObject("pageInfo")?.optInt("results", -1) ?: -1
            SeerrPage(
                requests,
                if (total >= 0) offset + results.size < total else results.size == 15,
                results.size,
            )
        }

    private suspend fun fetch(
        address: String,
        cookies: Map<String, String>,
        route: String,
        query: Map<String, String> = emptyMap(),
        body: JSONObject? = null,
        collect: MutableMap<String, String>? = null,
        signingIn: Boolean = false,
        timeout: Int = 20,
    ): JSONObject =
        fetchDecoded(address, cookies, route, query, body, collect, signingIn, timeout) {
            if (it.isBlank()) JSONObject() else JSONObject(it)
        }

    private suspend fun <T> fetchDecoded(
        address: String,
        cookies: Map<String, String>,
        route: String,
        query: Map<String, String> = emptyMap(),
        body: JSONObject? = null,
        collect: MutableMap<String, String>? = null,
        signingIn: Boolean = false,
        timeout: Int = 20,
        decode: (String) -> T,
    ): T {
        val url =
            address.toHttpUrlOrNull()?.newBuilder()?.addPathSegments("api/v1/$route")
                ?: throw IOException("Enter a valid Seerr address.")
        query.forEach { (key, value) ->
            // Seerr requires escaped query values and rejects "+" for spaces.
            val encoded = URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("*", "%2A")
            url.addEncodedQueryParameter(key, encoded)
        }
        val builder = Request.Builder().url(url.build()).header("Accept", "application/json")
        if (cookies.isNotEmpty()) {
            builder.header(
                "Cookie",
                cookies.entries.joinToString("; ") { (key, value) -> "$key=$value" },
            )
        }
        cookies["XSRF-TOKEN"]?.let { builder.header("X-XSRF-TOKEN", it) }
        body?.let { builder.post(it.toString().toRequestBody("application/json".toMediaType())) }
        val request = builder.build()
        val session = cookies["connect.sid"]
        val raw =
            if (body == null && !signingIn && collect == null && session != null) {
                val key = ReadKey(address, session, request.url.toString())
                val ttl = if (route in setOf("request", "auth/me")) 30_000L else 120_000L
                reads.get(key, ttl, cacheable = { !isEmptySearch(route, it) }) {
                    readWithRetry(request, route).also { decodeResponse(it, decode) }
                }
            } else {
                withContext(Dispatchers.IO) {
                    execute(request, timeout * 1_000L, signingIn, collect)
                }
            }
        return withContext(Dispatchers.Default) { decodeResponse(raw, decode) }
    }

    private suspend fun readWithRetry(request: Request, route: String): String {
        // Repeating a read is safe. Sign-in and media requests are never retried here.
        val deadline = SystemClock.elapsedRealtime() + 22_000L
        for (attempt in 0..2) {
            if (attempt > 0) delay(if (attempt == 1) 300L else 900L)
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) throw IOException("Seerr took too long to respond.")
            try {
                val raw = execute(request, timeoutMillis = remaining)
                // Seerr turns upstream search errors into HTTP 200 with empty results.
                if (attempt < 2 && isEmptySearch(route, raw)) continue
                return raw
            } catch (error: IOException) {
                val cause = error.cause
                val transient =
                    (error is SeerrHttpError && error.status in setOf(408, 500, 502, 503, 504)) ||
                        cause is SocketException ||
                        cause is InterruptedIOException ||
                        cause is UnknownHostException ||
                        cause is EOFException
                if (attempt == 2 || !transient) throw error
            }
        }
        error("The final read attempt must return a result.")
    }

    private fun execute(
        request: Request,
        timeoutMillis: Long,
        signingIn: Boolean = false,
        collect: MutableMap<String, String>? = null,
    ): String {
        val call = http.newCall(request)
        call.timeout().timeout(timeoutMillis, TimeUnit.MILLISECONDS)
        val response =
            try {
                call.execute()
            } catch (error: IOException) {
                throw IOException("Could not reach Seerr. Check its address and connection.", error)
            }
        response.use {
            val raw =
                try {
                    it.body.string()
                } catch (error: IOException) {
                    throw IOException(
                        "Could not finish reading from Seerr. Check its connection.",
                        error,
                    )
                }
            if (!it.isSuccessful || it.code == 202) {
                val error =
                    when (it.code) {
                        401 ->
                            if (signingIn)
                                "Seerr rejected the sign-in. Check your account and password."
                            else "Your Seerr session expired. Sign in again from Connection."
                        403 ->
                            if (signingIn) "This account cannot sign in to Seerr."
                            else
                                responseMessage(raw)
                                    ?: "Seerr denied this action. Check your account permissions."
                        202,
                        400,
                        409,
                        429 -> responseMessage(raw)
                        else -> null
                    }
                throw SeerrHttpError(it.code, error ?: "Seerr returned HTTP ${it.code}.")
            }
            if (collect != null) {
                it.headers("Set-Cookie").forEach { cookie ->
                    val pair = cookie.substringBefore(';').split('=', limit = 2)
                    if (pair.size == 2 && pair[0] in allowedCookies) {
                        if (pair[1].isEmpty()) collect.remove(pair[0])
                        else collect[pair[0]] = pair[1]
                    }
                }
            }
            return raw
        }
    }

    private fun <T> decodeResponse(raw: String, decode: (String) -> T): T = runCatching {
        decode(raw)
    }
        .getOrElse { throw IOException("Seerr returned an unreadable response.") }
}

private fun isEmptySearch(route: String, raw: String): Boolean =
    route in setOf("search", "search/keyword", "search/company") &&
        runCatching { JSONObject(raw).optJSONArray("results")?.length() == 0 }.getOrDefault(false)

private class SeerrHttpError(val status: Int, message: String) : IOException(message)

private data class ReadKey(val address: String, val session: String, val path: String) {
    override fun toString(): String = "Seerr read"
}

private class SeerrReadCache {
    private class Entry(val response: Deferred<String>, var expiresAt: Long = Long.MAX_VALUE)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reads = LinkedHashMap<ReadKey, Entry>(16, 0.75f, true)

    suspend fun get(
        key: ReadKey,
        ttl: Long,
        cacheable: (String) -> Boolean,
        read: suspend () -> String,
    ): String {
        val response =
            synchronized(reads) {
                val cached = reads[key]
                if (cached != null && SystemClock.elapsedRealtime() < cached.expiresAt) {
                    cached.response
                } else {
                    lateinit var entry: Entry
                    val pending =
                        scope.async(start = CoroutineStart.LAZY) {
                            read().also { raw ->
                                if (!cacheable(raw))
                                    synchronized(reads) {
                                        if (reads[key] === entry) reads.remove(key)
                                    }
                            }
                        }
                    entry = Entry(pending)
                    reads[key] = entry
                    if (reads.size > 100) reads.remove(reads.keys.first())
                    pending.invokeOnCompletion { failure ->
                        synchronized(reads) {
                            if (reads[key] === entry) {
                                if (failure == null)
                                    entry.expiresAt = SystemClock.elapsedRealtime() + ttl
                                else reads.remove(key)
                            }
                        }
                    }
                    pending
                }
            }
        return response.await()
    }

    fun clear(connection: SeerrConnection) {
        val session = connection.cookies["connect.sid"]
        synchronized(reads) { reads.keys.removeAll { it.session == session } }
    }
}

private fun responseMessage(body: String): String? = runCatching {
    JSONObject(body).let { it.nonBlank("message") ?: it.nonBlank("error") }
}
    .getOrNull()
    ?.takeIf { it.length < 320 }

private fun JSONObject.nonNegativeId(name: String): Int? = optInt(name, -1).takeIf { it >= 0 }

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)

private fun JSONObject.nonBlank(name: String): String? =
    optString(name).takeIf { !isNull(name) && it.isNotBlank() }

private fun JSONObject.objects(name: String): List<JSONObject> {
    val array = optJSONArray(name) ?: return emptyList()
    return array.objects()
}

private val artworkPath = Regex("/[A-Za-z0-9_-]+\\.(jpg|png|webp)")

private fun JSONObject.artwork(field: String, size: String) =
    nonBlank(field)?.takeIf(artworkPath::matches)?.let { "https://image.tmdb.org/t/p/$size$it" }

internal fun JSONObject.toTitle(defaultKind: String?, specials: Boolean): SeerrTitle? {
    val kind = nonBlank("mediaType") ?: defaultKind ?: return null
    val id = optInt("id")
    if (kind !in listOf("movie", "tv") || id <= 0) return null
    val media = optJSONObject("mediaInfo")
    val availability =
        media?.objects("seasons").orEmpty().associate {
            it.optInt("seasonNumber") to it.optInt("status")
        }
    val requested =
        media
            ?.objects("requests")
            .orEmpty()
            .filter { !it.optBoolean("is4k") && it.optInt("status") in listOf(1, 2, 5) }
            .flatMap { it.objects("seasons") }
            .filter { it.optInt("status") in listOf(1, 2, 5) }
            .map { it.optInt("seasonNumber") }
            .toSet()
    return SeerrTitle(
        id,
        kind,
        nonBlank("title") ?: nonBlank("name") ?: "Untitled",
        nonBlank("overview").orEmpty(),
        artwork("posterPath", "w500"),
        artwork("backdropPath", "w1280"),
        (nonBlank("releaseDate") ?: nonBlank("firstAirDate")).orEmpty().take(4),
        media?.optInt("status") ?: 0,
        objects("seasons")
            .mapNotNull { season ->
                val number = season.optInt("seasonNumber", -1)
                if (number < 0 || number == 0 && !specials || season.optInt("episodeCount", 1) <= 0)
                    return@mapNotNull null
                SeerrSeason(
                    number = number,
                    status =
                        availability[number]?.takeIf { it in 2..5 }
                            ?: if (number in requested) 2 else 0,
                    name = season.nonBlank("name").orEmpty(),
                    poster = season.artwork("posterPath", "w500"),
                    episodeCount = season.optInt("episodeCount", 0),
                )
            }
            .distinctBy { it.number }
            .sortedBy { it.number },
        anime = kind == "tv" && objects("keywords").any { it.optInt("id") == 210024 },
        metadata = toString(),
    )
}

private fun normalizeSeerrTitle(value: String): String =
    buildString(value.length) {
        value.forEach { ch -> if (ch.isLetterOrDigit()) append(ch.lowercaseChar()) }
    }

internal fun pickSeerrSearchMatch(
    results: List<SeerrTitle>,
    kind: String,
    name: String,
    year: Int?,
): SeerrTitle? {
    val target = normalizeSeerrTitle(name)
    val candidates = results.filter { it.kind == kind && it.id > 0 }
    if (candidates.isEmpty()) return null

    fun exactName(title: SeerrTitle): Boolean {
        if (target.isEmpty()) return false
        if (normalizeSeerrTitle(title.name) == target) return true
        val raw = runCatching { JSONObject(title.metadata) }.getOrNull() ?: return false
        return listOf("title", "name", "originalTitle", "originalName").any { field ->
            raw.nonBlank(field)?.let(::normalizeSeerrTitle) == target
        }
    }

    fun yearClose(title: SeerrTitle): Boolean {
        val got = title.year.toIntOrNull() ?: return false
        return year != null && kotlin.math.abs(year - got) <= 1
    }

    return candidates.firstOrNull { exactName(it) && yearClose(it) }
        ?: candidates.firstOrNull(::exactName)
        ?: candidates.firstOrNull(::yearClose)
        ?: candidates.firstOrNull()
}
