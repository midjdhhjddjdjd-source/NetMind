package com.smartagent.clipboard.autonomy

import com.smartagent.clipboard.core.AgentConfig
import com.smartagent.clipboard.layer1.SuggestedAction
import com.smartagent.clipboard.layer2.ActionExecutor
import com.smartagent.clipboard.layer2.ExecutionResult
import com.smartagent.clipboard.layer2.Risk
import com.smartagent.clipboard.layer2.RiskPolicy
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Executes an approved plan step by step.
 *
 * Guarantees:
 * - Nothing runs before explicit approval of the whole plan.
 * - Before every sensitive/irreversible step AND after every failed step the
 *   runner PAUSES and asks the user (PausedForConfirmation).
 * - A hard stop (persistent notification / overlay) aborts immediately.
 * - It never widens permissions and never steps outside the approved plan.
 */
class PlanRunner(
    private val executor: ActionExecutor,
    private val config: AgentConfig,
    private val stopSignal: StopSignal,
) {

    private val _state = MutableStateFlow<PlanRunState>(PlanRunState.Idle)
    val state: StateFlow<PlanRunState> = _state

    private var plan: AgentPlan? = null
    private val confirmations = Channel<Boolean>(Channel.CONFLATED)

    fun submit(plan: AgentPlan) {
        this.plan = plan
        stopSignal.reset()
        _state.value = PlanRunState.AwaitingApproval(plan)
    }

    fun rejectPlan() {
        plan = null
        stopSignal.reset()
        _state.value = PlanRunState.Idle
    }

    suspend fun approveAndRun() {
        val approvedPlan = plan ?: return
        var lastFailed = false

        _state.value = PlanRunState.Running(0, approvedPlan.steps.size, "starting plan")

        for ((index, step) in approvedPlan.steps.withIndex()) {
            if (stopSignal.isStopped()) {
                _state.value = PlanRunState.Finished(false, "Stopped by user at step ${index + 1}")
                return
            }

            val risk = effectiveRisk(step)
            if (risk != Risk.SAFE || lastFailed) {
                _state.value = PlanRunState.PausedForConfirmation(
                    index = index,
                    step = step,
                    risk = risk,
                    message = if (lastFailed) {
                        "Previous step failed. Continue with: ${step.description}? (risk: ${risk.name.lowercase()})"
                    } else {
                        "Sensitive/irreversible step: ${step.description} (risk: ${risk.name.lowercase()}). Approve?"
                    },
                )
                val approved = confirmations.receive()
                if (!approved || stopSignal.isStopped()) {
                    _state.value = PlanRunState.Finished(
                        false,
                        if (!approved) "Plan rejected at step ${index + 1}" else "Stopped by user at step ${index + 1}",
                    )
                    return
                }
                lastFailed = false
            }

            if (stopSignal.isStopped()) {
                _state.value = PlanRunState.Finished(false, "Stopped by user at step ${index + 1}")
                return
            }

            _state.value = PlanRunState.Running(index + 1, approvedPlan.steps.size, step.description)

            val action = SuggestedAction(
                id = "plan_step_${index + 1}",
                label = step.description.take(60),
                description = step.description,
                actionType = step.actionType,
                parameters = step.parameters,
                risk = risk.name.lowercase(),
            )
            val result = executor.execute(action, source = "autonomy", risk = risk)
            lastFailed = result is ExecutionResult.Failed
        }

        _state.value = PlanRunState.Finished(true, "Plan completed (${approvedPlan.steps.size} steps)")
    }

    fun confirmStep(approved: Boolean) {
        confirmations.trySend(approved)
    }

    /** Hard stop from the persistent notification / overlay. */
    fun hardStop() {
        stopSignal.signal()
        confirmations.trySend(false)
    }

    private fun effectiveRisk(step: PlanStep): Risk =
        RiskPolicy.riskOf(step.actionType, step.risk, config)
}
