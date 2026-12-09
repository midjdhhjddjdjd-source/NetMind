package com.smartagent.clipboard

import android.app.Application
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smartagent.clipboard.autonomy.PlanRunState
import com.smartagent.clipboard.core.AgentGraph
import com.smartagent.clipboard.core.CaptureCoordinator
import com.smartagent.clipboard.data.ActionLogEntity
import com.smartagent.clipboard.layer1.AnalysisResult
import com.smartagent.clipboard.layer1.SuggestedAction
import com.smartagent.clipboard.layer2.ActionType
import com.smartagent.clipboard.layer2.ExecutionResult
import com.smartagent.clipboard.layer2.Risk
import com.smartagent.clipboard.layer2.RiskPolicy
import com.smartagent.clipboard.service.OverlayService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = AgentGraph.get(app)

    val logs: StateFlow<List<ActionLogEntity>> = graph.logs.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val schedules: StateFlow<List<com.smartagent.clipboard.layer3.ScheduleEntity>> =
        graph.schedules.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val analysis: StateFlow<AnalysisResult?> = AgentGraph.lastAnalysis
    val planState: StateFlow<PlanRunState> = graph.planRunner.state

    val apiKeyConfigured = MutableStateFlow(graph.keyProvider.hasApiKey())
    val aiEnabled = MutableStateFlow(AgentGraph.isAiEnabled(app))
    val disclosureAcked = MutableStateFlow(AgentGraph.disclosureAcked())
    val overlayRunning = MutableStateFlow(OverlayService.isRunning)
    val message = MutableStateFlow<String?>(null)

    /** A suggested action waiting for the user's confirmation dialog. */
    val pendingConfirmation = MutableStateFlow<Pair<SuggestedAction, Risk>?>(null)

    /** A save_to_file request waiting for the SAF destination picker. */
    val pendingFileSave =
        MutableStateFlow<com.smartagent.clipboard.layer2.ExecutionResult.NeedsUserFile?>(null)

    fun acknowledgeDisclosure() {
        AgentGraph.ackDisclosure()
        AgentGraph.setAiEnabled(true)
        disclosureAcked.value = true
        aiEnabled.value = true
        message.value =
            "AI analysis enabled. Captured text will be sent to the configured model endpoint (HTTPS only)."
    }

    fun setAiEnabled(enabled: Boolean) {
        AgentGraph.setAiEnabled(enabled)
        aiEnabled.value = enabled
    }

    fun saveApiKey(key: String) {
        if (key.isBlank()) {
            message.value = "API key cannot be empty"
            return
        }
        graph.keyProvider.setApiKey(key)
        apiKeyConfigured.value = true
        message.value = "API key stored encrypted on this device"
    }

    fun refreshOverlayState() {
        overlayRunning.value = OverlayService.isRunning
    }

    fun toggleOverlay() {
        val context = getApplication<Application>()
        if (OverlayService.isRunning) {
            OverlayService.stop(context)
            message.value = "Floating button removed"
        } else {
            if (!Settings.canDrawOverlays(context)) {
                message.value = "Grant the overlay permission first (open Settings, then toggle again)"
            } else {
                OverlayService.start(context)
                message.value = "Floating AI button active"
            }
        }
        overlayRunning.value = OverlayService.isRunning
    }

    fun captureAndAnalyze() {
        viewModelScope.launch {
            val result = CaptureCoordinator.capture(getApplication(), "main_screen")
            if (result == null) message.value = "Capture failed - see notification"
        }
    }

    fun requestAction(action: SuggestedAction) {
        val risk = RiskPolicy.riskOf(action.actionType, action.risk, graph.config)
        if (ActionType.fromWire(action.actionType) == null) {
            message.value = "Rejected: action_type not in allowlist"
            return
        }
        pendingConfirmation.value = action to risk
    }

    fun confirmPendingAction(approved: Boolean) {
        val pending = pendingConfirmation.value ?: return
        pendingConfirmation.value = null
        if (!approved) return
        val (action, risk) = pending
        viewModelScope.launch {
            when (val result = graph.executor.execute(action, "execution", risk)) {
                is ExecutionResult.Done -> message.value = "Done: ${result.message}"
                is ExecutionResult.NeedsUserFile -> pendingFileSave.value = result
                is ExecutionResult.Failed -> message.value = "Failed: ${result.reason}"
            }
        }
    }

    fun completeFileSave(uri: android.net.Uri) {
        val pending = pendingFileSave.value ?: return
        pendingFileSave.value = null
        viewModelScope.launch {
            val result = graph.executor.completeSaveToUri(uri, pending.text)
            message.value = when (result) {
                is ExecutionResult.Done -> "Saved: ${result.message}"
                is ExecutionResult.Failed -> "Save failed: ${result.reason}"
                else -> "Unexpected save result"
            }
        }
    }

    fun undo(logId: Long) {
        viewModelScope.launch {
            val ok = graph.undoManager.undo(logId)
            message.value = if (ok) "Undone" else "This action cannot be undone"
        }
    }

    fun createPlan(goal: String) {
        if (goal.isBlank()) {
            message.value = "Enter a goal first"
            return
        }
        viewModelScope.launch {
            graph.planner.createPlan(goal).fold(
                onSuccess = { graph.planRunner.submit(it) },
                onFailure = { message.value = "Plan discarded: ${it.message}" },
            )
        }
    }

    fun approvePlan() {
        viewModelScope.launch {
            graph.notifications.showStopNotification("Plan running - tap STOP to abort instantly")
            graph.planRunner.approveAndRun()
            graph.notifications.cancelStopNotification()
        }
    }

    fun rejectPlan() {
        graph.planRunner.rejectPlan()
        message.value = "Plan rejected - nothing was executed"
    }

    fun confirmStep(approved: Boolean) = graph.planRunner.confirmStep(approved)

    fun hardStopPlan() {
        graph.planRunner.hardStop()
        graph.notifications.cancelStopNotification()
        message.value = "Hard stop requested"
    }

    fun scheduleAction(action: SuggestedAction, intervalMinutes: Long) {
        viewModelScope.launch {
            graph.schedules.create(
                actionType = action.actionType,
                parametersJson = action.parameters.toString(),
                label = action.label,
                intervalMinutes = intervalMinutes,
            ).fold(
                onSuccess = { message.value = "Scheduled every ${it.intervalMinutes} minutes" },
                onFailure = { message.value = "Scheduling denied: ${it.message}" },
            )
        }
    }

    fun pauseSchedule(id: String) = viewModelScope.launch { graph.schedules.pause(id) }

    fun resumeSchedule(id: String) = viewModelScope.launch { graph.schedules.resume(id) }

    fun deleteSchedule(id: String) = viewModelScope.launch { graph.schedules.delete(id) }

    fun clearMessage() {
        message.value = null
    }
}
