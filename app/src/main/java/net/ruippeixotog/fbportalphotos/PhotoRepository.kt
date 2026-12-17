package net.ruippeixotog.fbportalphotos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Keeps the Facebook login alive, the list of photos to show, and a disk cache of downloaded images.
 * Facebook's image URLs expire, so the list is re-fetched on every sync and whenever a download fails.
 */
class PhotoRepository(private val context: Context) {
    private val prefs = Prefs(context)
    private val indexFile = File(context.filesDir, "photos.json")
    private val cacheDir = File(context.cacheDir, "photos").apply { mkdirs() }

    private val maxSide: Int
        get() = context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) }

    /** Refreshes the login if due, then re-fetches the photo list. Returns the number of photos. */
    @Synchronized
    fun sync(): Int {
        val token = prefs.accessToken ?: throw IOException("Not connected to Facebook")
        try {
            val current = maybeExtendToken(token)
            val photos = FacebookClient.listPhotos(current, prefs.filter, maxSide)
            saveIndex(photos)
            prefs.lastSync = System.currentTimeMillis()
            prefs.lastError = null
            return photos.size
        } catch (e: GraphException) {
            prefs.lastError = if (e.isAuthError) RECONNECT_MESSAGE else e.message
            throw e
        } catch (e: IOException) {
            prefs.lastError = "Couldn't reach Facebook. Check the Wi-Fi connection."
            throw e
        }
    }

    /** Extends the token at most once a day, mirroring Meta's SDK. Failures keep the current token. */
    private fun maybeExtendToken(token: String): String {
        if (System.currentTimeMillis() - prefs.lastTokenRefresh < DAY_MS) return token
        return try {
            val info = FacebookClient.extendToken(token)
            saveToken(prefs, info)
            info.token
        } catch (e: GraphException) {
            if (e.isAuthError) throw e
            Log.w(TAG, "Token extension failed", e)
            token
        } catch (e: IOException) {
            Log.w(TAG, "Token extension failed", e)
            token
        }
    }

    fun loadIndex(): List<RemotePhoto> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                RemotePhoto(
                    o.getString("id"), o.getString("url"),
                    o.optInt("w"), o.optInt("h"), o.optLong("t"),
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Corrupt photo index", e)
            emptyList()
        }
    }

    private fun saveIndex(photos: List<RemotePhoto>) {
        val arr = JSONArray()
        photos.forEach {
            arr.put(JSONObject().put("id", it.id).put("url", it.url).put("w", it.width).put("h", it.height).put("t", it.createdAt))
        }
        val tmp = File(indexFile.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(indexFile)
    }

    /**
     * Returns the photo scaled down to roughly the screen size, from the cache or from Facebook.
     * Returns null if it can't be loaded even after refreshing the photo list.
     */
    fun loadBitmap(photo: RemotePhoto): Bitmap? {
        val file = File(cacheDir, "${photo.id}.jpg")
        if (!file.exists()) {
            val ok = download(photo.url, file) || run {
                // The URL has probably expired: refresh the list (at most every 10 minutes) and retry once.
                if (System.currentTimeMillis() - prefs.lastSync < RESYNC_MIN_MS) return null
                val fresh = try {
                    sync(); loadIndex().find { it.id == photo.id }
                } catch (e: IOException) {
                    null
                }
                fresh != null && download(fresh.url, file)
            }
            if (!ok) return null
            trimCache()
        }
        file.setLastModified(System.currentTimeMillis())
        return decode(file)
    }

    private fun download(url: String, dest: File): Boolean {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            if (conn.responseCode !in 200..299) return false
            val tmp = File(dest.path + ".part")
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(dest)
        } catch (e: IOException) {
            Log.w(TAG, "Download failed", e)
            false
        } finally {
            conn.disconnect()
        }
    }

    private fun decode(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun trimCache() {
        val files = cacheDir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= CACHE_BYTES) break
            total -= f.length()
            f.delete()
        }
    }

    fun clear() {
        indexFile.delete()
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    companion object {
        private const val TAG = "PhotoRepository"
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val RESYNC_MIN_MS = 10L * 60 * 1000
        private const val CACHE_BYTES = 400L * 1024 * 1024
        const val RECONNECT_MESSAGE = "The Facebook connection has expired. Open FB Photos and tap Reconnect."

        fun saveToken(prefs: Prefs, info: TokenInfo) {
            prefs.accessToken = info.token
            if (info.expiresAt > 0) prefs.tokenExpiresAt = info.expiresAt
            if (info.dataAccessExpiresAt > 0) prefs.dataAccessExpiresAt = info.dataAccessExpiresAt
            prefs.lastTokenRefresh = System.currentTimeMillis()
        }
    }
}
