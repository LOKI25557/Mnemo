package com.mnemo.core.model

/**
 * Standard typed intents recognized by the Mnemo rule-based and AI parsers.
 */
enum class AssistantIntent {
    FIND_CONTACT,
    CALL_CONTACT,
    SHOW_CALENDAR_EVENTS,
    CREATE_CALENDAR_EVENT,
    SEARCH_MESSAGES,
    FIND_EMAILS,
    FIND_PHOTOS,
    OPEN_APPLICATION,
    FIND_FILES,
    SUMMARIZE_TODAY,
    EXTRACT_COMMITMENTS,
    SHOW_CALL_HISTORY,
    HELP,
    UNKNOWN
}
