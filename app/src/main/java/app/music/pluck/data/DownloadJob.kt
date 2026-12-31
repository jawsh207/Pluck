package app.music.pluck.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.music.pluck.MainActivity
import app.music.pluck.PluckApplication
import app.music.pluck.R
import app.music.pluck.extract.SourceException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fetches the queued downloads (see [Downloads]) as what Android calls a user-initiated transfer:
 * one the user asked for, which may carry on for as long as it takes after they leave the app.
 * Other background jobs are cut off after some minutes. In return it shows a notification while
 * it runs, with how many songs are left.
 */
class DownloadJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as PluckApplication
        show(params, app.downloads.waiting())
        work = app.appScope.launch(Dispatchers.Main) {
            val shown = launch { app.downloads.left.collect { show(params, it) } }
            val again = try {
                withContext(Dispatchers.IO) { app.downloads.runQueue(app.source) }
                false
            } catch (_: SourceException) {
                // No connection, or YouTube is blocking for now.
                true
            }
            shown.cancel()
            jobFinished(params, again)
        }
        return true
    }

    /** Android stopped it (the connection went, say), to be started again later unless the user did. */
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        val byUser = params.stopReason == JobParameters.STOP_REASON_USER
        if (byUser) (application as PluckApplication).downloads.stoppedByUser()
        return !byUser
    }

    /** Shows the notification, saying [left] songs are left. */
    private fun show(params: JobParameters, left: Int) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.downloads), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.notification_download)
            .setContentTitle(getString(R.string.downloads_notification))
            .setContentText(resources.getQuantityString(R.plurals.downloads_left, left, left))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        setNotification(params, NOTIFICATION, notification, JOB_END_NOTIFICATION_POLICY_REMOVE)
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val NOTIFICATION = 2001
    }
}

/**
 * The same as an ordinary background job, for when Android won't start a [DownloadJob]: it only does
 * while the app is on screen, and songs can be left waiting when it isn't.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as PluckApplication
        return try {
            app.downloads.runQueue(app.source)
            Result.success()
        } catch (_: SourceException) {
            // No connection, or YouTube is blocking for now.
            Result.retry()
        }
    }
}
