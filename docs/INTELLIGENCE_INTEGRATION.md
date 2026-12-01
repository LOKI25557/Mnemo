# Mnemo Core Intelligence Engine — Integration Contracts & Architecture Guide
**Document Version:** 2.0.0  
**Module:** `:intelligence` (Mnemo Intelligence Architecture)  
**Target Audience:** Android Presentation (`:app`), System Connectors (`:connectors`), Security (`:core:security`)  
**Security Classification:** High Privacy (Local-First Retrieval & Dual-Vault Safe)

---

## 1. Executive Summary & Non-Negotiable Architectural Rules

Mnemo is an offline-first, privacy-first personal memory assistant for Android. The Core Intelligence Engine (`:intelligence`) coordinates natural-language intent recognition, fuzzy candidate ranking, tool routing, multi-source evidence synthesis, and structured query execution.

### Architectural Invariants:
1. **Strictly Zero Internet:** No `android.permission.INTERNET`. No remote LLMs, Firebase retrieval, or third-party cloud analytics. All computation executes locally on-device.
2. **Evidence-Grounded Provenance:** Every response returned to the user must link back to traceable local on-device records via `SourceReference`. The engine never hallucinates or fabricates ungrounded information.
3. **Graceful Ambiguity Handling:** When multiple candidates have near-identical match scores, the engine sets `requiresConfirmation = true` and asks the user for clarification rather than making an arbitrary guess.
4. **Decoupled Architecture:** The core engine is agnostic of Android UI components and specific speech-to-text frameworks.

---

## 2. System Architecture & Component Interaction

```mermaid
flowchart TD
    subgraph UI_Layer ["Voice & UI Layer (Pravee)"]
        VoiceInput["SpeechRecognizer / Floating Mic"]
        TTS["Text-To-Speech Engine"]
        ChatScreen["Conversational UI"]
    end

    subgraph Intelligence_Layer ["Mnemo Core Intelligence Engine"]
        Engine["AssistantEngine.processQuery()"]
        Parser["RuleBasedCommandParser"]
        Fuzzy["FuzzyMatchEngine\n(Damerau-Levenshtein)"]
        Orchestrator["RetrievalOrchestrator"]
        Router["DefaultToolRouter"]
        Registry["ToolRegistry"]
    end

    subgraph Connectors_Layer ["System Connectors (Nikitha)"]
        ContactsConn["ContactsConnector\n(tool.contacts.find)"]
        CallConn["CallLogConnector\n(tool.calls.history)"]
        CalendarConn["CalendarConnector\n(tool.calendar.events)"]
        NotifConn["NotificationsConnector\n(tool.messages.search)"]
        FilesConn["FilesConnector\n(tool.files.search)"]
    end

    subgraph Storage_Layer ["Secure Storage"]
        Room["SQLCipher Encrypted Room DB"]
        FTS["FTS4 Virtual Search Tables"]
    end

    VoiceInput -->|"rawQuery: String"| Engine
    Engine --> Parser
    Parser -->|"AssistantCommand"| Router
    Router --> Registry
    Registry --> ContactsConn & CallConn & CalendarConn & NotifConn & FilesConn
    Fuzzy -.->|"Rank & Ambiguity"| Orchestrator
    Orchestrator --> Room & FTS
    Engine -->|"AssistantResult"| TTS & ChatScreen
```

---

## 3. Core Data Contracts (`:core:model`)

### 3.1. Query Response Model: `AssistantResult`

Every assistant operation returns an `AssistantResult`:

```kotlin
data class AssistantResult(
    val isSuccess: Boolean,
    val message: String,
    val sources: List<SourceReference> = emptyList(),
    val error: AssistantError? = null,
    val requiresConfirmation: Boolean = false,
    val data: List<MemoryItem> = emptyList()
)
```

| Field | Purpose |
| :--- | :--- |
| `isSuccess` | `true` if the operation succeeded or completed meaningfully; `false` on fatal error. |
| `message` | Human-readable response formatted for both conversational display and Text-To-Speech (TTS). |
| `sources` | Canonical references to original records on device for citation and deep-linking. |
| `error` | Detailed error model when `isSuccess == false`. |
| `requiresConfirmation` | Set to `true` when multiple candidates are similarly relevant and clarification is required. |
| `data` | Raw list of `MemoryItem` entities retrieved for rich UI rendering (contact cards, event cards). |

### 3.2. Evidence Provenance Model: `SourceReference`

```kotlin
data class SourceReference(
    val sourceType: DataSourceType,
    val title: String,
    val sourceUri: String,
    val snippet: String? = null
)
```

