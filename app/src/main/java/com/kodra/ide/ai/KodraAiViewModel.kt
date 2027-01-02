package com.kodra.ide.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.kodra.ide.language.KodraSpec
import com.kodra.ide.stdlib.KodraStdLibCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.UUID

data class AiCodeBlock(
    val id: String,
    val language: String,
    val suggestedPath: String?,
    val code: String
)

data class AiChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val modelLabel: String? = null,
    val isStreaming: Boolean = false,
    val codeBlocks: List<AiCodeBlock> = emptyList()
)

sealed interface AiRunState {
    data object Idle : AiRunState
    data object WaitingFirstToken : AiRunState
    data class Streaming(val modelLabel: String) : AiRunState
    data class Error(val message: String) : AiRunState
}

data class AiVibecodeUiState(
    val messages: List<AiChatMessage> = emptyList(),
    val runState: AiRunState = AiRunState.Idle,
    val lastPrompt: String? = null
) {
    val isBusy: Boolean get() = runState is AiRunState.WaitingFirstToken || runState is AiRunState.Streaming
}

/**
 * Gemini-powered vibecoding assistant backed by Firebase AI Logic (`Firebase.ai`) and App Check.
 * Streams responses directly from the model with primary-to-fallback failover on transient errors only.
 */
class KodraAiViewModel : ViewModel() {

    private val kodraSystemInstruction: Content by lazy {
        val widgets = KodraSpec.components.map { it.type }.sorted().joinToString(", ")
        val actions = KodraSpec.actions.map { it.type }.sorted().joinToString(", ")
        val builtins = KodraSpec.builtinSignatures.values.joinToString("; ")
        val stdModules = KodraStdLibCatalog.modules.joinToString("; ") { "${it.id} (${it.exports.joinToString()})" }
        content {
            text(
                """
                You are the AI coding assistant inside Kodra IDE. You help developers vibecode, design, debug, and test apps in the Kodra language (Spec v${KodraSpec.SPEC_VERSION}).
                Respond concisely and practically. When returning code that should be applied or saved, ALWAYS put it inside fenced markdown code blocks using this header format on the very first line inside the fence or right above it:
                ```kod // file: src/main.kod
                ...complete native .kod file content...
                ```
                or for TOML project manifests:
                ```toml // file: kodra.toml
                ...complete kodra.toml content...
                ```
                Rules:
                - Prefer **pure native `.kod` + `kodra.toml`** (NO JSON UI or JSON actions for new apps). Never emit deprecated `.kodra` files.
                - Preserve existing project architecture, state names, and working screens unless asked to change them.
                - Native `.kod` DSL supports: `app Name { start Screen; navigation { screen Home(label = "Home", icon = "home") } }`, `screen`, `component`, `state`, `computed`, `let`, `var`, `const`, `fun`/`fn`, `pub`, `export`, `async`, `await`, `class`/`init`, `struct`, `enum`, `interface`, `import "./logic"` or dotted imports (`import app.models.User`), `if/else`, `when`/`match`, `for item in items`, `while`, `repeat`, `try/catch`, `return`, named widget args (`column(padding = 16, spacing = 12) { ... }`, `row`, `card`, `grid`, `heading`, `text`, `button("Send", variant = "primary") { ... }`, `input(placeholder = "...", binding = name)`, `toggle`, `checkbox`, `slider`, `dropdown`, `list`, `chip`, `badge`, `progress`, `snackbar`, `modal`, `bottomSheet`, `fab`, `image`, `divider`, `spacer`).
                - Legacy `kodra.json` v${KodraSpec.SPEC_VERSION} remains supported for backward compatibility, including structured expression nodes `{"op": "const"|"var"|"add"|"sub"|"mul"|"div"|"mod"|"eq"|"neq"|"gt"|"gte"|"lt"|"lte"|"and"|"or"|"not"|"neg"|"if"|"call"|"member"|"index"|"object", ...}`.
                - Valid JSON UI widgets (25): $widgets.
                - Valid JSON actions (39): $actions.
                - Valid built-in functions (35): $builtins.
                - Standard library modules (16): $stdModules.
                - Tests live under `tests/*_test.kod` using `fn test_*()` with `assertEq`, `assertTrue`, `assertFalse`, `assertNotNull`, `fail`.
                - Never ask the user for an API key or invent unavailable Android/iOS APIs.
                - Keep code blocks complete and ready to apply directly.
                """.trimIndent()
            )
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            systemInstruction = kodraSystemInstruction
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = kodraSystemInstruction
        )
    }

