package com.teacher.englishgradebook

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingSave: Triple<String, String, String>? = null

    companion object {
        private const val REQUEST_WRITE_STORAGE = 1001
        const val CHANNEL_ID = "updates"
        const val PREFS = "egb_prefs"
        const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
        const val KEY_LAST_NOTIFIED = "last_notified_version"

        @Volatile
        var isVisible = false
    }

    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = if (result.resultCode == RESULT_OK) {
            result.data?.data?.let { arrayOf(it) }
        } else {
            null
        }
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        createNotificationChannel()
        scheduleUpdateChecks()

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.allowFileAccessFromFileURLs = true
            settings.allowUniversalAccessFromFileURLs = true

            addJavascriptInterface(AndroidBridge(this@MainActivity, this), "AndroidBridge")

            webViewClient = WebViewClient()
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = filePathCallback
                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    filePickerLauncher.launch(intent)
                    return true
                }
            }
            loadUrl("file:///android_asset/index.html")
        }

        setContentView(webView)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    override fun onStart() {
        super.onStart()
        isVisible = true
    }

    override fun onStop() {
        isVisible = false
        super.onStop()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "App updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Tells you when a new version of English Gradebook is available"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun scheduleUpdateChecks() {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                "egb-update-check",
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
            val immediate = OneTimeWorkRequestBuilder<UpdateCheckWorker>()
                .setConstraints(constraints)
                .setInitialDelay(5, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(this).enqueueUniqueWork(
                "egb-update-check-now",
                ExistingWorkPolicy.REPLACE,
                immediate
            )
        } catch (e: Exception) {
        }
    }

    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false)) return
        prefs.edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
        runOnUiThread {
            try {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } catch (e: Exception) {
            }
        }
    }

    fun getInstalledVersionCode(): Long {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            PackageInfoCompat.getLongVersionCode(info)
        } catch (e: Exception) {
            0L
        }
    }

    fun savePreUpdateBackup(json: String) {
        try {
            val parsed = org.json.JSONObject(json)
            val state = parsed.optJSONObject("state")
            if (state?.optJSONArray("students") == null) return
            val dir = File(filesDir, "backups")
            if (!dir.exists()) dir.mkdirs()
            File(dir, "latest.json").writeText(json)
            File(dir, "pre-update-${getInstalledVersionCode()}.json").writeText(json)
            val old = dir.listFiles { file -> file.isFile && file.name.startsWith("pre-update-") }
                ?.sortedByDescending { it.lastModified() }
                ?: emptyList()
            old.drop(5).forEach { it.delete() }
        } catch (e: Exception) {
        }
    }

    fun readPreUpdateBackup(): String {
        return try {
            val file = File(filesDir, "backups/latest.json")
            if (file.exists()) file.readText() else ""
        } catch (e: Exception) {
            ""
        }
    }

    private fun hasStoragePermission(): Boolean =
        checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun requestSaveFile(filename: String, mimeType: String, base64Data: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || hasStoragePermission()) {
            saveFileToDownloads(filename, mimeType, base64Data)
        } else {
            pendingSave = Triple(filename, mimeType, base64Data)
            runOnUiThread {
                requestPermissions(
                    arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    REQUEST_WRITE_STORAGE
                )
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_WRITE_STORAGE) {
            val pending = pendingSave
            pendingSave = null
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED && pending != null) {
                saveFileToDownloads(pending.first, pending.second, pending.third)
            } else {
                Toast.makeText(this, "Storage permission denied - cannot save file", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun saveFileToDownloads(filename: String, mimeType: String, base64Data: String) {
        try {
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, filename)).use { it.write(bytes) }
            }
            runOnUiThread {
                Toast.makeText(this, "Saved to Downloads: $filename", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun beginUpdate(url: String, fileName: String, expectedSha256: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Allow installs from this app, then tap Update again", Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                } catch (e2: Exception) {
                    Toast.makeText(this, "Open Settings > Apps > Special access > Install unknown apps", Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        Toast.makeText(this, "Downloading update...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val dir = File(cacheDir, "updates")
                if (!dir.exists()) dir.mkdirs()
                val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "EnglishGradebook-update.apk" }
                val outFile = File(dir, safeName)
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 20000
                conn.readTimeout = 120000
                conn.setRequestProperty("User-Agent", "EnglishGradebook")
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                var lastPercent = -1
                var lastReportedBytes = 0L
                val totalLength = conn.contentLengthLong
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            total += read
                            if (totalLength > 0) {
                                val percent = (total * 100 / totalLength).toInt()
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    postUpdateProgress(percent)
                                }
                            } else if (total - lastReportedBytes > 2 * 1024 * 1024) {
                                lastReportedBytes = total
                                postUpdateStatus("Downloading... ${total / (1024 * 1024)} MB")
                            }
                        }
                    }
                }
                conn.disconnect()
                if (outFile.length() < 1000000L) throw IllegalStateException("Downloaded file is too small")
                if (expectedSha256.isNotBlank()) {
                    postUpdateStatus("Verifying update file...")
                    val actual = digest.digest().joinToString("") { b -> "%02x".format(b.toInt() and 0xff) }
                    if (!actual.equals(expectedSha256.trim(), true)) {
                        outFile.delete()
                        throw IllegalStateException("Update file failed verification")
                    }
                }
                postUpdateStatus("File verified. Opening installer...")
                runOnUiThread {
                    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", outFile)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                }
            } catch (e: Exception) {
                postUpdateFailed(e.message ?: "Update failed")
            }
        }.start()
    }

    private fun postUpdateProgress(percent: Int) {
        runOnUiThread {
            try {
                webView.evaluateJavascript("window.__updateProgress && window.__updateProgress($percent)", null)
            } catch (e: Exception) {
            }
        }
    }

    private fun postUpdateStatus(message: String) {
        runOnUiThread {
            try {
                val safe = org.json.JSONObject.quote(message)
                webView.evaluateJavascript("window.__updateStatus && window.__updateStatus($safe)", null)
            } catch (e: Exception) {
            }
        }
    }

    private fun postUpdateFailed(message: String) {
        runOnUiThread {
            try {
                val safe = org.json.JSONObject.quote(message)
                webView.evaluateJavascript("window.__updateFailed && window.__updateFailed($safe)", null)
            } catch (e: Exception) {
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    class AndroidBridge(private val activity: MainActivity, private val webView: WebView) {

        @JavascriptInterface
        fun deriveKey(input: String): String {
            return try {
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                digest.digest(input.toByteArray(Charsets.UTF_8))
                    .joinToString("") { b -> "%02x".format(b.toInt() and 0xff) }
            } catch (e: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun installUpdate(url: String, fileName: String, expectedSha256: String) {
            activity.runOnUiThread { activity.beginUpdate(url, fileName, expectedSha256) }
        }

        @JavascriptInterface
        fun savePreUpdateBackup(json: String) {
            activity.savePreUpdateBackup(json)
        }

        @JavascriptInterface
        fun readPreUpdateBackup(): String = activity.readPreUpdateBackup()

        @JavascriptInterface
        fun getInstalledVersionCode(): Long = activity.getInstalledVersionCode()

        @JavascriptInterface
        fun getAppConfig(): String {
            return try {
                org.json.JSONObject()
                    .put("syncUrl", BuildConfig.SYNC_URL)
                    .put("versionCode", BuildConfig.APP_VERSION_CODE)
                    .put("versionName", BuildConfig.APP_VERSION_NAME)
                    .put("channel", BuildConfig.CHANNEL)
                    .toString()
            } catch (e: Exception) {
                "{}"
            }
        }

        @JavascriptInterface
        fun requestNotificationPermission() {
            activity.requestNotificationPermission()
        }

        @JavascriptInterface
        fun saveBase64File(filename: String, mimeType: String, base64Data: String) {
            activity.requestSaveFile(filename, mimeType, base64Data)
        }

        @JavascriptInterface
        fun printPage() {
            activity.runOnUiThread {
                val printManager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                val adapter = webView.createPrintDocumentAdapter("EnglishGradebook")
                printManager?.print("EnglishGradebook", adapter, PrintAttributes.Builder().build())
            }
        }
    }
}
