package dev.jdtech.jellyfin.presentation.pairing

import android.util.Base64
import java.util.UUID
import org.json.JSONObject

data class PairedJellyfin(
    val serverUrl: String,
    val serverId: String?,
    val serverName: String,
    val userId: UUID,
    val userName: String,
    val accessToken: String,
)

data class PairedSeerr(
    val address: String,
    val name: String,
    val userId: Int,
    val partial: Boolean,
    val specials: Boolean,
    val followJellyfin: Boolean,
    val port: Int,
    val cookies: Map<String, String>,
)

data class PairingPayload(
    val version: Int,
    val jellyfin: PairedJellyfin,
    val seerr: PairedSeerr?,
)

object PairingParser {
    private val allowedCookies = setOf("connect.sid", "_csrf", "XSRF-TOKEN")

    fun parse(rawInput: String): Result<PairingPayload> = runCatching {
        val trimmed = rawInput.trim()
        require(trimmed.startsWith("findroid://pair", ignoreCase = true)) {
            "Not a Findroid pairing QR code."
        }
        val query = trimmed.substringAfter("?", "")
        val params =
            query
                .split("&")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null
                    else part.substring(0, idx) to part.substring(idx + 1)
                }
                .toMap()
        val encoded =
            params["d"]?.takeIf { it.isNotBlank() }
                ?: error("Pairing code is missing profile data.")
        val decodedBytes =
            Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val root = JSONObject(String(decodedBytes, Charsets.UTF_8))
        val version = root.optInt("v", 1)
        require(version == 1) { "Unsupported pairing version ($version). Update Findroid." }

        val j = root.optJSONObject("j") ?: error("Missing Jellyfin account details.")
        val url = j.optString("url").trim().trimEnd('/')
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "Invalid Jellyfin server URL."
        }
        val host =
            runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("").trim('[', ']')
        require(
            !host.equals("localhost", ignoreCase = true) &&
                host != "127.0.0.1" &&
                host != "::1" &&
                host != "0.0.0.0",
        ) {
            "This QR code points to localhost. Choose your Home Wi-Fi or Tailscale address in Findroid Desktop and scan again."
        }
        val uidStr = normalizeUuid(j.optString("uid").trim())
        val userId =
            runCatching { UUID.fromString(uidStr) }.getOrNull()
                ?: error("Invalid Jellyfin user ID.")
        val token = j.optString("tok").trim()
        require(token.isNotBlank()) { "Missing Jellyfin access token." }

        val jellyfin =
            PairedJellyfin(
                serverUrl = url,
                serverId = j.optString("sid").trim().takeIf { it.isNotEmpty() },
                serverName = j.optString("sn").trim().ifBlank { "Jellyfin" },
                userId = userId,
                userName = j.optString("un").trim().ifBlank { "User" },
                accessToken = token,
            )

        val seerr =
            root.optJSONObject("s")?.let { s ->
                val sUrl = s.optString("url").trim().trimEnd('/')
                val cookiesObj = s.optJSONObject("c")
                val cookies = buildMap {
                    if (cookiesObj != null) {
                        val keys = cookiesObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            if (k in allowedCookies) {
                                val v = cookiesObj.optString(k)
                                if (v.isNotEmpty()) put(k, v)
                            }
                        }
                    }
                }
                if (sUrl.startsWith("http://") || sUrl.startsWith("https://")) {
                    PairedSeerr(
                        address = sUrl,
                        name = s.optString("n").trim().ifBlank { jellyfin.userName },
                        userId = s.optInt("id", 0),
                        partial = s.optBoolean("p", true),
                        specials = s.optBoolean("sp", false),
                        followJellyfin = s.optBoolean("fj", false),
                        port = s.optInt("pt", 5055).coerceIn(1, 65535),
                        cookies = cookies,
                    )
                } else {
                    null
                }
            }

        PairingPayload(version = version, jellyfin = jellyfin, seerr = seerr)
    }

    private fun normalizeUuid(raw: String): String {
        if (raw.contains('-') || raw.length != 32) return raw
        return "${raw.substring(0, 8)}-${raw.substring(8, 12)}-${raw.substring(12, 16)}-${raw.substring(16, 20)}-${raw.substring(20, 32)}"
    }
}
