package com.smartagent.clipboard

import com.smartagent.clipboard.core.AgentConfig
import com.smartagent.clipboard.layer2.Risk
import com.smartagent.clipboard.layer2.RiskPolicy
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskPolicyTest {

    private val configJson = """
    {
      "analysis": { "schema": {} },
      "execution": {
        "allowlist": [
          {"action_type": "open_url", "risk": "safe", "schedulable": true},
          {"action_type": "copy_to_clipboard", "risk": "safe", "schedulable": true},
          {"action_type": "translate_text", "risk": "safe", "schedulable": true},
          {"action_type": "add_calendar_event", "risk": "sensitive", "schedulable": false},
          {"action_type": "send_message", "risk": "irreversible", "schedulable": false}
        ],
        "scheduling": {
          "allowed_risks": ["safe"],
          "forbidden_action_types": ["send_message", "add_calendar_event"]
        }
      }
    }
    """.trimIndent()

    private val config: AgentConfig = Json { ignoreUnknownKeys = true }
        .decodeFromString<AgentConfig>(configJson)

    @Test
    fun `safe actions get single confirm`() {
        assertEquals(RiskPolicy.MODE_SINGLE_CONFIRM, RiskPolicy.confirmationMode(Risk.SAFE))
    }

    @Test
    fun `sensitive actions require parameter display every time`() {
        assertEquals(
            RiskPolicy.MODE_CONFIRM_WITH_PARAMS,
            RiskPolicy.confirmationMode(Risk.SENSITIVE),
        )
        assertTrue(RiskPolicy.requiresParameterDisplay(Risk.SENSITIVE))
    }

    @Test
    fun `irreversible actions require explicit warning`() {
        assertEquals(
            RiskPolicy.MODE_EXPLICIT_WARNING,
            RiskPolicy.confirmationMode(Risk.IRREVERSIBLE),
        )
        assertTrue(RiskPolicy.requiresParameterDisplay(Risk.IRREVERSIBLE))
    }

    @Test
    fun `safe actions do not need parameter display`() {
        assertFalse(RiskPolicy.requiresParameterDisplay(Risk.SAFE))
    }

    @Test
    fun `irreversible actions can never be scheduled`() {
        assertFalse(RiskPolicy.canBeScheduled("send_message", Risk.IRREVERSIBLE, config))
    }

    @Test
    fun `sensitive actions can never be scheduled`() {
        assertFalse(RiskPolicy.canBeScheduled("add_calendar_event", Risk.SENSITIVE, config))
    }

    @Test
    fun `safe schedulable actions can be scheduled`() {
        assertTrue(RiskPolicy.canBeScheduled("open_url", Risk.SAFE, config))
        assertTrue(RiskPolicy.canBeScheduled("copy_to_clipboard", Risk.SAFE, config))
    }

    @Test
    fun `unknown actions can not be scheduled`() {
        assertFalse(RiskPolicy.canBeScheduled("format_device", Risk.SAFE, config))
    }

    @Test
    fun `model cannot downgrade risk below allowlist default`() {
        // Model claims send_message is "safe"; allowlist says irreversible -> must stay irreversible.
        val risk = RiskPolicy.riskOf("send_message", "safe", config)
        assertEquals(Risk.IRREVERSIBLE, risk)
    }

    @Test
    fun `model may escalate risk above default`() {
        // Model claims open_url is "sensitive"; allowlist default safe -> escalation respected.
        val risk = RiskPolicy.riskOf("open_url", "sensitive", config)
        assertEquals(Risk.SENSITIVE, risk)
    }

    @Test
    fun `missing model risk falls back to allowlist default`() {
        assertEquals(Risk.SENSITIVE, RiskPolicy.riskOf("add_calendar_event", null, config))
        assertEquals(Risk.IRREVERSIBLE, RiskPolicy.riskOf("send_message", null, config))
    }
}