    private val _uiState = MutableStateFlow(AiVibecodeUiState())
    val uiState: StateFlow<AiVibecodeUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    fun sendPrompt(
        userMessage: String,
        projectName: String,
        activeFilePath: String?,
        activeFileContent: String?,
        diagnosticsSummary: String?,
        projectFileList: List<String>
    ) {
        val clean = userMessage.trim()
        if (clean.isEmpty() || _uiState.value.isBusy) return

        val historySnapshot = buildConversationHistory(_uiState.value.messages)
        val userMsg = AiChatMessage(isUser = true, text = clean)
        val assistantMsgId = UUID.randomUUID().toString()

        _uiState.update { state ->
            state.copy(
                messages = state.messages + userMsg + AiChatMessage(
                    id = assistantMsgId,
                    isUser = false,
                    text = "",
                    isStreaming = true
                ),
                runState = AiRunState.WaitingFirstToken,
                lastPrompt = clean
            )
        }

        val groundedPrompt = buildGroundedPrompt(
            userMessage = clean,
            projectName = projectName,
            activeFilePath = activeFilePath,
            activeFileContent = activeFileContent,
            diagnosticsSummary = diagnosticsSummary,
            projectFileList = projectFileList
        )

        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            try {
                streamWithFallback(
                    history = historySnapshot,
                    promptText = groundedPrompt,
                    assistantMsgId = assistantMsgId
                )
            } catch (ce: CancellationException) {
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages.map { m ->
                            if (m.id == assistantMsgId) {
                                m.copy(
                                    isStreaming = false,
                                    text = m.text.ifBlank { "Generation cancelled." },
                                    codeBlocks = extractCodeBlocks(m.text)
                                )
                            } else m
                        },
                        runState = AiRunState.Idle
                    )
                }
                throw ce
            } catch (t: Throwable) {
                val msg = formatAiError(t)
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages.filterNot { it.id == assistantMsgId && it.text.isBlank() }
                            .map { m ->
                                if (m.id == assistantMsgId) {
                                    m.copy(isStreaming = false, codeBlocks = extractCodeBlocks(m.text))
                                } else m
                            },
                        runState = AiRunState.Error(msg)
                    )
                }
            }
        }
    }

    fun cancelGeneration() {
        activeJob?.cancel()
        activeJob = null
    }

    fun clearChat() {
        activeJob?.cancel()
        activeJob = null
        _uiState.value = AiVibecodeUiState()
    }

    fun dismissError() {
        _uiState.update {
            if (it.runState is AiRunState.Error) it.copy(runState = AiRunState.Idle) else it
        }
    }

    private suspend fun streamWithFallback(
        history: List<Content>,
        promptText: String,
        assistantMsgId: String
    ) {
        try {
            streamFromModel(primaryModel, PRIMARY_LABEL, PRIMARY_TIMEOUT_MS, history, promptText, assistantMsgId)
        } catch (t: Throwable) {
            if (t is CancellationException && t !is TimeoutCancellationException) throw t
            if (!shouldFallback(t)) throw t
            currentCoroutineContext().ensureActive()
            _uiState.update { state ->
                state.copy(
                    messages = state.messages.map { m ->
                        if (m.id == assistantMsgId) m.copy(text = "", modelLabel = FALLBACK_LABEL) else m
                    },
                    runState = AiRunState.WaitingFirstToken
                )
            }
            streamFromModel(fallbackModel, FALLBACK_LABEL, FALLBACK_TIMEOUT_MS, history, promptText, assistantMsgId)
        }
    }

    private suspend fun streamFromModel(
        model: GenerativeModel,
        label: String,
        timeoutMs: Long,
        history: List<Content>,
        promptText: String,
        assistantMsgId: String
    ) {
        var accumulated = ""
        var sawText = false
        withTimeout(timeoutMs) {
            val chat = model.startChat(history)
            chat.sendMessageStream(promptText).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    sawText = true
                    accumulated += delta
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages.map { m ->
                                if (m.id == assistantMsgId) {
                                    m.copy(text = accumulated, modelLabel = label, isStreaming = true)
                                } else m
                            },
                            runState = AiRunState.Streaming(label)
                        )
                    }
                }
            }
        }
        if (!sawText) {
            throw IllegalStateException("The AI model returned an empty response. Please try again.")
        }
        val blocks = extractCodeBlocks(accumulated)
        _uiState.update { state ->
            state.copy(
                messages = state.messages.map { m ->
                    if (m.id == assistantMsgId) {
                        m.copy(text = accumulated, modelLabel = label, isStreaming = false, codeBlocks = blocks)
                    } else m
                },
                runState = AiRunState.Idle
            )
        }
    }

    private fun shouldFallback(t: Throwable): Boolean = when (t) {
        is TimeoutCancellationException,
        is RequestTimeoutException,
        is QuotaExceededException -> true
        is ServerException -> {
            val msg = t.message.orEmpty()
            msg.contains("429") || msg.contains("503") || msg.contains("504") ||
                msg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                msg.contains("UNAVAILABLE", ignoreCase = true) ||
                msg.contains("DEADLINE_EXCEEDED", ignoreCase = true)
        }
        else -> false
    }

    private fun buildConversationHistory(messages: List<AiChatMessage>): List<Content> {
        return messages
            .filter { !it.isStreaming && it.text.isNotBlank() }
            .takeLast(10)
            .map { msg ->
                content(role = if (msg.isUser) "user" else "model") {
                    text(msg.text.take(4000))
                }
            }
    }

    private fun buildGroundedPrompt(
        userMessage: String,
        projectName: String,
        activeFilePath: String?,
        activeFileContent: String?,
        diagnosticsSummary: String?,
        projectFileList: List<String>
    ): String = buildString {
        appendLine("Project: $projectName")
        if (projectFileList.isNotEmpty()) {
            appendLine("Files: ${projectFileList.take(25).joinToString(", ")}")
        }
        if (!activeFilePath.isNullOrBlank()) {
            appendLine("Active file: $activeFilePath")
            if (!activeFileContent.isNullOrBlank()) {
                val clipped = activeFileContent.take(6500)
                appendLine("```")
                appendLine(clipped)
                if (activeFileContent.length > 6500) appendLine("// ... (truncated)")
                appendLine("```")
            }
        }
        if (!diagnosticsSummary.isNullOrBlank()) {
            appendLine("Current compiler diagnostics:")
            appendLine(diagnosticsSummary.take(2000))
        }
        appendLine()
        appendLine("User request:")
        appendLine(userMessage)
    }

    private fun formatAiError(t: Throwable): String {
        val raw = t.message.orEmpty()
        return when {
            t is TimeoutCancellationException || t is RequestTimeoutException ->
                "AI request timed out. Check your connection and tap Retry."
            t is QuotaExceededException || raw.contains("429") ->
                "AI quota temporarily reached. Wait a moment and retry."
            raw.contains("App Check", ignoreCase = true) || raw.contains("403") ->
                "Firebase App Check verification failed. Run from the authorized build and retry."
            raw.isNotBlank() -> raw
            else -> "AI request failed (${t::class.simpleName})."
        }
    }

    companion object {
        private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
        private const val PRIMARY_LABEL = "Gemini 4"
        private const val PRIMARY_TIMEOUT_MS = 25_000L

        private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
        private const val FALLBACK_LABEL = "Gemini 3.5 Lite"
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val FENCE_REGEX = Regex("""```([A-Za-z0-9_+-]*)([^\n]*)\n([\s\S]*?)```""")
        private val PATH_HINT_REGEX = Regex("""(?:file|path)\s*[:=]\s*([A-Za-z0-9_./-]+\.[A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)

        fun extractCodeBlocks(markdown: String): List<AiCodeBlock> {
            val out = mutableListOf<AiCodeBlock>()
            FENCE_REGEX.findAll(markdown).forEachIndexed { idx, match ->
                val lang = match.groupValues[1].trim().ifEmpty { "kod" }
                val headerMeta = match.groupValues[2].trim()
                val body = match.groupValues[3].trimEnd()
                if (body.isBlank()) return@forEachIndexed
                var suggestedPath = PATH_HINT_REGEX.find(headerMeta)?.groupValues?.getOrNull(1)
                if (suggestedPath == null) {
                    val firstLine = body.lineSequence().firstOrNull().orEmpty()
                    suggestedPath = PATH_HINT_REGEX.find(firstLine)?.groupValues?.getOrNull(1)
                }
                val cleanedBody = body.lines().let { lines ->
                    if (lines.isNotEmpty() && PATH_HINT_REGEX.containsMatchIn(lines.first()) &&
                        (lines.first().trimStart().startsWith("//") || lines.first().trimStart().startsWith("#"))
                    ) {
                        lines.drop(1).joinToString("\n").trimStart('\n')
                    } else body
                }
                out.add(
                    AiCodeBlock(
                        id = "cb_$idx",
                        language = lang,
                        suggestedPath = suggestedPath,
                        code = cleanedBody
                    )
                )
            }
            return out
        }
    }
}
