package app.music.pluck.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.media3.common.Player
import app.music.pluck.MainActivity
import app.music.pluck.PluckApplication
import app.music.pluck.R

/**
 * The home-screen widget: the song playing (artwork, title, artist) with previous, play/pause and
 * next. The playback service redraws it whenever the song or play state changes ([show]). Its
 * buttons work on the service's player, starting it again if Android has closed it; with nothing
 * queued, they open the app.
 */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // Placed (or redrawn by the launcher): shows what's playing, or the idle look.
        val app = context.applicationContext as PluckApplication
        val player = app.servicePlayer
        val item = player?.currentMediaItem
        show(
            context,
            item?.mediaMetadata?.title?.toString(),
            item?.mediaMetadata?.artist?.toString(),
            player != null && (isGoing(player) || app.waitingForConnection.value),
            artworkFor(item?.mediaMetadata?.artworkUri?.toString()),
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as PluckApplication
        val player = app.servicePlayer
        when (intent.action) {
            PLAY, NEXT, PREVIOUS -> {
                // Android has closed the service since this was drawn: starts it again, with the
                // queue as it was.
                if (player == null) return wake(context, app, intent.action)
                // Nothing to control (the idle widget's buttons open the app instead).
                if (player.mediaItemCount == 0) return
                when (intent.action) {
                    PLAY -> if (isGoing(player) || app.waitingForConnection.value) {
                        player.pause()
                    } else {
                        // The queue had finished: from the top, as the app's own play button does.
                        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                        player.prepare()
                        player.play()
                    }
                    NEXT -> player.seekToNext()
                    PREVIOUS -> player.seekToPrevious()
                }
            }
            else -> super.onReceive(context, intent)
        }
    }

    /** Starts the playback service playing the kept queue, as play on headphones does, skipping first for next and previous. */
    private fun wake(context: Context, app: PluckApplication, action: String?) {
        // Nothing kept: the idle look, whose buttons open the app.
        if (app.queueMemory.read() == null) return show(context, null, null, false, null)
        if (action != PLAY) app.skipFromWidget(forward = action == NEXT)
        val press = Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
        ResumeReceiver().onReceive(context, press)
    }

    /** Drawing the widget, from the playback service and the widget itself. */
    companion object {
        private const val PLAY = "app.music.pluck.widget.PLAY"
        private const val NEXT = "app.music.pluck.widget.NEXT"
        private const val PREVIOUS = "app.music.pluck.widget.PREVIOUS"

        /** The last artwork loaded and its address, so redrawing for the same song doesn't blank it. */
        @Volatile private var artwork: Pair<String, Bitmap>? = null

        /** Keeps [bitmap] as the artwork at [url]. */
        fun keepArtwork(url: String, bitmap: Bitmap) {
            artwork = url to bitmap
        }

        /** The artwork at [url], if it's the one last loaded. */
        fun artworkFor(url: String?): Bitmap? = artwork?.takeIf { it.first == url }?.second

        /** Whether [player] is playing or about to, so the button pauses; not once it finished or failed. */
        fun isGoing(player: Player): Boolean =
            player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE

        /**
         * Redraws every placed widget with [title] and [artist] (the idle look when null), the
         * play or pause button for [playing], and [artwork] when it's loaded.
         */
        fun show(context: Context, title: String?, artist: String?, playing: Boolean, artwork: Bitmap?) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.widget_player).apply {
                setTextViewText(R.id.widget_title, title ?: context.getString(R.string.app_name))
                setTextViewText(R.id.widget_artist, artist ?: context.getString(R.string.widget_idle))
                if (artwork != null) setImageViewBitmap(R.id.widget_artwork, artwork) else setImageViewResource(R.id.widget_artwork, R.drawable.ic_launcher_foreground)
                setImageViewResource(R.id.widget_play, if (playing) R.drawable.widget_pause else R.drawable.widget_play)
                setContentDescription(R.id.widget_play, context.getString(if (playing) R.string.pause else R.string.play))
                val open = PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                // With nothing playing, the buttons open the app to choose something.
                val idle = title == null
                setOnClickPendingIntent(R.id.widget_play, if (idle) open else action(context, PLAY, 1))
                setOnClickPendingIntent(R.id.widget_next, if (idle) open else action(context, NEXT, 2))
                setOnClickPendingIntent(R.id.widget_previous, if (idle) open else action(context, PREVIOUS, 3))
                setOnClickPendingIntent(R.id.widget_artwork, open)
                setOnClickPendingIntent(R.id.widget_text, open)
            }
            manager.updateAppWidget(ids, views)
        }

        /** A tap on one of the widget's buttons, sent back to [PlayerWidget]. */
        private fun action(context: Context, action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
            context,
            code,
            Intent(context, PlayerWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
