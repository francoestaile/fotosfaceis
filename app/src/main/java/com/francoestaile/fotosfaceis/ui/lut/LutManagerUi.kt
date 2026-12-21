package com.francoestaile.fotosfaceis.ui.lut

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.francoestaile.fotosfaceis.FotosFaceisApp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.data.LutInfo
import com.francoestaile.fotosfaceis.data.LutOrigin
import com.francoestaile.fotosfaceis.lut.LutNames
import com.francoestaile.fotosfaceis.lut.LutImportManager
import kotlinx.coroutines.launch

@Composable
fun LutManagerSection(snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val app = context.applicationContext as FotosFaceisApp
    val repo = app.container.lutRepository
    val scope = rememberCoroutineScope()

    val imported by repo.userLutsState.collectAsStateWithLifecycle()
    var builtin by remember { mutableStateOf<List<LutInfo>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        builtin = runCatching { repo.builtinLuts() }.getOrDefault(emptyList())
    }

    val pendingUris = remember { mutableStateOf<List<Uri>>(emptyList()) }
    var nameIndex by remember { mutableStateOf(-1) }
    var nameValue by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            pendingUris.value = uris
            nameIndex = 0
            nameValue = suggestedName(context, uris.first())
        }
    }

    var renameTarget by remember { mutableStateOf<LutInfo?>(null) }
    var deleteTarget by remember { mutableStateOf<LutInfo?>(null) }
    val invalidNameText = stringResource(R.string.lut_invalid_name)
    val duplicateNameTemplate = stringResource(R.string.lut_duplicate_name, "%1s")
    val addedTemplate = stringResource(R.string.lut_added, "%1s")
    val skippedTemplate = stringResource(R.string.lut_import_skipped)
    val deletedTemplate = stringResource(R.string.lut_deleted, "%1s")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.lut_section_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.lut_counters, builtin.size, imported.size), style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { runCatching { picker.launch(arrayOf("*/*")) } }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.lut_import_button))
        }

        if (imported.isEmpty()) {
            Text(stringResource(R.string.lut_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        imported.forEach { lut ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(lut.displayName, style = MaterialTheme.typography.bodyLarge)
                    Text("${lut.size}³", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { renameTarget = lut }) { Text(stringResource(R.string.lut_rename)) }
                TextButton(onClick = { deleteTarget = lut }) { Text(stringResource(R.string.lut_delete)) }
            }
        }

        Text(stringResource(R.string.lut_builtin_readonly), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        builtin.forEach { lut ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(lut.displayName, style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.lut_builtin), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (nameIndex >= 0 && nameIndex < pendingUris.value.size) {
        val uri = pendingUris.value[nameIndex]
        var nameError by remember(uri) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { nameIndex = -1; pendingUris.value = emptyList() },
            title = { Text(stringResource(R.string.lut_name_title)) },
            text = {
                OutlinedTextField(
                    value = nameValue,
                    onValueChange = { nameValue = it.take(40) },
                    singleLine = true,
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it) } },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = nameValue.trim()
                    if (name.isEmpty()) {
                        nameError = invalidNameText
                    } else {
                        val allNames = imported.map { it.displayName.lowercase() }
                        if (allNames.contains(name.lowercase())) {
                            nameError = duplicateNameTemplate.replace("%1s", uniqueName(name, allNames))
                        } else {
                            scope.launch {
                                val summary = LutImportManager.importUris(context, listOf(uri), mapOf(uri to name))
                                snackbarHostState.showSnackbar(
                                    if (summary.imported.isNotEmpty()) addedTemplate.replace("%1s", summary.imported.first())
                                    else summary.skipped.firstOrNull() ?: skippedTemplate,
                                )
                                if (nameIndex + 1 < pendingUris.value.size) {
                                    nameIndex++
                                    nameValue = suggestedName(context, pendingUris.value[nameIndex])
                                } else {
                                    nameIndex = -1
                                    pendingUris.value = emptyList()
                                }
                            }
                        }
                    }
                }) { Text(stringResource(R.string.lut_name_save)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (nameIndex + 1 < pendingUris.value.size) nameIndex++ else { nameIndex = -1; pendingUris.value = emptyList() }
                }) { Text(stringResource(R.string.lut_import_skip)) }
            },
        )
    }

    renameTarget?.let { lut ->
        var value by remember(lut.id) { mutableStateOf(lut.displayName) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.lut_rename)) },
            text = { OutlinedTextField(value = value, onValueChange = { value = it.take(40) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (value.trim().isNotEmpty()) scope.launch { repo.renameUserLut(lut.id, value.trim()) }
                    renameTarget = null
                }) { Text(stringResource(R.string.lut_name_save)) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }

    deleteTarget?.let { lut ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.lut_delete_confirm, lut.displayName)) },
            text = { Text(stringResource(R.string.lut_delete_used, 0)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val deleted = repo.deleteUserLut(lut.id)
                        if (deleted) snackbarHostState.showSnackbar(deletedTemplate.replace("%1s", lut.displayName))
                    }
                    deleteTarget = null
                }) { Text(stringResource(R.string.lut_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.dialog_cancel)) } },
        )
    }
}

private fun suggestedName(context: android.content.Context, uri: Uri): String {
    val leaf = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) c.getString(i) else uri.lastPathSegment
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "Filtro"
    return LutNames.deriveDisplayName(leaf ?: "Filtro").take(40)
}

private fun uniqueName(base: String, taken: List<String>): String {
    var i = 2
    while (true) {
        val candidate = "$base $i"
        if (candidate.lowercase() !in taken) return candidate
        i++
    }
}
