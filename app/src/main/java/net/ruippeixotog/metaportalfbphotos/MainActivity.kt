package net.ruippeixotog.metaportalfbphotos

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.NumberFormat

/** Home screen: connect a Facebook account, choose what to show, and start the slideshow. */
class MainActivity : Activity() {
    private val scope = MainScope()
    private var loginJob: Job? = null
    private var syncing = false
    private var photoCount: Int? = null
    private lateinit var prefs: Prefs
    private lateinit var repo: PhotoRepository
    private lateinit var content: LinearLayout

    private val blue = Color.parseColor("#1877F2")
    private val red = Color.parseColor("#B3261E")
    private val grey = Color.parseColor("#5F6368")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        repo = PhotoRepository(this)
        if (savedInstanceState == null && openSlideshowInstead(intent)) return
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        // Keep the column readable on the Portal's wide landscape screen.
        val screenWidth = resources.displayMetrics.widthPixels
        val column = FrameLayout(this).apply {
            addView(content, FrameLayout.LayoutParams(minOf(screenWidth, dp(760)), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        }
        setContentView(ScrollView(this).apply { addView(column) })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openSlideshowInstead(intent)
    }

    /**
     * Once set up, the app icon opens the slideshow; settings open only on first use or from the
     * slideshow's settings button. Returns true when the slideshow was opened and this screen closed.
     */
    private fun openSlideshowInstead(intent: Intent): Boolean {
        val fromAppIcon = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        if (!fromAppIcon || !FacebookClient.isConfigured || !prefs.isConnected || loginJob?.isActive == true) return false
        startActivity(Intent(this, SlideshowActivity::class.java))
        finish()
        return true
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        if (loginJob?.isActive != true) render()
        if (prefs.isConnected && photoCount == null) scope.launch {
            photoCount = withContext(Dispatchers.IO) { repo.loadIndex().size }
            if (loginJob?.isActive != true) render()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // ---- Screens ----

    private fun render() {
        content.removeAllViews()
        when {
            !FacebookClient.isConfigured -> renderNotConfigured()
            !prefs.isConnected -> renderWelcome()
            else -> renderSettings()
        }
    }

    private fun renderNotConfigured() {
        title("FB Photos")
        body("This copy of the app has no Facebook App ID. Add it to facebook.properties and rebuild.")
    }

    private fun renderWelcome(problem: String? = null) {
        content.removeAllViews()
        title("FB Photos")
        body("Show your Facebook photos on this screen when it's not in use.")
        problem?.let { body(it, color = red) }
        space(24)
        primaryButton("Connect Facebook") { startLogin() }
    }

    private fun renderLoginCode(code: DeviceCode) {
        content.removeAllViews()
        title("Connect Facebook")
        body("1. On your phone or computer, go to")
        body(code.verificationUri.removePrefix("https://").removePrefix("www."), size = 26f, bold = true)
        body("2. Enter this code:")
        content.addView(TextView(this).apply {
            text = code.userCode
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 48f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.15f
            setTextColor(blue)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(12))
        })
        body("3. Tap Continue, and keep photos switched on.")
        space(16)
        qrCode("${code.verificationUri}?user_code=${code.userCode}")?.let { bmp ->
            body("Or scan this with your phone's camera:", color = grey)
            content.addView(ImageView(this).apply {
                setImageBitmap(bmp)
                layoutParams = LinearLayout.LayoutParams(dp(220), dp(220)).apply { gravity = Gravity.CENTER_HORIZONTAL }
            })
        }
        space(16)
        body("Waiting for you to finish on your phone…", color = grey)
        space(16)
        secondaryButton("Cancel") {
            loginJob?.cancel()
            render()
        }
    }

    private fun renderSettings() {
        title("FB Photos")
        statusCard()
        space(28)

        heading("Which photos?")
        for (option in PhotoFilter.entries) {
            choiceButton(option.label, prefs.filter == option) {
                if (prefs.filter != option) {
                    prefs.filter = option
                    syncNow()
                }
            }
        }
        space(28)

        heading("Change photo every")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((seconds, label) in listOf(10 to "10 sec", 30 to "30 sec", 60 to "1 min", 300 to "5 min")) {
            row.addView(choice(label, prefs.intervalSeconds == seconds) {
                prefs.intervalSeconds = seconds
                render()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(64), 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
            })
        }
        content.addView(row)
        space(28)

        content.addView(switch("Show the time and weather", prefs.showClock) { prefs.showClock = it })
        content.addView(switch("Show when each photo was posted", prefs.showDate) { prefs.showDate = it })
        space(28)

        primaryButton("Start slideshow") {
            startActivity(Intent(this, SlideshowActivity::class.java))
        }
        space(12)
        if (isOurScreensaver()) {
            body("✓ Photos will appear by themselves when the screen is idle.", color = grey)
        } else {
            secondaryButton("Show photos when idle") { makeScreensaver() }
        }
        space(40)
        textButton("Disconnect Facebook") { confirmDisconnect() }
    }

    private fun statusCard() {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
            background = rounded(Color.WHITE)
        }
        val name = prefs.userName
        card.addView(text(if (name.isNullOrBlank()) "Connected to Facebook" else "Connected as $name", 22f, bold = true))

        val error = prefs.lastError
        val status = when {
            syncing -> "Getting your photos…"
            error != null -> error
            photoCount != null -> {
                val n = NumberFormat.getIntegerInstance().format(photoCount)
                val updated = if (prefs.lastSync > 0)
                    " · updated " + DateUtils.getRelativeTimeSpanString(prefs.lastSync, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                else ""
                "$n photos$updated"
            }
            else -> ""
        }
        card.addView(text(status, 18f, color = if (error != null && !syncing) red else grey))

        val daysLeft = prefs.daysUntilConnectionEnds
        if (error == PhotoRepository.RECONNECT_MESSAGE || daysLeft != null) {
            if (daysLeft != null && error == null) {
                val whenText = when (daysLeft) {
                    0 -> "today"
                    1 -> "tomorrow"
                    else -> "in $daysLeft days"
                }
                card.addView(text("Facebook asks you to renew the connection every two months. It ends $whenText.", 18f, color = red))
            }
            card.addView(space(12, add = false))
            card.addView(button("Reconnect", filled = true) { startLogin() })
        }
        content.addView(card)
    }

    // ---- Actions ----

    private fun startLogin() {
        loginJob?.cancel()
        loginJob = scope.launch {
            try {
                while (true) {
                    val code = withContext(Dispatchers.IO) { FacebookClient.startDeviceLogin() }
                    renderLoginCode(code)
                    val token = waitForLogin(code) ?: continue // code expired: show a new one
                    finishLogin(token)
                    return@launch
                }
            } catch (e: GraphException) {
                renderWelcome("Facebook said: ${e.message}")
            } catch (e: IOException) {
                renderWelcome("Couldn't reach Facebook. Check the Wi-Fi connection and try again.")
            }
        }
    }

    private suspend fun waitForLogin(code: DeviceCode): TokenInfo? {
        val deadline = System.currentTimeMillis() + code.expiresInSeconds * 1000L
        var interval = code.intervalSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval)
            when (val status = withContext(Dispatchers.IO) { FacebookClient.pollDeviceLogin(code.code) }) {
                is DeviceLoginStatus.Done -> return status.token
                DeviceLoginStatus.Expired -> return null
                DeviceLoginStatus.SlowDown -> interval += 5000
                DeviceLoginStatus.Pending -> Unit
            }
        }
        return null
    }

