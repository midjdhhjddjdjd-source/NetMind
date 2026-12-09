package com.smartagent.clipboard.layer2

/** Risk levels used by the permission gate. */
enum class Risk {
    SAFE, SENSITIVE, IRREVERSIBLE;

    companion object {
        fun fromWire(s: String): Risk? =
            entries.firstOrNull { it.name.equals(s, ignoreCase = true) }
    }
}

/**
 * Closed execution allowlist (mirrored from assets/agent_config.json).
 * Layer 2 can only execute these action types via fixed, deterministic handlers.
 * No Accessibility-based handlers are declared, so no AccessibilityService exists.
 */
enum class ActionType(
    val wire: String,
    val defaultRisk: Risk,
    val schedulable: Boolean,
) {
    OPEN_APP("open_app", Risk.SAFE, true),
    OPEN_URL("open_url", Risk.SAFE, true),
    ADD_CALENDAR_EVENT("add_calendar_event", Risk.SENSITIVE, false),
    CREATE_NOTE("create_note", Risk.SAFE, true),
    COPY_TO_CLIPBOARD("copy_to_clipboard", Risk.SAFE, true),
    TRANSLATE_TEXT("translate_text", Risk.SAFE, true),
    SUMMARIZE_TEXT("summarize_text", Risk.SAFE, true),
    SAVE_TO_FILE("save_to_file", Risk.SAFE, true),
    SEND_MESSAGE("send_message", Risk.IRREVERSIBLE, false),
    ;

    companion object {
        fun fromWire(s: String): ActionType? = entries.firstOrNull { it.wire == s }
    }
}
