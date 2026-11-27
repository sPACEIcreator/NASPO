package com.naspo.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class NaspoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES).writeTimeout(2, TimeUnit.MINUTES).build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val task = inputData.getString("task") ?: return@withContext Result.failure()
        val base = inputData.getString("backend") ?: return@withContext Result.failure()
        val folderUri = inputData.getString("folder") ?: return@withContext Result.failure()
        val token = inputData.getString("token").orEmpty()
        val mode = inputData.getString("mode") ?: "AUTO"
        val offlineUrl = inputData.getString("offlineUrl").orEmpty()
        try {
            showNotification("NASPO is working", "Nova is coordinating the agents.")
            val payload = JSONObject().put("prompt", task).put("mode", mode).put("offlineBaseUrl", offlineUrl)
            val request = Request.Builder().url("$base/api/tasks")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }.build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("Backend returned HTTP ${response.code}: ${response.body?.string()?.take(500)}")
                val result = JSONObject(response.body?.string() ?: error("Empty backend response"))
                val projectName = result.optString("projectName", "NASPO-Project")
                val files = result.optJSONArray("files") ?: error("No project files returned")
                val root = DocumentFile.fromTreeUri(applicationContext, Uri.parse(folderUri)) ?: error("Cannot open selected folder")
                val safeName = projectName.replace(Regex("[^A-Za-z0-9._-]"), "-").take(60).ifBlank { "NASPO-Project" }
                val projectDir = root.findFile(safeName) ?: root.createDirectory(safeName) ?: error("Cannot create project folder")
                var saved = 0
                for (i in 0 until files.length()) {
                    val item = files.getJSONObject(i)
                    val path = item.getString("path")
                    require(!path.startsWith("/") && path.split("/").none { it == ".." }) { "Unsafe file path" }
                    var parent = projectDir
                    val parts = path.split("/")
                    for (part in parts.dropLast(1)) parent = parent.findFile(part) ?: parent.createDirectory(part) ?: error("Cannot create directory")
                    val name = parts.last()
                    parent.findFile(name)?.delete()
                    val file = parent.createFile("application/octet-stream", name) ?: error("Cannot create $name")
                    applicationContext.contentResolver.openOutputStream(file.uri)?.use { it.write(item.getString("content").toByteArray(Charsets.UTF_8)) }
                        ?: error("Cannot write $name")
                    saved++
                }
                showNotification("NASPO finished", "$saved files saved to $safeName. Open NASPO_REPORT.md for results.")
                Result.success()
            }
        } catch (e: Exception) {
            showNotification("NASPO needs attention", e.message ?: "Task failed.")
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    private fun showNotification(title: String, message: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("naspo", "NASPO tasks", NotificationManager.IMPORTANCE_DEFAULT))
        val notification = NotificationCompat.Builder(applicationContext, "naspo")
            .setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle(title).setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message)).setOngoing(false).build()
        manager.notify(1001, notification)
    }
}
