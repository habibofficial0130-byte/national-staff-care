package com.example.nationalstaffcare

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val versionCode: Long = 0L,
    val versionName: String = "",
    val apkUrl: String = "",
    val releaseNotes: String = "",
    val forceUpdate: Boolean = false
)

fun getInstalledVersion(context: Context): Pair<Long, String> {
    return try {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        PackageInfoCompat.getLongVersionCode(info) to (info.versionName ?: "1.0")
    } catch (_: Exception) {
        1L to "1.0"
    }
}

private fun canInstallPackages(context: Context): Boolean =
    Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

private fun openInstallPermissionSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= 26) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:${context.packageName}".toUri()
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

private suspend fun downloadApk(
    context: Context,
    apkUrl: String,
    onProgress: (Float?) -> Unit
): Result<File> = withContext(Dispatchers.IO) {
    try {
        var currentUrl = apkUrl.trim()
        var conn: HttpURLConnection? = null
        var redirects = 0
        while (redirects < 5) {
            val url = URL(currentUrl)
            val candidate = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                requestMethod = "GET"
            }
            val code = candidate.responseCode
            if (code in 300..399) {
                val location = candidate.getHeaderField("Location")
                candidate.disconnect()
                if (location.isNullOrBlank()) {
                    return@withContext Result.failure(IllegalStateException("Empty redirect location"))
                }
                currentUrl = URL(url, location).toString()
                redirects++
            } else {
                conn = candidate
                break
            }
        }

        val activeConn = conn ?: return@withContext Result.failure(
            IllegalStateException("Too many redirects")
        )
        try {
            if (activeConn.responseCode !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("Server returned HTTP ${activeConn.responseCode}")
                )
            }
            val total = activeConn.contentLengthLong
            val updatesDir = File(context.filesDir, "updates").apply { mkdirs() }
            val outFile = File(updatesDir, "NationalStaffCare-update.apk")
            if (outFile.exists()) outFile.delete()

            activeConn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val progress = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                        withContext(Dispatchers.Main) { onProgress(progress) }
                    }
                    output.flush()
                }
            }

            if (outFile.length() < 4) {
                outFile.delete()
                return@withContext Result.failure(IllegalStateException("Downloaded file is empty"))
            }
            val header = ByteArray(2)
            outFile.inputStream().use { it.read(header) }
            if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
                outFile.delete()
                return@withContext Result.failure(
                    IllegalStateException("URL did not return a valid APK file. Use a direct APK download link.")
                )
            }
            Result.success(outFile)
        } finally {
            activeConn.disconnect()
        }
    } catch (e: Exception) {
        Result.failure(e)
    }
}

private fun installApk(context: Context, apkFile: File) {
    val uri: Uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        apkFile
    )
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}

@Composable
fun AppUpdateChecker() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val db = remember { FirebaseFirestore.getInstance() }
    val (installedCode, installedName) = remember { getInstalledVersion(context) }

    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var dismissed by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var waitingForPermission by remember { mutableStateOf(false) }

    fun startDownloadAndInstall(info: AppUpdateInfo) {
        if (!canInstallPackages(context)) {
            waitingForPermission = true
            error = "Allow \"Install unknown apps\" for National StaffCare, then return to the app."
            openInstallPermissionSettings(context)
            return
        }
        error = null
        downloading = true
        progress = null
        scope.launch {
            val result = downloadApk(context, info.apkUrl) { p -> progress = p }
            downloading = false
            result.onSuccess { file ->
                installApk(context, file)
            }.onFailure { e ->
                error = "Update failed: ${e.message}"
            }
        }
    }

    DisposableEffect(lifecycleOwner, availableUpdate, waitingForPermission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && waitingForPermission) {
                waitingForPermission = false
                val info = availableUpdate
                if (info != null && canInstallPackages(context)) {
                    startDownloadAndInstall(info)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        db.collection("appConfig").document("update").get()
            .addOnSuccessListener { doc ->
                if (!doc.exists()) return@addOnSuccessListener
                val remoteCode = doc.getLong("versionCode") ?: 0L
                val remoteName = doc.getString("versionName") ?: ""
                val apkUrl = doc.getString("apkUrl") ?: ""
                val notes = doc.getString("releaseNotes") ?: ""
                val force = doc.getBoolean("forceUpdate") ?: false
                if (remoteCode > installedCode && apkUrl.isNotBlank()) {
                    availableUpdate = AppUpdateInfo(
                        versionCode = remoteCode,
                        versionName = remoteName.ifBlank { remoteCode.toString() },
                        apkUrl = apkUrl,
                        releaseNotes = notes,
                        forceUpdate = force
                    )
                }
            }
    }

    val info = availableUpdate
    if (info != null && (!dismissed || info.forceUpdate)) {
        AlertDialog(
            onDismissRequest = {
                if (!info.forceUpdate && !downloading) dismissed = true
            },
            title = { Text("Update Available (v${info.versionName})") },
            text = {
                Column {
                    Text("Installed: v$installedName (code $installedCode)")
                    Text("New version: v${info.versionName} (code ${info.versionCode})")
                    if (info.releaseNotes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(info.releaseNotes)
                    }
                    if (downloading) {
                        Spacer(Modifier.height(12.dp))
                        val p = progress
                        if (p != null) {
                            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(4.dp))
                            Text("Downloading... ${(p * 100).toInt()}%")
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(4.dp))
                            Text("Downloading update...")
                        }
                    }
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(error!!, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { startDownloadAndInstall(info) },
                    enabled = !downloading
                ) {
                    Text(if (downloading) "Downloading..." else "Update Now")
                }
            },
            dismissButton = {
                if (!info.forceUpdate && !downloading) {
                    TextButton(onClick = { dismissed = true }) {
                        Text("Later")
                    }
                }
            }
        )
    }
}

