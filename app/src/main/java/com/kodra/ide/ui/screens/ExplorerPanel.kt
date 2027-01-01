package com.kodra.ide.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kodra.ide.project.ProjectFileEntry
import com.kodra.ide.ui.theme.AmberWarning
import com.kodra.ide.ui.theme.EmeraldAccent
import com.kodra.ide.ui.theme.IndigoAccent
import com.kodra.ide.ui.theme.JetBrainsMonoFontFamily
import com.kodra.ide.ui.theme.RoseError
import com.kodra.ide.viewmodel.FileClipboard

@Composable
fun ProjectExplorerPanel(
    projectName: String,
    entries: List<ProjectFileEntry>,
    activeFilePath: String?,
    searchQuery: String,
    clipboard: FileClipboard?,
    onSearchChange: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onCreateFile: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onCopy: (String) -> Unit,
    onCut: (String) -> Unit,
    onPasteInto: (String) -> Unit,
    onImportFile: () -> Unit,
    modifier: Modifier = Modifier
) {
    var createFileDialog by remember { mutableStateOf<String?>(null) }
    var createFolderDialog by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<ProjectFileEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<ProjectFileEntry?>(null) }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // Explorer header toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "EXPLORER",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = projectName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row {
                IconButton(
                    onClick = { createFileDialog = "src/main/new_screen.kod" },
                    modifier = Modifier.testTag("explorer_new_file_btn")
                ) {
                    Icon(Icons.Default.NoteAdd, contentDescription = "New file", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { createFolderDialog = "components" }) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "New folder", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onImportFile) {
                    Icon(Icons.Default.FileUpload, contentDescription = "Import file", modifier = Modifier.size(18.dp))
                }
            }
        }

        // File search filter
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Filter files…", style = MaterialTheme.typography.bodySmall) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )

        if (clipboard != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${if (clipboard.isCut) "Move" else "Copy"}: ${clipboard.sourcePath.substringAfterLast('/')}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onPasteInto("") }) {
                        Text("Paste root", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(entries, key = { it.relativePath }) { entry ->
                var menuOpen by remember { mutableStateOf(false) }
                val isSelected = entry.relativePath == activeFilePath
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)
                        .clickable {
                            if (entry.isDirectory) {
                                createFileDialog = "${entry.relativePath}/new_file.kod"
                            } else {
                                onOpenFile(entry.relativePath)
                            }
                        }
                        .padding(start = (12 + entry.depth * 14).dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val (icon, tint) = fileIconAndColor(entry)
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = entry.name,
                        fontFamily = if (!entry.isDirectory) JetBrainsMonoFontFamily else MaterialTheme.typography.bodyMedium.fontFamily,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isSelected || entry.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "File options", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (entry.isDirectory) {
                                DropdownMenuItem(
                                    text = { Text("New file here") },
                                    leadingIcon = { Icon(Icons.Default.NoteAdd, contentDescription = null) },
                                    onClick = { menuOpen = false; createFileDialog = "${entry.relativePath}/new_file.kod" }
                                )
                                if (clipboard != null) {
                                    DropdownMenuItem(
                                        text = { Text("Paste here") },
                                        leadingIcon = { Icon(Icons.Default.ContentPaste, contentDescription = null) },
                                        onClick = { menuOpen = false; onPasteInto(entry.relativePath) }
                                    )
                                }
                            }
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                                onClick = { menuOpen = false; renameTarget = entry }
                            )
                            DropdownMenuItem(
                                text = { Text("Copy") },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                                onClick = { menuOpen = false; onCopy(entry.relativePath) }
                            )
                            DropdownMenuItem(
                                text = { Text("Move / Cut") },
                                leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null) },
                                onClick = { menuOpen = false; onCut(entry.relativePath) }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete", color = RoseError) },
                                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = RoseError) },
                                onClick = { menuOpen = false; deleteTarget = entry }
                            )
                        }
                    }
                }
            }
        }
    }

    createFileDialog?.let { initialPath ->
        var path by remember { mutableStateOf(initialPath) }
        AlertDialog(
            onDismissRequest = { createFileDialog = null },
            title = { Text("Create File") },
            text = {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("Relative path (e.g. src/main/settings.kod)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                )
            },
            confirmButton = {
                TextButton(onClick = { createFileDialog = null; onCreateFile(path) }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { createFileDialog = null }) { Text("Cancel") }
            }
        )
    }

    createFolderDialog?.let { initialPath ->
        var path by remember { mutableStateOf(initialPath) }
        AlertDialog(
            onDismissRequest = { createFolderDialog = null },
            title = { Text("Create Folder") },
            text = {
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("Relative folder path") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = { createFolderDialog = null; onCreateFolder(path) }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { createFolderDialog = null }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        var newName by remember { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename '${target.name}'") },
            text = {
                OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true, label = { Text("New name") })
            },
            confirmButton = {
                TextButton(onClick = { renameTarget = null; onRename(target.relativePath, newName) }) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete '${target.name}'?") },
            text = { Text("This deletes the file or folder from your project workspace.") },
            confirmButton = {
                TextButton(onClick = { deleteTarget = null; onDelete(target.relativePath) }) {
                    Text("Delete", color = RoseError)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

private fun fileIconAndColor(entry: ProjectFileEntry) = when {
    entry.isDirectory -> Icons.Default.Folder to AmberWarning
    entry.name.endsWith(".kod") -> Icons.Default.Code to Color(0xFF22D3EE)
    entry.name.endsWith(".kmod") -> Icons.Default.Settings to AmberWarning
    entry.name.endsWith(".kpkg") -> Icons.Default.DataObject to Color(0xFFA78BFA)
    entry.name.endsWith(".klock") || entry.name == "kodra.lock" -> Icons.Default.Settings to Color(0xFF94A3B8)
    entry.name.endsWith(".kodra") -> Icons.Default.DataObject to Color(0xFF38BDF8)
    entry.name.endsWith(".json") -> Icons.Default.DataObject to EmeraldAccent
    entry.name.endsWith(".kt") || entry.name.endsWith(".kts") -> Icons.Default.Code to IndigoAccent
    entry.name.endsWith(".xml") -> Icons.Default.Description to Color(0xFFF472B6)
    entry.name.endsWith(".properties") -> Icons.Default.Settings to Color(0xFF94A3B8)
    else -> Icons.Default.Description to Color(0xFF94A3B8)
}
