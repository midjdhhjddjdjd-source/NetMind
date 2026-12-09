package com.smartagent.clipboard.service

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import com.smartagent.clipboard.CaptureActivity
import com.smartagent.clipboard.core.AgentGraph

/**
 * Foreground service hosting the floating "AI" capture button.
 * The button only starts CaptureActivity - capture still happens only when
 * the user explicitly taps.
 */
class OverlayService : Service() {

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: android.content.Context) {
            if (!Settings.canDrawOverlays(context)) return
            androidx.core.content.ContextCompat.startForegroundService(
                context,
                Intent(context, OverlayService::class.java),
            )
        }

        fun stop(context: android.content.Context) {
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }

    private var overlayView: View? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        val graph = AgentGraph.get(this)
        startForeground(
            com.smartagent.clipboard.core.NotificationHelper.ID_FOREGROUND,
            graph.notifications.foregroundCapture(),
        )
        if (Settings.canDrawOverlays(this)) {
            addOverlay()
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    @Suppress("ClickableViewAccessibility")
    private fun addOverlay() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        )
        params.gravity = Gravity.TOP or Gravity.END
        params.x = 24
        params.y = 320

        val button = Button(this).apply {
            text = "AI"
            alpha = 0.75f
            setOnClickListener { launchCapture() }
            setOnLongClickListener { stopSelf(); true }
        }
        overlayView = button
        try {
            wm.addView(button, params)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun launchCapture() {
        startActivity(
            Intent(this, CaptureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION),
        )
    }

    override fun onDestroy() {
        overlayView?.let { view ->
            try {
                (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
        isRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