@Composable
fun AppUpdateAdminScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    val (installedCode, installedName) = remember { getInstalledVersion(context) }

    var versionCodeText by remember { mutableStateOf((installedCode + 1).toString()) }
    var versionName by remember { mutableStateOf("") }
    var apkUrl by remember { mutableStateOf("") }
    var releaseNotes by remember { mutableStateOf("") }
    var forceUpdate by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        db.collection("appConfig").document("update").get()
            .addOnSuccessListener { doc ->
                if (doc.exists()) {
                    versionCodeText = (doc.getLong("versionCode") ?: installedCode).toString()
                    versionName = doc.getString("versionName") ?: ""
                    apkUrl = doc.getString("apkUrl") ?: ""
                    releaseNotes = doc.getString("releaseNotes") ?: ""
                    forceUpdate = doc.getBoolean("forceUpdate") ?: false
                }
                loading = false
            }
            .addOnFailureListener {
                status = "Error: ${it.message}"
                loading = false
            }
    }

    fun saveUpdateConfig() {
        val code = versionCodeText.trim().toLongOrNull()
        if (code == null || code <= 0L) {
            status = "Enter a valid numeric Version Code."
            return
        }
        if (versionName.isBlank() || apkUrl.isBlank()) {
            status = "Version Name and direct APK URL are required."
            return
        }
        loading = true
        val data = hashMapOf<String, Any>(
            "versionCode" to code,
            "versionName" to versionName.trim(),
            "apkUrl" to apkUrl.trim(),
            "releaseNotes" to releaseNotes.trim(),
            "forceUpdate" to forceUpdate,
            "updatedAt" to System.currentTimeMillis()
        )
        db.collection("appConfig").document("update").set(data)
            .addOnSuccessListener {
                loading = false
                status = "Update config saved. Staff apps with versionCode < $code will auto-prompt to update."
            }
            .addOnFailureListener {
                loading = false
                status = "Error: ${it.message}"
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("App Update Settings", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(4.dp))
        Text("Installed on this device: v$installedName (code $installedCode)")
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = versionCodeText,
            onValueChange = { versionCodeText = it },
            label = { Text("Latest Version Code (e.g. ${installedCode + 1})") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = versionName,
            onValueChange = { versionName = it },
            label = { Text("Latest Version Name (e.g. 1.1)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = apkUrl,
            onValueChange = { apkUrl = it },
            label = { Text("Direct APK Download URL (HTTPS)") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = releaseNotes,
            onValueChange = { releaseNotes = it },
            label = { Text("Release Notes (optional)") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Force update (hide Later button)")
            Switch(checked = forceUpdate, onCheckedChange = { forceUpdate = it })
        }

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { saveUpdateConfig() },
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Publish Update") }

        if (loading) {
            Spacer(Modifier.height(8.dp))
            CircularProgressIndicator()
        }
        if (status.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(status)
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}
