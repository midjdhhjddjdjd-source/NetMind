package com.smartagent.clipboard.autonomy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.smartagent.clipboard.core.AgentGraph
import com.smartagent.clipboard.core.NotificationHelper

/** Broadcast receiver wired to the persistent STOP notification action. */
class StopReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val graph = AgentGraph.get(context)
        graph.planRunner.hardStop()
        graph.notifications.cancelStopNotification()
    }
}
