package net.ruippeixotog.metaportalfbphotos

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

data class CurrentWeather(val temperature: Int, val unit: String, val code: Int, val isDay: Boolean) {
    /** Emoji for a WMO weather code, as returned by Open-Meteo. */
    val icon: String
        get() = when (code) {
            0 -> if (isDay) "☀️" else "🌙"
            1 -> if (isDay) "🌤️" else "🌙"
            2 -> if (isDay) "⛅" else "☁️"
            3 -> "☁️"
            45, 48 -> "🌫️"
            in 51..67, in 80..82 -> "🌧️"
            in 71..77, 85, 86 -> "🌨️"
            in 95..99 -> "⛈️"
            else -> "🌡️"
        }

    val label: String get() = "$icon $temperature°"
}

/**
 * Current weather from Open-Meteo (no API key). The location comes from an IP lookup on ipwho.is,
 * refreshed once a day; the country it returns picks °C or °F. Both results are cached in preferences so the clock shows the last known
 * weather while offline.
 */
class WeatherRepository(context: Context) {
    private val sp = context.getSharedPreferences("weather", Context.MODE_PRIVATE)

    fun cached(): CurrentWeather? {
        if (!sp.contains("temp")) return null
        if (System.currentTimeMillis() - sp.getLong("fetchedAt", 0) > STALE_MS) return null
        return CurrentWeather(sp.getInt("temp", 0), sp.getString("unit", "C")!!, sp.getInt("code", 0), sp.getBoolean("isDay", true))
    }

    /** Returns current weather, fetching it when the cache is older than [REFRESH_MS]. Blocks. */
    fun current(): CurrentWeather? {
        val fresh = System.currentTimeMillis() - sp.getLong("fetchedAt", 0) < REFRESH_MS
        if (fresh && sp.contains("country")) return cached()
        return try {
            val (lat, lon) = location()
            val country = sp.getString("country", null) ?: Locale.getDefault().country
            val fahrenheit = country in FAHRENHEIT_COUNTRIES
            val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code,is_day" +
                if (fahrenheit) "&temperature_unit=fahrenheit" else ""
            val current = getJson(url).getJSONObject("current")
            val weather = CurrentWeather(
                current.getDouble("temperature_2m").roundToInt(),
                if (fahrenheit) "F" else "C",
                current.optInt("weather_code"),
                current.optInt("is_day", 1) == 1,
            )
            sp.edit()
                .putInt("temp", weather.temperature).putString("unit", weather.unit)
                .putInt("code", weather.code).putBoolean("isDay", weather.isDay)
                .putLong("fetchedAt", System.currentTimeMillis())
                .apply()
            weather
        } catch (e: Exception) {
            Log.w(TAG, "Weather fetch failed", e)
            cached()
        }
    }

    private fun location(): Pair<Double, Double> {
        if (System.currentTimeMillis() - sp.getLong("locatedAt", 0) < DAY_MS && sp.contains("country")) {
            return sp.getFloat("lat", 0f).toDouble() to sp.getFloat("lon", 0f).toDouble()
        }
        val json = getJson("https://ipwho.is/")
        if (!json.optBoolean("success", false)) throw IOException("Location lookup failed")
        val lat = json.getDouble("latitude")
        val lon = json.getDouble("longitude")
        sp.edit()
            .putFloat("lat", lat.toFloat()).putFloat("lon", lon.toFloat())
            .putString("country", json.optString("country_code").ifBlank { null })
            .putLong("locatedAt", System.currentTimeMillis())
            .apply()
        return lat to lon
    }

    private fun getJson(url: String): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} from $url")
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "Weather"
        private const val REFRESH_MS = 30L * 60 * 1000
        private const val STALE_MS = 6L * 60 * 60 * 1000
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private val FAHRENHEIT_COUNTRIES = setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW")
    }
}