- `sourceType`: Enum representing origin (`CONTACT`, `CALL_LOG`, `CALENDAR`, `MESSAGES`, `NOTIFICATIONS`, `LOCAL_FILES`).
- `sourceUri`: Canonical Android URI (e.g. `content://com.android.contacts/data/42`, `content://call_log/calls/15`). Used by the UI to open native details on click.
- `snippet`: Extracted excerpt proving provenance without revealing irrelevant private context.

### 3.3. Structured Error Model: `AssistantError`

```kotlin
data class AssistantError(
    val code: String,                     // "PERMISSION_DENIED", "NOT_FOUND", "EXECUTION_FAILED"
    val message: String,
    val requiredPermission: String? = null, // e.g. "android.permission.READ_CONTACTS"
    val cause: Throwable? = null
)
```

---

## 4. Pravee's Integration Guide (Voice & UI Layer)

Pravee is responsible for voice capture (speech-to-text), floating overlay lifecycle, and text-to-speech audio feedback.

### 4.1. How to Submit Queries

Inject or obtain `AssistantEngine` via `AppContainer.assistantEngine`. All operations run asynchronously via Kotlin Coroutines.

```kotlin
class VoiceAssistantCoordinator(
    private val assistantEngine: AssistantEngine,
    private val ttsEngine: TextToSpeech,
    private val permissionRequester: (String) -> Unit
) {
    suspend fun handleTranscribedSpeech(recognizedText: String) {
        // 1. Submit query to core intelligence
        val result: AssistantResult = assistantEngine.processQuery(recognizedText)

        // 2. Handle Permission Denials
        if (!result.isSuccess && result.error?.code == "PERMISSION_DENIED") {
            result.error.requiredPermission?.let { permission ->
                // Prompt user to grant permission in system settings or runtime dialog
                permissionRequester(permission)
            }
            speak(result.message)
            return
        }

        // 3. Handle Ambiguity & Clarification
        if (result.requiresConfirmation) {
            // Display options list and prompt user for speech confirmation
            displayClarificationOptions(result.message, result.data)
            speak(result.message)
            return
        }

        // 4. Handle Successful Answer
        if (result.isSuccess) {
            displayAnswer(
                answerText = result.message,
                sources = result.sources,
                items = result.data
            )
            // Voice TTS feedback
            speak(result.message)
        } else {
            // Fallback error feedback
            speak(result.message)
        }
    }

    private fun speak(text: String) {
        ttsEngine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mnemo_speech_id")
    }
}
```

### 4.2. Recommended UI Presentation for Sources
- When `result.sources.isNotEmpty()`, render interactive chips under the assistant bubble.
- Tapping a chip invokes `context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.sourceUri)))`.

---

## 5. Nikitha's Integration Guide (System Connectors & Memory)

Nikitha is responsible for device data extraction (Contacts, Call Logs, Calendar, Notifications, Files/PDFs).

### 5.1. Implementing a Connector Contract

Connectors must implement their corresponding interface from `:core:model` (e.g. `ContactsConnector`, `CallLogConnector`, `FilesConnector`).

Example contract implementation for Call Logs:

```kotlin
package com.mnemo.connectors.calls

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.CallLogConnector

class AndroidCallLogConnector(private val context: Context) : CallLogConnector {

    override suspend fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
    }

    override suspend fun getRecentCalls(limit: Int): List<MemoryItem> {
        if (!hasPermission()) return emptyList()
        // Query CallLog.Calls.CONTENT_URI and map to List<MemoryItem>
        return queryCallLog(null, null, limit)
    }

    override suspend fun getCallsForContact(contactNameOrNumber: String, limit: Int): List<MemoryItem> {
        if (!hasPermission() || contactNameOrNumber.isBlank()) return emptyList()
        val query = "%${contactNameOrNumber.trim()}%"
        return queryCallLog(
            selection = "${CallLog.Calls.CACHED_NAME} LIKE ? OR ${CallLog.Calls.NUMBER} LIKE ?",
            selectionArgs = arrayOf(query, query),
            limit = limit
        )
    }

    override suspend fun getMissedCalls(limit: Int): List<MemoryItem> {
        if (!hasPermission()) return emptyList()
        return queryCallLog(
            selection = "${CallLog.Calls.TYPE} = ?",
            selectionArgs = arrayOf(CallLog.Calls.MISSED_TYPE.toString()),
            limit = limit
        )
    }
}
```

