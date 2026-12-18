package com.ggtech.pgps4

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock as locked
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keep the game session transitions and all save file reads/writes on one process-wide gate. */
internal object SaveTransferGate {
    private val gate = ReentrantLock()
    private val cleanup = Executors.newSingleThreadExecutor()
    fun <T> withLock(block: () -> T): T = gate.locked(block)
    fun releasePreview(store: SaveZipStore, preview: SaveZipStore.Preview) {
        cleanup.execute { withLock { runCatching { store.cancel(preview) } } }
    }
}

@Composable
internal fun SaveDataCard(filesDir: File, gameActive: () -> Boolean) {
    val context = LocalContext.current.applicationContext
    val store = remember(filesDir) { SaveZipStore(filesDir) }
    val scope = rememberCoroutineScope()
    val readCurrentGameActive by rememberUpdatedState(gameActive)
    var preview by remember { mutableStateOf<SaveZipStore.Preview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val shown = remember(store) { AtomicReference<SaveZipStore.Preview?>() }
    DisposableEffect(store) {
        onDispose { shown.getAndSet(null)?.let { SaveTransferGate.releasePreview(store, it) } }
    }

    suspend fun release(pending: SaveZipStore.Preview) =
        withContext(NonCancellable + Dispatchers.IO) {
            SaveTransferGate.withLock { runCatching { store.cancel(pending) } }
        }

    suspend fun <T> whenIdle(action: () -> T): T = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        SaveTransferGate.withLock {
            job.ensureActive()
            if (readCurrentGameActive()) throw IOException("Close the game before managing saves.")
            action()
        }
    }

    fun runTask(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                status = failure.message ?: "Save transfer failed."
            } finally {
                busy = false
            }
        }
    }

    val importZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask {
            var unclaimed: SaveZipStore.Preview? = null
            try {
                val ready = whenIdle {
                    store.recover()
                    (context.contentResolver.openInputStream(uri)?.use(store::inspect)
                        ?: throw IOException("Could not open the selected ZIP."))
                        .also { unclaimed = it }
                }
                shown.set(ready)
                preview = ready
                unclaimed = null
            } finally {
                unclaimed?.let { release(it) }
            }
        }
    }
    val exportZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) runTask {
            val count = whenIdle {
                val temporary = File.createTempFile("gg4-export-", ".zip", context.cacheDir)
                try {
                    val exported = temporary.outputStream().use(store::export)
                    val output = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("Could not open the selected destination.")
                    output.use { dest -> temporary.inputStream().use { source -> source.copyTo(dest) } }
                    exported
                } finally {
                    temporary.delete()
                }
            }
            status = "Exported $count save slot(s)."
        }
    }

    val active = gameActive()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Save Data", style = MaterialTheme.typography.titleMedium)
            Text(
                "Import or export decrypted PS4 saves. Single-game, single-profile exports use Bachata S4 format.",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && !active && preview == null,
                    onClick = { importZip.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }) {
                    Text("Import ZIP")
                }
                OutlinedButton(enabled = !busy && !active && preview == null,
                    onClick = { exportZip.launch("GG4-saves.zip") }) {
                    Text("Export ZIP")
                }
            }
            when {
                busy -> Text("Working…", style = MaterialTheme.typography.bodySmall)
                active -> Text("Close the game to manage saves.", style = MaterialTheme.typography.bodySmall)
                status != null -> Text(status!!, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    preview?.let { pending ->
        fun cancelPreview() {
            if (!busy) {
                shown.compareAndSet(pending, null)
                preview = null
                runTask { release(pending) }
            }
        }
        AlertDialog(
            onDismissRequest = ::cancelPreview,
            title = { Text("Review save import") },
            text = {
                val replacements = pending.slots.count { it.replaces }
                val examples = pending.slots.take(8).joinToString("\n") {
                    "${it.title} / ${it.name} (profile ${it.profile})" + if (it.replaces) " · replace" else ""
                }
                Text("${pending.slots.size} slot(s), $replacements will replace existing data.\n\n$examples" +
                    if (pending.slots.size > 8) "\n…" else "")
            },
            confirmButton = {
                TextButton(enabled = !busy && !active, onClick = {
                    shown.compareAndSet(pending, null)
                    preview = null
                    runTask {
                        try {
                            val count = whenIdle { store.restore(pending) }
                            status = "Imported $count save slot(s)."
                        } finally {
                            release(pending)
                        }
                    }
                }) { Text("Import saves") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = ::cancelPreview) { Text("Cancel") } }
        )
    }
}
