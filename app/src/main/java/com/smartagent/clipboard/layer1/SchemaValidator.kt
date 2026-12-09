package com.smartagent.clipboard.layer1

import com.smartagent.clipboard.core.AgentConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Strict validation of model output against the schema + action allowlist.
 *
 * Policy: on ANY validation failure the output is DISCARDED. It is never
 * "repaired" and executed.
 */
sealed interface ValidationResult {
    data object Ok : ValidationResult
    data class Invalid(val reason: String) : ValidationResult
}

class SchemaValidator(private val config: AgentConfig) {

    private val json = Json
    private val contentTypes =
        setOf("table", "contact", "address", "code", "text", "url", "other")
    private val risks = setOf("safe", "sensitive", "irreversible")
    private val allowedActionTypes =
        config.execution.allowlist.map { it.actionType }.toSet()

    fun validate(raw: String): ValidationResult {
        val root = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (e: Exception) {
            return ValidationResult.Invalid("root is not a JSON object: ${e.message}")
        }

        listOf("summary", "content_type", "suggested_actions").forEach { field ->
            if (root[field] == null) return ValidationResult.Invalid("missing required field: $field")
        }

        val summary = root.str("summary")
            ?: return ValidationResult.Invalid("summary must be a string")
        if (summary.isBlank()) return ValidationResult.Invalid("summary must not be blank")

        val contentType = root.str("content_type")
            ?: return ValidationResult.Invalid("content_type must be a string")
        if (contentType !in contentTypes) {
            return ValidationResult.Invalid("unknown content_type: $contentType")
        }

        val actionsEl = root["suggested_actions"]!!
        val actions: JsonArray = try {
            actionsEl.jsonArray
        } catch (e: Exception) {
            return ValidationResult.Invalid("suggested_actions must be an array")
        }
        if (actions.size > config.analysis.maxSuggestedActions) {
            return ValidationResult.Invalid(
                "too many suggested_actions: ${actions.size} > ${config.analysis.maxSuggestedActions}",
            )
        }

        for ((i, el) in actions.withIndex()) {
            val obj = el as? JsonObject
                ?: return ValidationResult.Invalid("suggested_actions[$i] is not an object")
            listOf("id", "label", "description", "action_type", "parameters", "risk")
                .forEach { f ->
                    if (obj[f] == null) {
                        return ValidationResult.Invalid("suggested_actions[$i] missing field: $f")
                    }
                }
            listOf("id", "label", "description").forEach { f ->
                val v = obj.str(f)
                    ?: return ValidationResult.Invalid("suggested_actions[$i].$f must be a string")
                if (v.isBlank()) {
                    return ValidationResult.Invalid("suggested_actions[$i].$f must not be blank")
                }
            }
            val at = obj.str("action_type")!!
            if (at !in allowedActionTypes) {
                return ValidationResult.Invalid("suggested_actions[$i] action_type not in allowlist: $at")
            }
            val risk = obj.str("risk")!!
            if (risk !in risks) {
                return ValidationResult.Invalid("suggested_actions[$i] invalid risk: $risk")
            }
            val params = obj["parameters"] as? JsonObject
                ?: return ValidationResult.Invalid("suggested_actions[$i].parameters must be an object")
            if (params.size > 32) {
                return ValidationResult.Invalid("suggested_actions[$i].parameters too large")
            }
        }
        return ValidationResult.Ok
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
