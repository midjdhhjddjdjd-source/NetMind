package com.smartagent.clipboard.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Typed representation of `assets/agent_config.json` - the single source of
 * truth for the analysis JSON schema and the execution action allowlist.
 */
@Serializable
data class AgentConfig(
    @SerialName("config_version") val configVersion: Int = 1,
    val analysis: AnalysisCfg,
    val execution: ExecutionCfg,
    val security: SecurityCfg = SecurityCfg(),
)

@Serializable
data class AnalysisCfg(
    val schema: JsonObject = JsonObject(emptyMap()),
    @SerialName("max_suggested_actions") val maxSuggestedActions: Int = 5,
)

@Serializable
data class ExecutionCfg(
    val allowlist: List<AllowlistEntry>,
    val scheduling: SchedulingCfg,
)

@Serializable
data class AllowlistEntry(
    @SerialName("action_type") val actionType: String,
    val risk: String,
    val schedulable: Boolean,
    @SerialName("draft_only") val draftOnly: Boolean = false,
    val parameters: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class SchedulingCfg(
    @SerialName("allowed_risks") val allowedRisks: List<String> = listOf("safe"),
    @SerialName("forbidden_action_types") val forbiddenActionTypes: List<String> = emptyList(),
    @SerialName("use_exact_alarms") val useExactAlarms: Boolean = false,
)

@Serializable
data class SecurityCfg(
    val network: String = "https_only",
    @SerialName("clipboard_as_data") val clipboardAsData: Boolean = true,
    @SerialName("capture_requires_user_tap") val captureRequiresUserTap: Boolean = true,
    @SerialName("accessibility_service_used") val accessibilityServiceUsed: Boolean = false,
)

object ConfigLoader {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(assets: android.content.res.AssetManager): AgentConfig =
        assets.open("agent_config.json").bufferedReader().use { reader ->
            json.decodeFromString<AgentConfig>(reader.readText())
        }
}
