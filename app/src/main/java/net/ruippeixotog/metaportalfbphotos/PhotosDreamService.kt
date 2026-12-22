package net.ruippeixotog.metaportalfbphotos

import android.content.Intent
import android.service.dreams.DreamService

/**
 * Screensaver entry point. Portal OS closes interactive screensaver UIs within about a second, so the
 * screensaver only launches [SlideshowActivity] (which keeps the screen on) and ends itself.
 */
class PhotosDreamService : DreamService() {
    override fun onDreamingStarted() {
        super.onDreamingStarted()
        startActivity(
            Intent(this, SlideshowActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION,
            ),
        )
        finish()
    }
}
