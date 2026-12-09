package com.smartagent.clipboard.layer1

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Layer 1 data model: the AI's analysis output.
 * Layer 1 can only PRODUCE these; it can never execute anything.
 */

@Serializable
data class SuggestedAction(
    val id: String,
    val label: String,
    val description: String,
    @SerialName("action_type") val actionType: String,
    val parameters: JsonObject = JsonObject(emptyMap()),
    val risk: String,
)

@Serializable
data class AnalysisResult(
    val summary: String,
    @SerialName("content_type") val contentType: String,
    @SerialName("suggested_actions") val suggestedActions: List<SuggestedAction> = emptyList(),
)

class SchemaValidationException(message: String) : Exception(message)
