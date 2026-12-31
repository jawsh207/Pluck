package app.music.pluck.player

import android.content.Context
import android.content.Intent
import androidx.media3.session.MediaButtonReceiver
import app.music.pluck.PluckApplication

/**
 * Starts the playback service when play is pressed on headphones (or a car, or the phone's media
 * controls) after Android has closed Pluck, so the last queue carries on. With no queue kept there's
 * nothing to play, so the service isn't started: Android stops an app that starts one and then
 * shows no notification.
 */
class ResumeReceiver : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean =
        (context.applicationContext as PluckApplication).queueMemory.read() != null
}