### 5.2. Wrapping a Connector into an Executable `MnemoTool`

To make a connector accessible to the command parser and tool router, wrap it into an implementation of `MnemoTool`:

```kotlin
package com.mnemo.intelligence.tools

import com.mnemo.core.model.*
import com.mnemo.core.model.connector.CallLogConnector
import com.mnemo.core.model.tool.MnemoTool

class ViewCallHistoryTool(
    private val callLogConnector: CallLogConnector? = null
) : MnemoTool {
    override val id: String = "tool.calls.history"
    override val name: String = "Call History"
    override val description: String = "Retrieves recent call history and missed calls."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter("query", "string", "Contact name or phone number", isRequired = false),
        ToolParameter("type", "string", "Call filter: all, missed, outgoing, incoming", isRequired = false)
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        if (callLogConnector == null) {
            return AssistantResult.failure(
                message = "Call log connector is not available on this device.",
                error = AssistantError.notFound("connector", "CallLogConnector")
            )
        }

        if (!callLogConnector.hasPermission()) {
            return AssistantResult.failure(
                message = "Call log permission (READ_CALL_LOG) is required to view call history.",
                error = AssistantError.permissionDenied("android.permission.READ_CALL_LOG", "Call log permission missing")
            )
        }

        val contactQuery = (arguments["query"] ?: arguments["name"])?.trim() ?: ""
        val filter = arguments["type"]?.trim()?.lowercase() ?: "all"

        val records = when {
            filter == "missed" -> callLogConnector.getMissedCalls(10)
            contactQuery.isNotBlank() -> callLogConnector.getCallsForContact(contactQuery, 10)
            else -> callLogConnector.getRecentCalls(15)
        }

        if (records.isEmpty()) {
            return AssistantResult.success("No call records found.", emptyList())
        }

        val sources = records.map {
            SourceReference(
                sourceType = DataSourceType.CALL_LOG,
                title = it.title,
                sourceUri = it.sourceUri,
                snippet = it.content
            )
        }

        val summary = buildString {
            append("Recent call records:\n\n")
            records.take(5).forEachIndexed { i, r ->
                append("${i + 1}. ${r.title} (${r.content})\n")
            }
        }.trim()

        return AssistantResult.success(summary, sources = sources, data = records)
    }
}
```

### 5.3. Registering with `ToolRegistry`

Register the tool inside `AppContainer`:

```kotlin
toolRegistry.register(ViewCallHistoryTool(callLogConnector))
```

If a custom intent mapping is required, register it dynamically:

```kotlin
toolRegistry.registerIntentMapping(AssistantIntent.SHOW_CALL_HISTORY, "tool.calls.history")
```

---

## 6. Multi-Source Compound Queries (Contacts + Call History)

When a user submits a compound query such as:
> *"Find Rahul's number and show me when I last spoke to him."*

The core intelligence layer processes it as follows:
1. `RuleBasedCommandParser` recognizes the primary intent `FIND_CONTACT` and secondary intent `SHOW_CALL_HISTORY` with parameter `query = "Rahul"`.
2. `DefaultToolRouter` inspects `command.allIntents()`:
   - Discovers `tool.contacts.find` and `tool.calls.history`.
   - Eliminates duplicate tool executions.
   - Executes both tools asynchronously.
3. `DefaultToolRouter` merges results:
   - Joins user-facing summaries into a coherent combined response.
   - Unifies `SourceReference` lists across both sources.
   - Merges underlying `MemoryItem` payloads for rich UI display.
   - Preserves partial success if one connector lacks permission, reporting both the answer and the needed permission cleanly.

---

## 7. Reusable Fuzzy Matching (`FuzzyMatchEngine`)

For fuzzy matching of misspelled names (e.g. `"Rhaul"` for `"Rahul"`), connectors can reuse Mnemo Intelligence's `FuzzyMatchEngine`:

```kotlin
val fuzzyEngine = FuzzyMatchEngine()

val rankedResults = fuzzyEngine.matchAndRankMultiField(
    query = userInput,
    items = candidateContacts,
    minScoreThreshold = 0.45f,
    fieldSelectors = mapOf(
        "name" to { it.displayName },
        "phone" to { it.phoneNumber }
    )
)

// Check if top candidates are ambiguous:
val isAmbiguous = fuzzyEngine.isAmbiguous(rankedResults, ambiguityMargin = 0.08f)
```

The algorithm uses **Damerau-Levenshtein edit distance** with full support for single-character adjacent transpositions, token-level matching, prefix boosts, and explainable match diagnostics.
