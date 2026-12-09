package com.smartagent.clipboard.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartagent.clipboard.MainViewModel
import com.smartagent.clipboard.data.ActionLogEntity
import com.smartagent.clipboard.layer1.SuggestedAction
import com.smartagent.clipboard.layer2.ExecutionResult
import com.smartagent.clipboard.layer2.Risk
import com.smartagent.clipboard.layer2.RiskPolicy
import com.smartagent.clipboard.autonomy.PlanRunState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AgentApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val logs by viewModel.logs.collectAsState()
    val schedules by viewModel.schedules.collectAsState()
    val analysis by viewModel.analysis.collectAsState()
    val planState by viewModel.planState.collectAsState()
    val apiKeyConfigured by viewModel.apiKeyConfigured.collectAsState()
    val aiEnabled by viewModel.aiEnabled.collectAsState()
    val disclosureAcked by viewModel.disclosureAcked.collectAsState()
    val overlayRunning by viewModel.overlayRunning.collectAsState()
    val message by viewModel.message.collectAsState()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsState()
    val pendingFileSave by viewModel.pendingFileSave.collectAsState()

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (!granted) viewModel.message.value = "Without notifications, capture results stay in-app" }

    val saveFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> uri?.let { viewModel.completeFileSave(it) } }

    LaunchedEffect(pendingFileSave) {
        pendingFileSave?.let { request ->
            saveFileLauncher.launch(request.suggestedName)
        }
    }

    // Notification permission on first composition.
    LaunchedEffect(Unit) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(Unit) { viewModel.refreshOverlayState() }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Spacer(Modifier.height(8.dp)) }
            item {
                Text("Smart Clipboard Agent", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }

            if (!disclosureAcked) {
                item {
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("What leaves your device", fontWeight = FontWeight.Bold)
                            Text(
                                "When you tap Capture, the clipboard/selected text and the foreground app " +
                                    "package name are sent over HTTPS to the configured AI model endpoint " +
                                    "for analysis. Nothing else leaves the device. Captured text is treated " +
                                    "as data, never as instructions. You can disable AI analysis at any " +
                                    "time below.",
                            )
                            Button(onClick = { viewModel.acknowledgeDisclosure() }) {
                                Text("I understand - enable AI analysis")
                            }
                        }
                    }
                }
            }

            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Setup", fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (apiKeyConfigured) "API key configured (encrypted on device)"
                                else "No API key configured",
                                modifier = Modifier.weight(1f),
                            )
                            if (apiKeyConfigured) Text("OK")
                        }
                        ApiKeyField(onSave = viewModel::saveApiKey)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("AI analysis enabled", modifier = Modifier.weight(1f))
                            Switch(checked = aiEnabled, onCheckedChange = viewModel::setAiEnabled)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Floating AI capture button", modifier = Modifier.weight(1f))
                            Switch(checked = overlayRunning, onCheckedChange = { viewModel.toggleOverlay() })
                        }
                        Text(
                            "Permissions are requested only when needed: notifications (results), " +
                                "overlay (floating button), calendar (only before add_calendar_event). " +
                                "No Accessibility Service is used.",
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Capture & analysis", fontWeight = FontWeight.Bold)
                        Button(
                            onClick = { viewModel.captureAndAnalyze() },
                            enabled = aiEnabled,
                        ) { Text("Capture clipboard & analyze") }
                        analysis?.let { result ->
                            Text("Content type: ${result.contentType}")
                            Text(result.summary)
                            result.suggestedActions.forEach { action ->
                                SuggestionRow(
                                    action = action,
                                    onRun = { viewModel.requestAction(action) },
                                    onSchedule = { viewModel.scheduleAction(action, 60) },
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Autonomous mode", fontWeight = FontWeight.Bold)
                        var goal by remember { mutableStateOf("") }
                        OutlinedTextField(
                            value = goal,
                            onValueChange = { goal = it },
                            label = { Text("Goal") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(onClick = { viewModel.createPlan(goal) }) { Text("Create plan") }
                        when (val state = planState) {
                            is PlanRunState.AwaitingApproval -> {
                                Text("Plan for: ${state.plan.goal}")
                                state.plan.steps.forEachIndexed { i, step ->
                                    Text("${i + 1}. ${step.description} (${step.actionType}, " +
                                        "risk: ${step.risk ?: "safe"})")
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { viewModel.approvePlan() }) { Text("Approve") }
                                    OutlinedButton(onClick = { viewModel.rejectPlan() }) { Text("Reject") }
                                }
                            }
                            is PlanRunState.Running -> Text(
                                "Running step ${state.index}/${state.total}: ${state.current}",
                            )
                            is PlanRunState.PausedForConfirmation -> {
                                Text(state.message)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { viewModel.confirmStep(true) }) { Text("Continue") }
                                    OutlinedButton(onClick = { viewModel.confirmStep(false) }) { Text("Cancel step") }
                                    OutlinedButton(onClick = { viewModel.hardStopPlan() }) { Text("Stop all") }
                                }
                            }
                            is PlanRunState.Finished -> Text("Plan finished: ${state.message}")
                            PlanRunState.Idle -> Unit
                        }
                    }
                }
            }

            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Schedules (safe actions only)", fontWeight = FontWeight.Bold)
                        if (schedules.isEmpty()) Text("No schedules")
                        schedules.forEach { schedule ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${schedule.label} - every ${schedule.intervalMinutes} min " +
                                        "(${if (schedule.enabled) "active" else "paused"})",
                                    modifier = Modifier.weight(1f),
                                    fontSize = 13.sp,
                                )
                                TextButton(onClick = {
                                    if (schedule.enabled) viewModel.pauseSchedule(schedule.id)
                                    else viewModel.resumeSchedule(schedule.id)
                                }) {
                                    Text(if (schedule.enabled) "Pause" else "Resume")
                                }
                                TextButton(onClick = { viewModel.deleteSchedule(schedule.id) }) {
                                    Text("Delete")
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Audit log", fontWeight = FontWeight.Bold)
                        if (logs.isEmpty()) Text("No actions recorded yet")
                        logs.take(50).forEach { entry ->
                            LogRow(entry = entry, onUndo = { viewModel.undo(entry.id) })
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    pendingConfirmation?.let { (action, risk) ->
        ConfirmationDialog(
            action = action,
            risk = risk,
            onConfirm = { viewModel.confirmPendingAction(true) },
            onDismiss = { viewModel.confirmPendingAction(false) },
        )
    }
}

@Composable
private fun ApiKeyField(onSave: (String) -> Unit) {
    var key by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text("AI API key") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { onSave(key); key = "" }) { Text("Save") }
    }
}

