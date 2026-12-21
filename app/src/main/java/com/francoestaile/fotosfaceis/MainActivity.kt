package com.francoestaile.fotosfaceis

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.francoestaile.fotosfaceis.ui.AppRoot
import com.francoestaile.fotosfaceis.ui.theme.FotosFaceisTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Única Activity do app (`singleTask`). Além da UI, recebe vídeos compartilhados de outros apps
 * (ACTION_SEND / ACTION_SEND_MULTIPLE de vídeos) e os entrega ao [AppRoot] pela fila [sharedUris].
 */
class MainActivity : ComponentActivity() {

    private val _sharedUris = MutableStateFlow<List<Uri>>(emptyList())
    val sharedUris: StateFlow<List<Uri>> = _sharedUris.asStateFlow()

    private val _sharedCubeUris = MutableStateFlow<List<Uri>>(emptyList())
    val sharedCubeUris: StateFlow<List<Uri>> = _sharedCubeUris.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
        setContent {
            FotosFaceisTheme {
                AppRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    /** Marca os vídeos compartilhados como consumidos (a importação já foi iniciada). */
    fun consumeSharedUris() {
        _sharedUris.value = emptyList()
    }

    fun consumeSharedCubeUris() {
        _sharedCubeUris.value = emptyList()
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        val uris = runCatching { extractStreams(intent) }.getOrDefault(emptyList())

        val cubes = uris.filter { uri ->
            val leaf = runCatching {
                val cursor = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                cursor?.use { c ->
                    val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (i >= 0 && c.moveToFirst()) c.getString(i) else uri.lastPathSegment
                } ?: uri.lastPathSegment
            }.getOrNull().orEmpty()
            leaf.endsWith(".cube", ignoreCase = true)
        }
        if (cubes.isNotEmpty()) {
            _sharedCubeUris.value = cubes
            return
        }

        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) {
            if (intent.data != null && intent.data.toString().endsWith(".cube", ignoreCase = true)) {
                _sharedCubeUris.value = listOf(intent.data!!)
            }
            return
        }
        val videos = uris.filter { isVideo(it) }
        if (videos.isNotEmpty()) _sharedUris.value = videos
    }

    @Suppress("DEPRECATION")
    private fun extractStreams(intent: Intent): List<Uri> {
        val result = LinkedHashSet<Uri>()
        val type = intent.type
        if (!type.isNullOrBlank() && !type.startsWith("video/") && type != "*/*") return emptyList()
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            val list: List<Uri>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            list?.filterNotNull()?.let { result.addAll(it) }
        } else {
            val one: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            one?.let { result.add(it) }
        }
        // Alguns apps enviam o stream apenas no clipData.
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { result.add(it) }
            }
        }
        return result.toList()
    }

    private fun isVideo(uri: Uri): Boolean {
        val mime = runCatching { contentResolver.getType(uri) }.getOrNull()
        // Sem MIME declarado, deixa o importador validar (pode ser um arquivo temporário de vídeo).
        return mime == null || mime.startsWith("video/")
    }
}
