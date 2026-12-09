package com.smartagent.clipboard.autonomy

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.atomic.AtomicBoolean

@Serializable
data class PlanStep(
    val description: String,
    @kotlinx.serialization.SerialName("action_type") val actionType: String,
    val parameters: JsonObject = JsonObject(emptyMap()),
    val risk: String? = null,
)

@Serializable
data class AgentPlan(
    val goal: String,
    val steps: List<PlanStep>,
)

sealed class PlanRunState {
    data object Idle : PlanRunState()
    data class AwaitingApproval(val plan: AgentPlan) : PlanRunState()
    data class Running(val index: Int, val total: Int, val current: String) : PlanRunState()
    data class PausedForConfirmation(
        val index: Int,
        val step: PlanStep,
        val risk: Risk,
        val message: String,
    ) : PlanRunState()
    data class Finished(val ok: Boolean, val message: String) : PlanRunState()
}

/** Hard stop flag shared between the persistent Stop notification and the runner. */
class StopSignal {
    private val flag = AtomicBoolean(false)

    fun signal() = flag.set(true)
    fun reset() = flag.set(false)
    val isStopped: Boolean get() = flag.get()
}
