package com.mnemo.core.model

/**
 * Standard typed intents recognized by the Mnemo rule-based and AI parsers.
 */
enum class AssistantIntent {
    FIND_CONTACT,
    CALL_CONTACT,
    SHOW_CALENDAR_EVENTS,
    SEARCH_MESSAGES,
    OPEN_APPLICATION,
    FIND_FILES,
    SUMMARIZE_TODAY,
    EXTRACT_COMMITMENTS,
    SHOW_CALL_HISTORY,
    HELP,
    UNKNOWN
}
