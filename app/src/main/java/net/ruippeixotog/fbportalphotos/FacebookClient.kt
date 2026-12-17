package net.ruippeixotog.fbportalphotos

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A Graph API error. [isAuthError] means the saved login no longer works and the user has to reconnect. */
class GraphException(
    message: String,
    val code: Int = 0,
    val subcode: Int = 0,
) : IOException(message) {
    val isAuthError: Boolean get() = code == 190 || code == 102 || code == 10 || code in 200..299
}

data class DeviceCode(
    val code: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int,
)

data class TokenInfo(
    val token: String,
    /** Epoch millis, or 0 when Facebook didn't say. */
    val expiresAt: Long,
    /** Epoch millis, or 0 when Facebook didn't say. */
    val dataAccessExpiresAt: Long,
)

sealed class DeviceLoginStatus {
    object Pending : DeviceLoginStatus()
    object SlowDown : DeviceLoginStatus()
    object Expired : DeviceLoginStatus()
    data class Done(val token: TokenInfo) : DeviceLoginStatus()
}

data class RemotePhoto(
    val id: String,
    val url: String,
    val width: Int,
    val height: Int,
    /** Epoch millis, or 0 when unknown. */
    val createdAt: Long,
)

/**
 * Minimal Graph API client covering device login, token extension and photo listing.
 * All calls block; run them off the main thread.
 */
object FacebookClient {
    private val base get() = "https://graph.facebook.com/${BuildConfig.FB_GRAPH_VERSION}"
    private val appToken get() = "${BuildConfig.FB_APP_ID}|${BuildConfig.FB_CLIENT_TOKEN}"

    const val PERMISSIONS = "public_profile,user_photos"

    val isConfigured: Boolean
        get() = BuildConfig.FB_APP_ID.isNotBlank() && BuildConfig.FB_CLIENT_TOKEN.isNotBlank()

    fun startDeviceLogin(): DeviceCode {
        val json = post(
            "$base/device/login",
            mapOf("access_token" to appToken, "scope" to PERMISSIONS),
        )
        return DeviceCode(
            code = json.getString("code"),
            userCode = json.getString("user_code"),
            verificationUri = json.optString("verification_uri", "https://www.facebook.com/device"),
            expiresInSeconds = json.optInt("expires_in", 420),
            intervalSeconds = json.optInt("interval", 5).coerceAtLeast(5),
        )
    }

    fun pollDeviceLogin(code: String): DeviceLoginStatus {
        return try {
            val json = post(
                "$base/device/login_status",
                mapOf("access_token" to appToken, "code" to code),
            )
            DeviceLoginStatus.Done(parseToken(json, json.getString("access_token")))
        } catch (e: GraphException) {
            when (e.subcode) {
                1349174 -> DeviceLoginStatus.Pending
                1349172 -> DeviceLoginStatus.SlowDown
                1349152 -> DeviceLoginStatus.Expired
                else -> throw e
            }
        }
    }

    /**
     * Extends a user token the same way Meta's Android SDK does once a day for its own logins
     * (`grant_type=fb_extend_sso_token`). This is not a documented public endpoint and may stop working.
     */
    fun extendToken(token: String): TokenInfo {
        val json = get(
            "$base/oauth/access_token",
            mapOf(
                "grant_type" to "fb_extend_sso_token",
                "client_id" to BuildConfig.FB_APP_ID,
                "fields" to "access_token,expires_at,expires_in,data_access_expiration_time",
                "access_token" to token,
            ),
        )
        val newToken = json.optString("access_token").ifBlank { token }
        return parseToken(json, newToken)
    }

    fun userName(token: String): String =
        get("$base/me", mapOf("fields" to "name", "access_token" to token)).optString("name")

    /** Whether the user left the photos permission switched on when they logged in. */
    fun hasPhotoPermission(token: String): Boolean {
        val data = get("$base/me/permissions", mapOf("access_token" to token)).getJSONArray("data")
        for (i in 0 until data.length()) {
            val p = data.getJSONObject(i)
            if (p.optString("permission") == "user_photos" && p.optString("status") == "granted") return true
        }
        return false
    }