    private suspend fun finishLogin(token: TokenInfo) {
        val hasPhotos = withContext(Dispatchers.IO) { FacebookClient.hasPhotoPermission(token.token) }
        if (!hasPhotos) {
            renderWelcome("FB Photos wasn't allowed to see your photos. Tap Connect Facebook again and keep photos switched on.")
            return
        }
        val name = withContext(Dispatchers.IO) { runCatching { FacebookClient.userName(token.token) }.getOrNull() }
        val switchedAccount = prefs.isConnected && name != null && name != prefs.userName
        if (switchedAccount) withContext(Dispatchers.IO) { repo.clear() }
        PhotoRepository.saveToken(prefs, token)
        prefs.userName = name
        prefs.lastError = null
        syncNow()
    }

    private fun syncNow() {
        syncing = true
        render()
        scope.launch {
            photoCount = try {
                withContext(Dispatchers.IO) { repo.sync() }
            } catch (e: IOException) {
                withContext(Dispatchers.IO) { repo.loadIndex().size }
            }
            syncing = false
            render()
        }
    }

    private fun confirmDisconnect() {
        AlertDialog.Builder(this)
            .setMessage("Disconnect Facebook? Your photos will stop showing on this screen.")
            .setPositiveButton("Disconnect") { _, _ ->
                prefs.clearSession()
                photoCount = null
                scope.launch {
                    withContext(Dispatchers.IO) { repo.clear() }
                    render()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun isOurScreensaver(): Boolean = Screensaver.isSelected(this)

    /**
     * Selects this app as the screensaver directly when WRITE_SECURE_SETTINGS has been granted over adb,
     * otherwise opens the system screensaver settings.
     */
    private fun makeScreensaver() {
        try {
            Screensaver.select(this)
            render()
        } catch (e: SecurityException) {
            try {
                startActivity(Intent(Settings.ACTION_DREAM_SETTINGS))
            } catch (e2: Exception) {
                AlertDialog.Builder(this)
                    .setMessage("This device doesn't let FB Photos turn this on by itself. Ask whoever set it up to finish the setup.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    // ---- View helpers ----

    private fun title(s: String) {
        content.addView(text(s, 34f, bold = true, color = blue).apply { setPadding(0, 0, 0, dp(12)) })
    }

    private fun heading(s: String) {
        content.addView(text(s, 22f, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
    }

    private fun body(s: String, size: Float = 20f, bold: Boolean = false, color: Int = Color.parseColor("#1C1E21")) {
        content.addView(text(s, size, bold, color).apply { setPadding(0, dp(4), 0, dp(4)) })
    }

    private fun text(s: String, size: Float, bold: Boolean = false, color: Int = Color.parseColor("#1C1E21")) =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun space(heightDp: Int, add: Boolean = true): View {
        val v = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(heightDp)) }
        if (add) content.addView(v)
        return v
    }

    private fun switch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        isChecked = checked
        setPadding(0, dp(10), 0, dp(10))
        setOnCheckedChangeListener { _, value -> onChange(value) }
    }

    private fun primaryButton(label: String, onClick: () -> Unit) {
        content.addView(button(label, filled = true, onClick = onClick))
    }

    private fun secondaryButton(label: String, onClick: () -> Unit) {
        content.addView(button(label, filled = false, onClick = onClick))
    }

    private fun textButton(label: String, onClick: () -> Unit) {
        content.addView(Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(grey)
            background = null
            setOnClickListener { onClick() }
        })
    }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (filled) Color.WHITE else blue)
        background = rounded(if (filled) blue else Color.WHITE, stroke = if (filled) null else blue)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72))
            .apply { setMargins(0, dp(6), 0, dp(6)) }
        setOnClickListener { onClick() }
    }

    private fun choiceButton(label: String, selected: Boolean, onClick: () -> Unit) {
        content.addView(choice(label, selected, onClick).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(20), 0, dp(20), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(68))
                .apply { setMargins(0, dp(4), 0, dp(4)) }
        })
    }

    private fun choice(label: String, selected: Boolean, onClick: () -> Unit) = Button(this).apply {
        text = if (selected && label.length > 8) "✓  $label" else label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setTextColor(if (selected) Color.WHITE else Color.parseColor("#1C1E21"))
        background = rounded(if (selected) blue else Color.WHITE, stroke = if (selected) null else Color.parseColor("#DADDE1"))
        setOnClickListener { onClick() }
    }

    private fun rounded(fill: Int, stroke: Int? = null) = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(fill)
        stroke?.let { setStroke(dp(2), it) }
    }

    private fun qrCode(contents: String): Bitmap? = try {
        val size = dp(220)
        val matrix = QRCodeWriter().encode(contents, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.RGB_565)
    } catch (e: Exception) {
        null
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
