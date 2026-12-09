package com.smartagent.clipboard.layer2

import com.smartagent.clipboard.core.AgentConfig

/**
 * Risk policy gate (pure Kotlin, unit-testable).
 *
 * Rules:
 * - SAFE actions need a single confirmation before running.
 * - SENSITIVE actions need confirmation with parameters displayed every time.
 * - IRREVERSIBLE actions need an explicit warning confirmation every time and
 *   can NEVER be scheduled.
 * - Scheduling allows only safe/reversible actions in the allowlist.
 */
object RiskPolicy {

    const val MODE_SINGLE_CONFIRM = "single_confirm"
    const val MODE_CONFIRM_WITH_PARAMS = "confirm_with_parameters"
    const val MODE_EXPLICIT_WARNING = "explicit_warning"

    /** Resolves the effective risk of a suggestion (model risk is only trusted if valid; otherwise the allowlist default). */
    fun riskOf(actionType: String, modelRisk: String?, config: AgentConfig): Risk {
        val declared = modelRisk?.let { Risk.fromWire(it) }
        val entry = config.execution.allowlist.firstOrNull { it.actionType == actionType }
        val fallback = entry?.risk?.let { Risk.fromWire(it) }
            ?: ActionType.fromWire(actionType)?.defaultRisk
            ?: Risk.SENSITIVE
        // Never trust a model claiming lower risk than the allowlist default.
        return if (declared != null && declared.ordinal >= fallback.ordinal) declared else fallback
    }

    /** Confirmation mode required before execution. */
    fun confirmationMode(risk: Risk): String = when (risk) {
        Risk.SAFE -> MODE_SINGLE_CONFIRM
        Risk.SENSITIVE -> MODE_CONFIRM_WITH_PARAMS
        Risk.IRREVERSIBLE -> MODE_EXPLICIT_WARNING
    }

    /** Parameters must be shown to the user for anything above safe. */
    fun requiresParameterDisplay(risk: Risk): Boolean = risk != Risk.SAFE

    /** Whether an action may be scheduled by Layer 3 (only safe, reversible, allowlisted). */
    fun canBeScheduled(actionType: String, risk: Risk, config: AgentConfig): Boolean {
        if (risk != Risk.SAFE) return false
        val entry = config.execution.allowlist.firstOrNull { it.actionType == actionType }
            ?: return false
        if (!entry.schedulable) return false
        if (entry.risk.let { Risk.fromWire(it) } != Risk.SAFE) return false
        if (actionType in config.execution.scheduling.forbiddenActionTypes) return false
        if (config.execution.scheduling.allowedRisks.none {
                Risk.fromWire(it) == Risk.SAFE
            }) return false
        return true
    }
}