    /**
     * Lists photos for [filter]. [maxSide] picks, for each photo, the smallest stored size that still
     * covers the screen.
     */
    fun listPhotos(token: String, filter: PhotoFilter, maxSide: Int): List<RemotePhoto> {
        val types = when (filter) {
            PhotoFilter.UPLOADED -> listOf("uploaded")
            PhotoFilter.TAGGED -> listOf("tagged")
            PhotoFilter.ALL -> listOf("uploaded", "tagged")
        }
        val byId = LinkedHashMap<String, RemotePhoto>()
        for (type in types) {
            var url: String? = buildUrl(
                "$base/me/photos",
                mapOf(
                    "type" to type,
                    "fields" to "id,images,created_time,width,height",
                    "limit" to "100",
                    "access_token" to token,
                ),
            )
            while (url != null) {
                val page = request(url, "GET", null)
                val data = page.getJSONArray("data")
                for (i in 0 until data.length()) {
                    parsePhoto(data.getJSONObject(i), maxSide)?.let { byId.putIfAbsent(it.id, it) }
                }
                url = page.optJSONObject("paging")?.optString("next")?.takeIf { it.isNotBlank() }
            }
        }
        return byId.values.toList()
    }

    private fun parsePhoto(o: JSONObject, maxSide: Int): RemotePhoto? {
        val images = o.optJSONArray("images") ?: return null
        var best: JSONObject? = null
        var largest: JSONObject? = null
        for (i in 0 until images.length()) {
            val img = images.getJSONObject(i)
            val side = maxOf(img.optInt("width"), img.optInt("height"))
            if (largest == null || side > maxOf(largest.optInt("width"), largest.optInt("height"))) largest = img
            if (side >= maxSide &&
                (best == null || side < maxOf(best.optInt("width"), best.optInt("height")))
            ) best = img
        }
        val chosen = best ?: largest ?: return null
        return RemotePhoto(
            id = o.getString("id"),
            url = chosen.getString("source"),
            width = chosen.optInt("width"),
            height = chosen.optInt("height"),
            createdAt = parseTime(o.optString("created_time")),
        )
    }

    private fun parseTime(s: String): Long = try {
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", java.util.Locale.US).parse(s)?.time ?: 0
    } catch (_: Exception) {
        0
    }

    private fun parseToken(json: JSONObject, token: String): TokenInfo {
        val now = System.currentTimeMillis()
        val expiresAt = when {
            json.optLong("expires_at") > 0 -> json.optLong("expires_at") * 1000
            json.optLong("expires_in") > 0 -> now + json.optLong("expires_in") * 1000
            else -> 0
        }
        val dataAccess = json.optLong("data_access_expiration_time").let { if (it > 0) it * 1000 else 0 }
        return TokenInfo(token, expiresAt, dataAccess)
    }

    private fun get(url: String, params: Map<String, String>) = request(buildUrl(url, params), "GET", null)

    private fun post(url: String, params: Map<String, String>) = request(url, "POST", encode(params))

    private fun buildUrl(url: String, params: Map<String, String>) = "$url?${encode(params)}"

    private fun encode(params: Map<String, String>) = params.entries.joinToString("&") { (k, v) ->
        "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
    }

    private fun request(url: String, method: String, body: String?): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val json = try {
                JSONObject(text)
            } catch (_: Exception) {
                throw IOException("Unexpected response from Facebook (HTTP $status)")
            }
            json.optJSONObject("error")?.let { err ->
                throw GraphException(
                    err.optString("error_user_msg").ifBlank { err.optString("message", "Facebook error") },
                    err.optInt("code"),
                    err.optInt("error_subcode"),
                )
            }
            if (status !in 200..299) throw IOException("Facebook returned HTTP $status")
            return json
        } finally {
            conn.disconnect()
        }
    }
}
