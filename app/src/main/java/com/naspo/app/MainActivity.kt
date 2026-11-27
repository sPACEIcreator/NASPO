package com.naspo.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.work.*
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            getSharedPreferences("naspo", MODE_PRIVATE).edit().putString("folder", uri.toString()).apply()
        }
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { NaspoApp(onChooseFolder = { folderPicker.launch(null) }) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NaspoApp(onChooseFolder: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("naspo", 0) }
    var task by remember { mutableStateOf("") }
    var backend by remember { mutableStateOf(prefs.getString("backend", "https://YOUR-BACKEND.example") ?: "") }
    var token by remember { mutableStateOf(prefs.getString("token", "") ?: "") }
    var offlineUrl by remember { mutableStateOf(prefs.getString("offlineUrl", "http://127.0.0.1:8080/v1") ?: "") }
    var mode by remember { mutableStateOf(prefs.getString("mode", "AUTO") ?: "AUTO") }
    var status by remember { mutableStateOf("Ready — choose a project folder before submitting.") }
    var showSettings by remember { mutableStateOf(false) }
    val folder = prefs.getString("folder", null)

    MaterialTheme {
        Scaffold(topBar = { TopAppBar(title = { Text("NASPO  •  AI Project Studio") }, actions = {
            TextButton(onClick = { showSettings = !showSettings }) { Text("Settings") }
        }) }) { pad ->
            Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Nova • Atlas • Sentinel • Pixel • Oracle", style = MaterialTheme.typography.titleMedium)
                Text("Describe what you want built. NASPO plans, builds, reviews, tests what it can, repairs, and saves the project.")
                OutlinedTextField(task, { task = it }, label = { Text("What should NASPO build?") }, modifier = Modifier.fillMaxWidth(), minLines = 5)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onChooseFolder) { Text("Choose project folder") }
                    Text(if (folder == null) "No folder selected" else "Folder selected")
                }
                if (showSettings) {
                    HorizontalDivider()
                    Text("Connection settings", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(backend, { backend = it }, label = { Text("Backend HTTPS URL") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(token, { token = it }, label = { Text("Device access token") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(offlineUrl, { offlineUrl = it }, label = { Text("Local AI endpoint (OpenAI-compatible)") }, modifier = Modifier.fillMaxWidth())
                    Text("Mode")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("AUTO", "ONLINE", "OFFLINE").forEach { item ->
                            FilterChip(selected = mode == item, onClick = { mode = item }, label = { Text(item) })
                        }
                    }
                    Button(onClick = {
                        prefs.edit().putString("backend", backend.trim()).putString("token", token.trim())
                            .putString("offlineUrl", offlineUrl.trim()).putString("mode", mode).apply()
                        status = "Settings saved."
                    }) { Text("Save settings") }
                }
                Button(
                    enabled = task.isNotBlank() && folder != null,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        prefs.edit().putString("backend", backend.trim()).putString("token", token.trim())
                            .putString("offlineUrl", offlineUrl.trim()).putString("mode", mode).apply()
                        val data = workDataOf(
                            "task" to task.trim(), "backend" to backend.trim().trimEnd('/'),
                            "token" to token.trim(), "folder" to folder, "mode" to mode,
                            "offlineUrl" to offlineUrl.trim()
                        )
                        val request = OneTimeWorkRequestBuilder<NaspoWorker>()
                            .setInputData(data)
                            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                            .addTag("naspo-task")
                            .build()
                        WorkManager.getInstance(context).enqueue(request)
                        status = "Task queued. NASPO will notify you when the report is ready."
                        task = ""
                    }
                ) { Text("Start NASPO task") }
                HorizontalDivider()
                Text("Team status", style = MaterialTheme.typography.titleMedium)
                listOf("Nova — coordinator and acceptance criteria", "Oracle — research and technical risks",
                    "Atlas — project builder and repair", "Sentinel — requirement and code review",
                    "Pixel — automated checks and honest test report").forEach { Text("• $it") }
                HorizontalDivider()
                Text("Status", style = MaterialTheme.typography.titleMedium)
                Text(status)
                Text("Background work uses Android WorkManager. Battery restrictions and network availability can affect when jobs run.")
                Text("Safety: review generated code before running or installing it.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
