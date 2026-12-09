package com.smartagent.clipboard.core

import android.content.ClipboardManager
import android.content.Context
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.os.Build
import com.smartagent.clipboard.layer1.AnalysisResult

/**
 * The capture -> analyze pipeline.
 * - Capture is triggered ONLY by an explicit user tap (overlay button,
 *   notification action, or the in-app button).
 * - The captured text is treated purely as data (prompt-injection defense).
 */
object CaptureCoordinator {

    suspend fun capture(context: Context, source: String): AnalysisResult? {
        val graph = AgentGraph.get(context)
        if (!AgentGraph.isAiEnabled(context)) {
            graph.notifications.showError("AI analysis is disabled. Enable it in the app after reading the data disclosure.")
            return null
        }

        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            graph.notifications.showError("Nothing captured - the clipboard is empty or blocked by Android.")
            return null
        }

        val foregroundPackage = foregroundPackage(context) ?: "unknown"
        return graph.engine.analyze(text, foregroundPackage).fold(
            onSuccess = { result ->
                AgentGraph.lastAnalysis.value = result
                graph.notifications.showAnalysisResult(result)
                result
            },
            onFailure = { error ->
                graph.notifications.showError(
                    "Analysis failed and was discarded: ${error.message ?: "unknown"}",
                )
                null
            },
        )
    }

    /**
     * Best-effort foreground app detection via Usage Stats (optional permission).
     * Returns "unknown" when the permission is not granted.
     */
    fun foregroundPackage(context: Context): String? {
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val end = System.currentTimeMillis()
            val start = end - 10_000
            var pkg: String? = null
            val events = usm.queryEvents(start, end)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (Build.VERSION.SDK_INT >= 29) {
                    if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) pkg = event.packageName
                } else {
                    @Suppress("DEPRECATION")
                    if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) pkg = event.packageName
                }
            }
            pkg
        } catch (_: Exception) {
            null
        }
    }
}
