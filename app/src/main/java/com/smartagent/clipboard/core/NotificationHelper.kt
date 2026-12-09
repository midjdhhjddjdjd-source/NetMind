package com.smartagent.clipboard.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.smartagent.clipboard.CaptureActivity
import com.smartagent.clipboard.MainActivity
import com.smartagent.clipboard.R
import com.smartagent.clipboard.autonomy.StopReceiver
import com.smartagent.clipboard.layer1.AnalysisResult
import com.smartagent.clipboard.service.OverlayService

/** All notifications: foreground capture service, results, errors, persistent Stop. */
class NotificationHelper(private val context: Context) {

    companion object {
        const val CH_CAPTURE = "capture"
        const val CH_AGENT = "agent"
        const val CH_RESULT = "result"
        const val ID_FOREGROUND = 1
        const val ID_RESULT = 2
        const val ID_STOP = 3
    }

    init {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_CAPTURE, "Capture", NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_AGENT, "Agent autonomy", NotificationManager.IMPORTANCE_HIGH),
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_RESULT, "Analysis results", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun mainIntent(): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun captureIntent(): PendingIntent = PendingIntent.getActivity(
        context, 1, Intent(context, CaptureActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Persistent notification of the overlay foreground service. */
    fun foregroundCapture(): Notification = NotificationCompat.Builder(context, CH_CAPTURE)
        .setSmallIcon(R.drawable.ic_agent)
        .setContentTitle(context.getString(R.string.overlay_notification_title))
        .setContentText(context.getString(R.string.overlay_notification_text))
        .setContentIntent(mainIntent())
        .setOngoing(true)
        .build()

    fun showAnalysisResult(result: AnalysisResult) {
        if (!canNotify()) return
        val text = buildString {
            append(result.summary)
            if (result.suggestedActions.isNotEmpty()) {
                append("\n\nSuggested actions:")
                result.suggestedActions.forEach { a ->
                    append("\n- ").append(a.label).append(" [").append(a.risk).append("]")
                }
            }
        }
        val n = NotificationCompat.Builder(context, CH_RESULT)
            .setSmallIcon(R.drawable.ic_agent)
            .setContentTitle("Analysis ready (${result.contentType})")
            .setContentText(result.summary.take(120))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(mainIntent())
            .setAutoCancel(true)
            .build()
        try {
            androidx.core.app.NotificationManagerCompat.from(context).notify(ID_RESULT, n)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS revoked; result still available in the app UI.
        }
    }

    fun showError(message: String) {
        if (!canNotify()) return
        val n = NotificationCompat.Builder(context, CH_RESULT)
            .setSmallIcon(R.drawable.ic_agent)
            .setContentTitle("Capture failed")
            .setContentText(message.take(180))
            .setContentIntent(mainIntent())
            .setAutoCancel(true)
            .build()
        try {
            androidx.core.app.NotificationManagerCompat.from(context).notify(ID_RESULT + 100, n)
        } catch (_: SecurityException) {
        }
    }

    /** Persistent "Stop" notification shown while an approved plan is running. */
    fun showStopNotification(stepInfo: String) {
        val stopIntent = PendingIntent.getBroadcast(
            context, 2,
            Intent(context, StopReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CH_AGENT)
            .setSmallIcon(R.drawable.ic_agent)
            .setContentTitle("Agent is running an approved plan")
            .setContentText(stepInfo.take(120))
            .setOngoing(true)
            .addAction(
                R.drawable.ic_agent,
                "STOP",
                stopIntent,
            )
            .build()
        try {
            androidx.core.app.NotificationManagerCompat.from(context).notify(ID_STOP, n)
        } catch (_: SecurityException) {
        }
    }

    fun cancelStopNotification() {
        androidx.core.app.NotificationManagerCompat.from(context).cancel(ID_STOP)
    }

    fun cancelAll() {
        androidx.core.app.NotificationManagerCompat.from(context).cancelAll()
    }
}
