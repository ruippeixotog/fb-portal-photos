package net.ruippeixotog.metaportalfbphotos

import android.content.Context
import android.content.SharedPreferences

enum class PhotoFilter(val label: String) {
    UPLOADED("Photos I posted"),
    TAGGED("Photos I'm tagged in"),
    ALL("All of them"),
}

/** All persisted app state: the Facebook session and the user's display choices. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.getSharedPreferences("frame", Context.MODE_PRIVATE)

    var accessToken: String?
        get() = sp.getString("token", null)
        set(v) = sp.edit().putString("token", v).apply()

    /** Epoch millis; 0 when unknown. */
    var tokenExpiresAt: Long
        get() = sp.getLong("tokenExpiresAt", 0)
        set(v) = sp.edit().putLong("tokenExpiresAt", v).apply()

    /** Epoch millis after which Facebook stops returning data until the user reconnects; 0 when unknown. */
    var dataAccessExpiresAt: Long
        get() = sp.getLong("dataAccessExpiresAt", 0)
        set(v) = sp.edit().putLong("dataAccessExpiresAt", v).apply()

    var userName: String?
        get() = sp.getString("userName", null)
        set(v) = sp.edit().putString("userName", v).apply()

    var filter: PhotoFilter
        get() = PhotoFilter.valueOf(sp.getString("filter", PhotoFilter.ALL.name)!!)
        set(v) = sp.edit().putString("filter", v.name).apply()

    var intervalSeconds: Int
        get() = sp.getInt("interval", 30)
        set(v) = sp.edit().putInt("interval", v).apply()

    var showDate: Boolean
        get() = sp.getBoolean("showDate", true)
        set(v) = sp.edit().putBoolean("showDate", v).apply()

    var showClock: Boolean
        get() = sp.getBoolean("showClock", true)
        set(v) = sp.edit().putBoolean("showClock", v).apply()

    /** Set once the user picks this app as the screensaver; it is then restored if something replaces it. */
    var wantScreensaver: Boolean
        get() = sp.getBoolean("wantScreensaver", false)
        set(v) = sp.edit().putBoolean("wantScreensaver", v).apply()

    var lastSync: Long
        get() = sp.getLong("lastSync", 0)
        set(v) = sp.edit().putLong("lastSync", v).apply()

    /** Human-readable problem from the last background sync, or null when it succeeded. */
    var lastError: String?
        get() = sp.getString("lastError", null)
        set(v) = sp.edit().putString("lastError", v).apply()

    /** When the login stops working: the earlier of the token and data-access expiry; 0 when unknown. */
    val connectionEndsAt: Long
        get() = listOf(tokenExpiresAt, dataAccessExpiresAt).filter { it > 0 }.minOrNull() ?: 0

    /** Whole days until [connectionEndsAt] if that is within a week, otherwise null. */
    val daysUntilConnectionEnds: Int?
        get() {
            val ends = connectionEndsAt
            if (ends == 0L) return null
            val left = ends - System.currentTimeMillis()
            if (left > 7 * DAY_MS) return null
            return (left / DAY_MS).toInt().coerceAtLeast(0)
        }

    val isConnected: Boolean
        get() = accessToken != null

    fun clearSession() {
        sp.edit()
            .remove("token").remove("tokenExpiresAt").remove("dataAccessExpiresAt")
            .remove("userName").remove("lastError").remove("lastSync")
            .apply()
    }

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