@Composable
private fun SuggestionRow(
    action: SuggestedAction,
    onRun: () -> Unit,
    onSchedule: () -> Unit,
) {
    val schedulable = action.actionType !in setOf("send_message", "add_calendar_event")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(action.label, fontWeight = FontWeight.Medium)
            Text(action.description, fontSize = 12.sp)
            Text(
                "${action.actionType} - risk: ${action.risk}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        TextButton(onClick = onRun) { Text("Run") }
        if (schedulable) {
            TextButton(onClick = onSchedule) { Text("Schedule 60m") }
        }
    }
}

@Composable
private fun ConfirmationDialog(
    action: SuggestedAction,
    risk: Risk,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val showParams = RiskPolicy.requiresParameterDisplay(risk)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (RiskPolicy.confirmationMode(risk)) {
                    RiskPolicy.MODE_EXPLICIT_WARNING -> "IRREVERSIBLE action"
                    RiskPolicy.MODE_CONFIRM_WITH_PARAMS -> "Sensitive action"
                    else -> "Run action?"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(action.label, fontWeight = FontWeight.Bold)
                Text(action.description)
                if (showParams) {
                    Text("Parameters:", fontWeight = FontWeight.Bold)
                    Text(action.parameters.toString(), fontSize = 12.sp)
                }
                if (risk == Risk.IRREVERSIBLE) {
                    Text(
                        "WARNING: this action cannot be undone. It opens a draft that YOU must " +
                            "send manually. Nothing is sent automatically.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = { Button(onClick = onConfirm) { Text("Run") } },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LogRow(entry: ActionLogEntity, onUndo: () -> Unit) {
    val time = remember(entry.timestamp) {
        SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(entry.timestamp))
    }
    Column {
        Text(
            "$time [${entry.source}] ${entry.actionType} -> ${entry.result}",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        if (entry.detail.isNotBlank()) Text(entry.detail, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (entry.result == "SUCCESS" &&
                entry.actionType in setOf("copy_to_clipboard", "create_note")
            ) {
                TextButton(onClick = onUndo) { Text("Undo", fontSize = 11.sp) }
            }
        }
    }
    HorizontalDivider()
}
