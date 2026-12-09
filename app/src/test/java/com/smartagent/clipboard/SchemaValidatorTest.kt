package com.smartagent.clipboard

import com.smartagent.clipboard.core.AgentConfig
import com.smartagent.clipboard.layer1.SchemaValidationException
import com.smartagent.clipboard.layer1.SchemaValidator
import com.smartagent.clipboard.layer1.ValidationResult
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SchemaValidatorTest {

    private val configJson = """
    {
      "analysis": { "schema": {}, "max_suggested_actions": 2 },
      "execution": {
        "allowlist": [
          {"action_type": "open_url", "risk": "safe", "schedulable": true},
          {"action_type": "send_message", "risk": "irreversible", "schedulable": false},
          {"action_type": "add_calendar_event", "risk": "sensitive", "schedulable": false},
          {"action_type": "copy_to_clipboard", "risk": "safe", "schedulable": true}
        ],
        "scheduling": {"allowed_risks": ["safe"], "forbidden_action_types": ["send_message"]}
      }
    }
    """.trimIndent()

    private val config: AgentConfig = Json { ignoreUnknownKeys = true }
        .decodeFromString<AgentConfig>(configJson)

    private val validator = SchemaValidator(config)

    private fun validJson(actions: String = "[]") = """
    {
      "summary": "A contact card",
      "content_type": "contact",
      "suggested_actions": $actions
    }
    """.trimIndent()

    private val oneAction = """
    [{"id":"a1","label":"Copy","description":"Copy the phone number",
      "action_type":"copy_to_clipboard","parameters":{"text":"555-0100"},"risk":"safe"}]
    """.trimIndent()

    @Test
    fun `valid output passes`() {
        val result = validator.validate(validJson(oneAction))
        assertEquals(ValidationResult.Ok, result)
    }

    @Test
    fun `root must be a json object`() {
        val result = validator.validate("[1,2,3]")
        assertTrue(result is ValidationResult.Invalid)
    }

    @Test
    fun `missing required field is rejected`() {
        val bad = """{"summary":"x","content_type":"text"}"""
        val result = validator.validate(bad)
        assertTrue(result is ValidationResult.Invalid)
        assertTrue((result as ValidationResult.Invalid).reason.contains("suggested_actions"))
    }

    @Test
    fun `unknown content_type is rejected`() {
        val bad = """
        {"summary":"s","content_type":"malware","suggested_actions":[]}
        """.trimIndent()
        assertTrue(validator.validate(bad) is ValidationResult.Invalid)
    }

    @Test
    fun `action_type outside allowlist is rejected`() {
        val bad = """
        [{"id":"x","label":"l","description":"d","action_type":"format_device",
          "parameters":{},"risk":"safe"}]
        """.trimIndent()
        val result = validator.validate(validJson(bad))
        assertTrue(result is ValidationResult.Invalid)
        assertTrue((result as ValidationResult.Invalid).reason.contains("allowlist"))
    }

    @Test
    fun `invalid risk is rejected`() {
        val bad = """
        [{"id":"x","label":"l","description":"d","action_type":"open_url",
          "parameters":{},"risk":"harmless"}]
        """.trimIndent()
        assertTrue(validator.validate(validJson(bad)) is ValidationResult.Invalid)
    }

    @Test
    fun `parameters must be an object`() {
        val bad = """
        [{"id":"x","label":"l","description":"d","action_type":"open_url",
          "parameters":"http://x","risk":"safe"}]
        """.trimIndent()
        assertTrue(validator.validate(validJson(bad)) is ValidationResult.Invalid)
    }

    @Test
    fun `missing action fields are rejected`() {
        val bad = """
        [{"id":"x","label":"l","action_type":"open_url","parameters":{},"risk":"safe"}]
        """.trimIndent()
        assertTrue(validator.validate(validJson(bad)) is ValidationResult.Invalid)
    }

    @Test
    fun `too many actions is rejected`() {
        val bad = """
        [
          {"id":"1","label":"a","description":"a","action_type":"open_url","parameters":{},"risk":"safe"},
          {"id":"2","label":"b","description":"b","action_type":"open_url","parameters":{},"risk":"safe"},
          {"id":"3","label":"c","description":"c","action_type":"open_url","parameters":{},"risk":"safe"}
        ]
        """.trimIndent()
        val result = validator.validate(validJson(bad))
        assertTrue(result is ValidationResult.Invalid)
        assertTrue((result as ValidationResult.Invalid).reason.contains("too many"))
    }

    @Test
    fun `blank labels are rejected`() {
        val bad = """
        [{"id":"x","label":"  ","description":"d","action_type":"open_url",
          "parameters":{},"risk":"safe"}]
        """.trimIndent()
        assertTrue(validator.validate(validJson(bad)) is ValidationResult.Invalid)
    }
}
