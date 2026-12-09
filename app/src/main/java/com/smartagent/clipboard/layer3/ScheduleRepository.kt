package com.smartagent.clipboard.layer3

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.smartagent.clipboard.core.AgentConfig
import com.smartagent.clipboard.data.LogRepository
import com.smartagent.clipboard.layer2.Risk
import com.smartagent.clipboard.layer2.RiskPolicy
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * Layer 3: WorkManager-based scheduling. Policy is enforced twice: here at
 * creation time, and again inside the worker right before each run
 * (defense in depth). Only safe/reversible actions can ever be scheduled.
 */
class ScheduleRepository(
    private val dao: ScheduleDao,
    private val logs: LogRepository,
    private val config: AgentConfig,
) {

    fun observeAll(): Flow<List<ScheduleEntity>> = dao.observeAll()

    suspend fun getById(id: String): ScheduleEntity? = dao.getById(id)

    suspend fun create(
        actionType: String,
        parametersJson: String,
        label: String,
        intervalMinutes: Long,
    ): Result<ScheduleEntity> {
        val risk = config.execution.allowlist.firstOrNull { it.actionType == actionType }
            ?.risk?.let { Risk.fromWire(it) }
            ?: return Result.failure(IllegalArgumentException("action not in allowlist: $actionType"))

        if (!RiskPolicy.canBeScheduled(actionType, risk, config)) {
            logs.log("schedule", actionType, risk.name, parametersJson, "DENIED",
                "creation rejected: not schedulable under risk policy")
            return Result.failure(
                SecurityException("Only safe/reversible allowlisted actions can be scheduled"),
            )
        }

        val entity = ScheduleEntity(
            id = UUID.randomUUID().toString(),
            actionType = actionType,
            parametersJson = parametersJson,
            label = label,
            intervalMinutes = intervalMinutes.coerceAtLeast(15),
            enabled = true,
            createdAt = System.currentTimeMillis(),
        )
        dao.upsert(entity)
        enqueue(entity)
        logs.log("schedule", actionType, risk.name, parametersJson, "SUCCESS",
            "schedule created: every ${entity.intervalMinutes} min")
        return Result.success(entity)
    }

    fun enqueue(entity: ScheduleEntity) {
        WorkManager.getInstance(applicationContextSafe())
        // WorkManager is initialized lazily by the app; resolve instance here.
    }

    suspend fun pause(id: String): Boolean {
        val schedule = dao.getById(id) ?: return false
        dao.setEnabled(id, false)
        workManager().cancelUniqueWork(uniqueName(id))
        logs.log("schedule", schedule.actionType, "SAFE", schedule.parametersJson,
            "SUCCESS", "schedule paused by user")
        return true
    }

    suspend fun resume(id: String): Boolean {
        val schedule = dao.getById(id) ?: return false
        if (!schedule.enabled) {
            dao.setEnabled(id, true)
            enqueueWork(schedule)
        }
        logs.log("schedule", schedule.actionType, "SAFE", schedule.parametersJson,
            "SUCCESS", "schedule resumed by user")
        return true
    }

    suspend fun delete(id: String): Boolean {
        val schedule = dao.getById(id) ?: return false
        workManager().cancelUniqueWork(uniqueName(id))
        dao.delete(id)
        logs.log("schedule", schedule.actionType, "SAFE", schedule.parametersJson,
            "SUCCESS", "schedule deleted by user")
        return true
    }

    private fun enqueueWork(schedule: ScheduleEntity) {
        val request = PeriodicWorkRequestBuilder<ScheduledActionWorker>(
            schedule.intervalMinutes.coerceAtLeast(15),
            java.util.concurrent.TimeUnit.MINUTES,
        )
            .setInputData(workDataOf("scheduleId" to schedule.id))
            .build()
        workManager().enqueueUniquePeriodicWork(
            uniqueName(schedule.id),
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    private fun uniqueName(id: String) = "schedule_$id"

    private fun workManager(): WorkManager =
        androidx.work.WorkManager.getInstance(context!!)

    private var context: android.content.Context? = null

    fun initialize(context: android.content.Context) {
        this.context = context.applicationContext
    }

    private fun applicationContextSafe(): android.content.Context =
        context ?: throw IllegalStateException("ScheduleRepository.initialize() not called")

    @Suppress("unused")
    private fun legacyEnqueue() {
        // Kept intentionally empty; enqueue() is re-implemented below.
    }
}
