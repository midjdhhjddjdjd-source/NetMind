package com.smartagent.clipboard.layer3

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.smartagent.clipboard.core.AgentGraph
import com.smartagent.clipboard.layer1.SuggestedAction
import com.smartagent.clipboard.layer2.Risk
import com.smartagent.clipboard.layer2.RiskPolicy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class ScheduledActionWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val graph = AgentGraph.get(applicationContext)
        val id = inputData.getString("scheduleId")
            ?: return Result.failure(IllegalArgumentException("missing scheduleId"))
        val schedule = graph.schedules.getById(id) ?: return Result.success()
        if (!schedule.enabled) return Result.success()

        // Defense in depth: re-check the risk policy immediately before each run.
        if (!RiskPolicy.canBeScheduled(schedule.actionType, Risk.SAFE, graph.config)) {
            graph.logs.log("schedule", schedule.actionType, "SAFE", schedule.parametersJson,
                "DENIED", "worker re-check failed policy - run skipped")
            return Result.success()
        }

        val params = try {
            Json.parseToJsonElement(schedule.parametersJson).jsonObject
        } catch (_: Exception) {
            graph.logs.log("schedule", schedule.actionType, "SAFE", schedule.parametersJson,
                "FAILED", "stored parameters are not a valid JSON object")
            return Result.success()
        }

        val action = SuggestedAction(
            id = "sched_${schedule.id}",
            label = schedule.label,
            description = "Scheduled run of ${schedule.actionType}",
            actionType = schedule.actionType,
            parameters = params,
            risk = "safe",
        )
        graph.executor.execute(action, source = "schedule", risk = Risk.SAFE)
        return Result.success()
    }
}
