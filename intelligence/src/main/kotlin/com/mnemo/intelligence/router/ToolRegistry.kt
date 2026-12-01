package com.mnemo.intelligence.router

import com.mnemo.core.model.AssistantIntent
import com.mnemo.core.model.tool.MnemoTool
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory registry storing all active tools and connectors available to Mnemo.
 * Provides capability discovery, lifecycle registration, and intent-to-tool routing.
 */
class ToolRegistry {

    private val tools = ConcurrentHashMap<String, MnemoTool>()
    private val intentMappings = ConcurrentHashMap<AssistantIntent, String>()

    init {
        // Register default intent-to-tool mappings
        registerIntentMapping(AssistantIntent.FIND_CONTACT, "tool.contacts.find")
        registerIntentMapping(AssistantIntent.CALL_CONTACT, "tool.contacts.call")
        registerIntentMapping(AssistantIntent.SHOW_CALL_HISTORY, "tool.calls.history")
        registerIntentMapping(AssistantIntent.SHOW_CALENDAR_EVENTS, "tool.calendar.events")
        registerIntentMapping(AssistantIntent.CREATE_CALENDAR_EVENT, "tool.calendar.create")
        registerIntentMapping(AssistantIntent.SEARCH_MESSAGES, "tool.messages.search")
        registerIntentMapping(AssistantIntent.FIND_EMAILS, "tool.email.search")
        registerIntentMapping(AssistantIntent.FIND_PHOTOS, "tool.media.search")
        registerIntentMapping(AssistantIntent.OPEN_APPLICATION, "tool.apps.open")
        registerIntentMapping(AssistantIntent.FIND_FILES, "tool.files.search")
        registerIntentMapping(AssistantIntent.SUMMARIZE_TODAY, "tool.calendar.events")
        registerIntentMapping(AssistantIntent.EXTRACT_COMMITMENTS, "tool.messages.search")
    }

    fun register(tool: MnemoTool) {
        tools[tool.id] = tool
    }

    fun unregister(toolId: String) {
        tools.remove(toolId)
    }

    fun get(toolId: String): MnemoTool? = tools[toolId]

    fun hasTool(toolId: String): Boolean = tools.containsKey(toolId)

    fun getAll(): List<MnemoTool> = tools.values.toList()

    fun registerIntentMapping(intent: AssistantIntent, toolId: String) {
        intentMappings[intent] = toolId
    }

    fun findToolForIntent(intent: AssistantIntent): MnemoTool? {
        val targetId = intentMappings[intent] ?: return null
        return tools[targetId]
    }

    fun findToolsByCapability(keyword: String): List<MnemoTool> {
        val lower = keyword.lowercase()
        return tools.values.filter {
            it.name.lowercase().contains(lower) ||
            it.description.lowercase().contains(lower) ||
            it.id.lowercase().contains(lower)
        }
    }

    val size: Int get() = tools.size

    fun clear() {
        tools.clear()
        intentMappings.clear()
    }
}
