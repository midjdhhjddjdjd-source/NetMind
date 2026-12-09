package com.smartagent.clipboard.core

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.app.NotificationManagerCompat
import com.smartagent.clipboard.data.ActionLogDao
import com.smartagent.clipboard.data.AppDatabase
import com.smartagent.clipboard.data.LogRepository
import com.smartagent.clipboard.layer1.AiClient
import com.smartagent.clipboard.layer1.AnalysisEngine
import com.smartagent.clipboard.layer1.SchemaValidator
import com.smartagent.clipboard.layer2.ActionExecutor
import com.smartagent.clipboard.layer2.UndoManager
import com.smartagent.clipboard.autonomy.Planner
import com.smartagent.clipboard.autonomy.PlanRunner
import com.smartagent.clipboard.autonomy.StopSignal
import com.smartagent.clipboard.layer3.ScheduleRepository
import com.smartagent.clipboard.security.ApiKeyProvider
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Simple dependency graph / service locator. All wiring happens here so that
 * the three layers stay strictly separated and explicitly connected.
 */
object AgentGraph {

    lateinit var config: AgentConfig
        private set
    lateinit var logs: LogRepository
        private set
    lateinit var actionLogDao: ActionLogDao
        private set
    lateinit var keyProvider: ApiKeyProvider
        private set
    lateinit var aiClient: AiClient
        private set
    lateinit var validator: SchemaValidator
        private set
    lateinit var engine: AnalysisEngine
        private set
    lateinit var executor: ActionExecutor
        private set
    lateinit var undoManager: UndoManager
        private set
    lateinit var notifications: NotificationHelper
        private set
    lateinit var schedules: ScheduleRepository
        private set
    lateinit var planner: Planner
        private set
    lateinit var planRunner: PlanRunner
        private set
    lateinit var stopSignal: StopSignal
        private set

    /** Latest successful analysis result, observed by the UI. */
    val lastAnalysis = MutableStateFlow<com.smartagent.clipboard.layer1.AnalysisResult?>(null)

    @Volatile
    private var initialized = false

    fun get(context: Context): AgentGraph {
        if (initialized) return this
        synchronized(this) {
            if (initialized) return this
            val app = context.applicationContext
            val db = AppDatabase.get(app)
            config = ConfigLoader.load(app.assets)
            actionLogDao = db.actionLogDao()
            logs = LogRepository(db.actionLogDao())
            keyProvider = ApiKeyProvider(app)
            aiClient = AiClient(keyProvider, BuildConfig.AI_MODEL, BuildConfig.AI_BASE_URL)
            validator = SchemaValidator(config)
            engine = AnalysisEngine(aiClient, validator)
            notifications = NotificationHelper(app)
            executor = ActionExecutor(app, logs, aiClient)
            undoManager = UndoManager(app, logs)
            stopSignal = StopSignal()
            schedules = ScheduleRepository(db.scheduleDao(), logs, config)
            planner = Planner(aiClient, config)
            planRunner = PlanRunner(executor, stopSignal)
            initialized = true
        }
        return this
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("agent_prefs", Context.MODE_PRIVATE)

    // ---- user-visible privacy switches ----

    fun isAiEnabled(context: Context): Boolean = prefs(context).getBoolean("ai_enabled", false)

    @SuppressLint("UnusedNamespace")
    fun setAiEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("ai_enabled", enabled).apply()
    }

    fun disclosureAcked(context: Context): Boolean =
        prefs(context).getBoolean("disclosure_ack", false)

    fun ackDisclosure(context: Context) {
        prefs(context).edit().putBoolean("disclosure_ack", true).apply()
    }

    @Suppress("unused")
    private fun nm(context: Context): NotificationManagerCompat =
        NotificationManagerCompat.from(context)
}
