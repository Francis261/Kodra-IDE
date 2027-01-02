package com.kodra.ide.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileDownloadDone
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kodra.ide.ai.AiChatMessage
import com.kodra.ide.ai.AiCodeBlock
import com.kodra.ide.ai.AiRunState
import com.kodra.ide.ai.AiVibecodeUiState
import com.kodra.ide.ui.theme.AmberWarning
import com.kodra.ide.ui.theme.EmeraldAccent
import com.kodra.ide.ui.theme.JetBrainsMonoFontFamily
import com.kodra.ide.ui.theme.RoseError

@Composable
fun AiVibecodePanel(
    aiState: AiVibecodeUiState,
    activeFilePath: String?,
    errorCount: Int,
    pendingPrompt: String?,
    onConsumePendingPrompt: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onCancel: () -> Unit,
    onClearChat: () -> Unit,
    onDismissError: () -> Unit,
    onApplyCodeToFile: (suggestedPath: String?, code: String) -> Unit,
    onCreateFileFromCode: (suggestedPath: String?, code: String) -> Unit,
    onInsertSnippet: (code: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val context = LocalContext.current

    LaunchedEffect(pendingPrompt) {
        if (!pendingPrompt.isNullOrBlank()) {
            onSendPrompt(pendingPrompt)
            onConsumePendingPrompt()
        }
    }

    LaunchedEffect(aiState.messages.size, aiState.messages.lastOrNull()?.text?.length) {
        if (aiState.messages.isNotEmpty()) {
            listState.scrollToItem(aiState.messages.lastIndex)
        }
    }

    val starterPrompts = remember(errorCount) {
        buildList {
            if (errorCount > 0) add("Fix all compiler errors in the active file")
            add("Add a dark mode toggle wired to state")
            add("Build a clean Settings screen in .kod")
            add("Add unit tests in tests/app_test.kod")
            add("Explain how this file works")
            add("Refactor using std.collections helpers")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Context header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = "Kodra AI",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Vibecode Studio",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val ctxText = activeFilePath?.substringAfterLast('/') ?: "No active file"
                    Text(
                        text = "Context: $ctxText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (errorCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = RoseError.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "$errorCount err",
                            style = MaterialTheme.typography.labelSmall,
                            color = RoseError,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }
                IconButton(
                    onClick = onClearChat,
                    modifier = Modifier.testTag("ai_clear_chat_button")
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Clear AI chat", modifier = Modifier.size(18.dp))
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Messages area
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (aiState.messages.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("Describe what you want to build", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                "Powered by Gemini via Firebase AI Logic (no API key needed). Generates complete .kod and kodra.json files you can apply, create, or insert in one tap.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(aiState.messages, key = { it.id }) { msg ->
                AiMessageBubble(
                    message = msg,
                    activeFilePath = activeFilePath,
                    onApplyCode = onApplyCodeToFile,
                    onCreateFile = onCreateFileFromCode,
                    onInsertSnippet = onInsertSnippet,
                    onCopy = { code ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Kodra AI Code", code))
                        Toast.makeText(context, "Copied code snippet", Toast.LENGTH_SHORT).show()
                    }
                )
            }

            if (aiState.runState is AiRunState.Error) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, RoseError.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Error, contentDescription = "AI Error", tint = RoseError, modifier = Modifier.size(18.dp))
                                Text(
                                    text = aiState.runState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                aiState.lastPrompt?.let { retryPrompt ->
                                    OutlinedButton(onClick = { onSendPrompt(retryPrompt) }) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Retry")
                                    }
                                }
                                TextButton(onClick = onDismissError) {
                                    Text("Dismiss")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Starter quick-prompt chips
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(starterPrompts) { prompt ->
                FilterChip(
                    selected = false,
                    enabled = !aiState.isBusy,
                    onClick = { onSendPrompt(prompt) },
                    label = { Text(prompt, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                    modifier = Modifier.testTag("ai_prompt_chip")
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Status line while generating
        if (aiState.isBusy) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    val label = when (val rs = aiState.runState) {
                        is AiRunState.Streaming -> "Streaming from ${rs.modelLabel}…"
                        else -> "Thinking with Gemini…"
                    }
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                TextButton(onClick = onCancel, modifier = Modifier.testTag("ai_cancel_button")) {
                    Icon(Icons.Default.StopCircle, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Stop", color = AmberWarning)
                }
            }
        }

        // Composer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Ask AI to build, edit, or fix code…", fontSize = 13.sp) },
                maxLines = 4,
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_composer_input")
            )
            Button(
                onClick = {
                    val trimmed = input.trim()
                    if (trimmed.isNotEmpty()) {
                        onSendPrompt(trimmed)
                        input = ""
                    }
                },
                enabled = !aiState.isBusy && input.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                modifier = Modifier.testTag("ai_send_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send prompt", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun AiMessageBubble(
    message: AiChatMessage,
    activeFilePath: String?,
    onApplyCode: (suggestedPath: String?, code: String) -> Unit,
    onCreateFile: (suggestedPath: String?, code: String) -> Unit,
    onInsertSnippet: (code: String) -> Unit,
    onCopy: (String) -> Unit
) {
    val align = if (message.isUser) Alignment.End else Alignment.Start
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = align
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (message.isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
            border = if (message.isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(if (message.isUser) 0.9f else 1f)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (message.isUser) "You" else (message.modelLabel ?: "Kodra AI"),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (message.isUser) MaterialTheme.colorScheme.onPrimaryContainer else EmeraldAccent
                    )
                    if (message.isStreaming) {
                        Text(
                            text = "LIVE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (message.text.isEmpty() && message.isStreaming) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text("Generating…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Text(
                        text = stripFencedBodies(message.text, message.codeBlocks),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (message.isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                    )
                }

                if (!message.isUser && message.codeBlocks.isNotEmpty()) {
                    message.codeBlocks.forEach { block ->
                        AiCodeBlockCard(
                            block = block,
                            activeFilePath = activeFilePath,
                            onApply = { onApplyCode(block.suggestedPath, block.code) },
                            onCreateFile = { onCreateFile(block.suggestedPath, block.code) },
                            onInsert = { onInsertSnippet(block.code) },
                            onCopy = { onCopy(block.code) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiCodeBlockCard(
    block: AiCodeBlock,
    activeFilePath: String?,
    onApply: () -> Unit,
    onCreateFile: () -> Unit,
    onInsert: () -> Unit,
    onCopy: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = block.language.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    val targetLabel = block.suggestedPath ?: activeFilePath?.substringAfterLast('/') ?: "snippet"
                    Text(
                        text = targetLabel,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onCopy) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy code", modifier = Modifier.size(16.dp))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                Text(
                    text = block.code,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            Spacer(modifier = Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onApply,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("ai_apply_code_${block.id}")
                ) {
                    Icon(Icons.Default.FileDownloadDone, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Apply", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onCreateFile,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("ai_create_file_${block.id}")
                ) {
                    Icon(Icons.Default.PostAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New File", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onInsert,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("ai_insert_snippet_${block.id}")
                ) {
                    Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Insert", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun stripFencedBodies(raw: String, blocks: List<AiCodeBlock>): String {
    if (blocks.isEmpty()) return raw
    val stripped = raw.replace(Regex("""```[A-Za-z0-9_+-]*[^\n]*\n[\s\S]*?```"""), "").trim()
    return stripped.ifEmpty { "Generated ${blocks.size} code block(s) ready to apply below:" }
}
