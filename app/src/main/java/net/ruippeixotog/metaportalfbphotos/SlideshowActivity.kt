package net.ruippeixotog.metaportalfbphotos

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Full-screen shuffled slideshow. Any tap closes it. */
class SlideshowActivity : Activity() {
    private val scope = MainScope()
    private var loop: Job? = null
    private lateinit var prefs: Prefs
    private var weatherLoop: Job? = null
    private lateinit var repo: PhotoRepository
    private lateinit var weather: WeatherRepository

    private lateinit var front: ImageView
    private lateinit var back: ImageView
    private lateinit var scrim: View
    private lateinit var clock: LinearLayout
    private lateinit var weatherLabel: TextView
    private lateinit var dateLabel: TextView
    private lateinit var message: TextView
    private lateinit var banner: TextView

    private var deck = ArrayDeque<RemotePhoto>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        repo = PhotoRepository(this)
        weather = WeatherRepository(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildLayout())
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        val showClock = prefs.showClock
        clock.visibility = if (showClock) View.VISIBLE else View.GONE
        loop?.cancel()
        loop = scope.launch { runSlideshow() }
        weatherLoop?.cancel()
        if (showClock) weatherLoop = scope.launch { runWeather() }
    }

    override fun onPause() {
        super.onPause()
        loop?.cancel()
        weatherLoop?.cancel()
    }

    private suspend fun runWeather() {
        weather.cached()?.let { showWeather(it) }
        while (scope.isActive) {
            withContext(Dispatchers.IO) { weather.current() }?.let { showWeather(it) }
            delay(10 * 60 * 1000L)
        }
    }

    private fun showWeather(w: CurrentWeather) {
        weatherLabel.text = "  •  ${w.label}"
        weatherLabel.visibility = View.VISIBLE
    }

    private fun overlayText(view: TextView, sizeSp: Float) {
        view.setTextColor(Color.WHITE)
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        view.setShadowLayer(10f, 0f, 2f, 0x80000000.toInt())
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runSlideshow() {
        var next: Pair<RemotePhoto, Bitmap>? = loadNext()
        while (scope.isActive) {
            updateBanner()
            val shown = next
            if (shown == null) {
                showMessage(
                    if (prefs.isConnected) "Getting your photos ready…\nThis can take a minute."
                    else "No photos yet.\nTap to open FB Photos and connect Facebook.",
                )
                delay(15_000)
                next = loadNext()
                continue
            }
            show(shown.first, shown.second)
            val started = System.currentTimeMillis()
            next = loadNext()
            delay((prefs.intervalSeconds * 1000L - (System.currentTimeMillis() - started)).coerceAtLeast(1000))
        }
    }

    /** Takes photos from a shuffled deck until one loads; null if none can be loaded right now. */
    private suspend fun loadNext(): Pair<RemotePhoto, Bitmap>? = withContext(Dispatchers.IO) {
        repeat(5) {
            if (deck.isEmpty()) deck = ArrayDeque(repo.loadIndex().shuffled())
            val photo = deck.removeFirstOrNull() ?: return@withContext null
            repo.loadBitmap(photo)?.let { return@withContext photo to it }
        }
        null
    }

    private fun show(photo: RemotePhoto, bitmap: Bitmap) {
        message.visibility = View.GONE
        back.setImageBitmap(bitmap)
        back.alpha = 0f
        back.visibility = View.VISIBLE
        back.bringToFront()
        val incoming = back
        val outgoing = front
        front = incoming
        back = outgoing
        incoming.animate().alpha(1f).setDuration(1200).withEndAction {
            outgoing.visibility = View.INVISIBLE
            outgoing.setImageDrawable(null)
        }.start()

        if (prefs.showDate && photo.createdAt > 0) {
            dateLabel.text = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date(photo.createdAt))
            dateLabel.visibility = View.VISIBLE
        } else {
            dateLabel.visibility = View.GONE
        }
    }

    private fun showMessage(text: String) {
        message.text = text
        message.visibility = View.VISIBLE
        dateLabel.visibility = View.GONE
    }

    private fun updateBanner() {
        val days = prefs.daysUntilConnectionEnds
        val text = when {
            prefs.lastError == PhotoRepository.RECONNECT_MESSAGE -> prefs.lastError
            days == null -> null
            days == 0 -> "The Facebook connection ends today. Tap here to renew it."
            days == 1 -> "The Facebook connection ends tomorrow. Tap here to renew it."
            else -> "The Facebook connection ends in $days days. Tap here to renew it."
        }
        banner.text = text
        banner.visibility = if (text != null) View.VISIBLE else View.GONE
    }

    private fun buildLayout(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val match = FrameLayout.LayoutParams.MATCH_PARENT
        val wrap = FrameLayout.LayoutParams.WRAP_CONTENT

        // Photos live in their own layer so crossfades never cover the overlays.
        val photos = FrameLayout(this)
        fun image() = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(match, match)
        }
        back = image().apply { visibility = View.INVISIBLE }
        front = image()
        photos.addView(back)
        photos.addView(front)
        root.addView(photos, FrameLayout.LayoutParams(match, match))

        // Darkens the bottom of the screen so the clock stays readable on bright photos.
        scrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0x99000000.toInt(), 0x00000000),
            )
        }
        root.addView(scrim, FrameLayout.LayoutParams(match, dp(260), Gravity.BOTTOM))

        clock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextClock(this@SlideshowActivity).apply {
                format12Hour = "h:mm"
                format24Hour = "H:mm"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 96f)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                includeFontPadding = false
                setShadowLayer(12f, 0f, 2f, 0x66000000)
            })
            val line = LinearLayout(this@SlideshowActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            line.addView(TextClock(this@SlideshowActivity).apply {
                val pattern = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEE MMM d")
                format12Hour = pattern
                format24Hour = pattern
                overlayText(this, 24f)
            })
            weatherLabel = TextView(this@SlideshowActivity).apply {
                overlayText(this, 24f)
                visibility = View.GONE
            }
            line.addView(weatherLabel)
            addView(line)
        }
        root.addView(clock, FrameLayout.LayoutParams(wrap, wrap, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(dp(36), 0, 0, dp(28))
        })

        dateLabel = TextView(this).apply {
            overlayText(this, 18f)
            alpha = 0.85f
            visibility = View.GONE
        }
        root.addView(dateLabel, FrameLayout.LayoutParams(wrap, wrap, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(36), dp(32))
        })

        message = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER,
            ).apply { setMargins(dp(32), 0, dp(32), 0) }
        }
        root.addView(message)

        banner = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(0xCCB3261E.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP,
            )
        }
        root.addView(banner)

        // Settings button: faint so it doesn't compete with the photos, but big enough to hit.
        root.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_settings)
            contentDescription = "Settings"
            alpha = 0.6f
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x55000000)
            }
            setOnClickListener { openSettings() }
        }, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(20), dp(20), 0)
        })

        root.setOnClickListener {
            if (!prefs.isConnected || banner.visibility == View.VISIBLE) openSettings() else finish()
        }
        return root
    }

    private fun openSettings() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
