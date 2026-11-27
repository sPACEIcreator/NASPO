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

private data class NaspoPlan(val id: String, val name: String, val price: String, val projectLimit: Int, val description: String)
private val plans = listOf(
    NaspoPlan("FREE", "Free", "$0", 3, "Basic offline AI"),
    NaspoPlan("REGULAR", "Regular", "$4.99/month", 3, "Online AI • standard limits"),
    NaspoPlan("ESSENTIAL", "Essential", "$9.99/month", 4, "Online AI • higher limits"),
    NaspoPlan("PREMIUM", "Premium", "$19.99/month", 8, "Online AI • highest limits")
)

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
    var mode by remember { mutableStateOf(prefs.getString("mode", "OFFLINE") ?: "OFFLINE") }
    var planId by remember { mutableStateOf(prefs.getString("plan", "FREE") ?: "FREE") }
    var projectCount by remember { mutableIntStateOf(prefs.getInt("projectCount", 0)) }
    var status by remember { mutableStateOf("Ready — choose a project folder before submitting.") }
    var showSettings by remember { mutableStateOf(false) }
    var showPlans by remember { mutableStateOf(false) }
    val folder = prefs.getString("folder", null)
    val currentPlan = plans.firstOrNull { it.id == planId } ?: plans.first()
    val isFree = currentPlan.id == "FREE"
    val effectiveMode = if (isFree) "OFFLINE" else mode
    val canCreateProject = projectCount < currentPlan.projectLimit

    MaterialTheme {
        Scaffold(topBar = { TopAppBar(title = { Text("NASPO • AI Project Studio") }, actions = {
            TextButton(onClick = { showPlans = !showPlans }) { Text("Plans") }
            TextButton(onClick = { showSettings = !showSettings }) { Text("Settings") }
        }) }) { pad ->
            Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (showPlans) {
                    Text("NASPO Plans", style = MaterialTheme.typography.headlineSmall)
                    Text("Choose a tier to preview its features and project limit. Purchases and subscriptions are not connected yet.")
                    plans.forEach { plan ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = if (plan.id == planId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(plan.name, style = MaterialTheme.typography.titleLarge)
                                    Text(plan.price, style = MaterialTheme.typography.titleMedium)
                                }
                                Text("${plan.projectLimit} projects maximum • ${plan.description}")
                                if (plan.id == planId) {
                                    Text("CURRENT PREVIEW", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                                } else {
                                    OutlinedButton(onClick = {
                                        planId = plan.id
                                        prefs.edit().putString("plan", plan.id).apply()
                                        if (plan.id == "FREE") mode = "OFFLINE"
                                        status = "${plan.name} selected for local testing. No payment was taken."
                                    }) { Text("Preview this plan") }
                                }
                            }
                        }
                    }
                    Text("TEST MODE: selecting a plan here does not charge money or create a real subscription.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Nova • Atlas • Sentinel • Pixel • Oracle", style = MaterialTheme.typography.titleMedium)
                    Text("Describe what you want built. NASPO plans, builds, reviews, tests what it can, repairs, and saves the project.")
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Current plan: ${currentPlan.name}", style = MaterialTheme.typography.titleMedium)
                                Text(currentPlan.price)
                            }
                            Text("Projects: $projectCount / ${currentPlan.projectLimit}")
                            LinearProgressIndicator(
                                progress = { (projectCount.toFloat() / currentPlan.projectLimit).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(if (canCreateProject) "${currentPlan.projectLimit - projectCount} project slots available" else "Project limit reached. Upgrade or remove a project to continue.")
                            Text(if (isFree) "Offline mode • Free plan" else "Online features unlocked in this plan preview")
                        }
                    }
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
                        Text("AI mode")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isFree) {
                                FilterChip(selected = true, onClick = { mode = "OFFLINE" }, label = { Text("OFFLINE") })
                            } else {
                                listOf("AUTO", "ONLINE", "OFFLINE").forEach { item ->
                                    FilterChip(selected = mode == item, onClick = { mode = item }, label = { Text(item) })
                                }
                            }
                        }
                        Button(onClick = {
                            prefs.edit().putString("backend", backend.trim()).putString("token", token.trim())
                                .putString("offlineUrl", offlineUrl.trim()).putString("mode", effectiveMode).apply()
                            status = "Settings saved."
                        }) { Text("Save settings") }
                    }
                    Button(
                        enabled = task.isNotBlank() && folder != null && canCreateProject,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            prefs.edit().putString("backend", backend.trim()).putString("token", token.trim())
                                .putString("offlineUrl", offlineUrl.trim()).putString("mode", effectiveMode).apply()
                            val data = workDataOf(
                                "task" to task.trim(), "backend" to backend.trim().trimEnd('/'),
                                "token" to token.trim(), "folder" to folder, "mode" to effectiveMode,
                                "offlineUrl" to offlineUrl.trim()
                            )
                            val request = OneTimeWorkRequestBuilder<NaspoWorker>()
                                .setInputData(data)
                                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                                .addTag("naspo-task")
                                .build()
                            WorkManager.getInstance(context).enqueue(request)
                            projectCount += 1
                            prefs.edit().putInt("projectCount", projectCount).apply()
                            status = "Task queued. A project slot was used. NASPO will notify you when the report is ready."
                            task = ""
                        }
                    ) { Text(if (canCreateProject) "Start NASPO task" else "Project limit reached") }
                    HorizontalDivider()
                    Text("Team status", style = MaterialTheme.typography.titleMedium)
                    listOf("Nova — coordinator and acceptance criteria", "Oracle — research and technical risks",
                        "Atlas — project builder and repair", "Sentinel — requirement and code review",
                        "Pixel — automated checks and honest test report").forEach { Text("• $it") }
                }
                HorizontalDivider()
                Text("Status", style = MaterialTheme.typography.titleMedium)
                Text(status)
                Text("Subscription test note: plan selection is a local preview only. Google Play Billing, real payments, renewals, cancellation, discounts, grade verification, and cloud entitlement checks are not implemented yet.", style = MaterialTheme.typography.bodySmall)
                Text("Background work uses Android WorkManager. Battery restrictions and network availability can affect when jobs run.")
                Text("Safety: review generated code before running or installing it.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
