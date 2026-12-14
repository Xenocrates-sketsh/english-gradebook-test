package com.teacher.englishgradebook

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class UpdateCheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val context = applicationContext
        return try {
            val info = fetchVersion()
            if (info == null) {
                Result.retry()
            } else {
                val versionCode = info.optLong("versionCode", 0L)
                val versionName = info.optString("versionName", "")
                val installedCode = try {
                    val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
                    PackageInfoCompat.getLongVersionCode(pkg)
                } catch (e: Exception) {
                    0L
                }
                if (versionCode > installedCode) {
                    val prefs = context.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                    val alreadyNotified = prefs.getLong(MainActivity.KEY_LAST_NOTIFIED, 0L)
                    if (alreadyNotified < versionCode && !MainActivity.isVisible) {
                        prefs.edit().putLong(MainActivity.KEY_LAST_NOTIFIED, versionCode).apply()
                        notifyUpdate(context, versionCode, versionName, readNotes(info))
                    }
                }
                Result.success()
            }
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun readNotes(info: JSONObject): String {
        val value = info.opt("notes") ?: return ""
        return if (value is JSONArray) {
            (0 until value.length()).mapNotNull { index ->
                value.optString(index, "").takeIf { it.isNotBlank() }
            }.joinToString("\n")
        } else {
            value.toString()
        }
    }

    private fun fetchVersion(): JSONObject? {
        val conn = URL(
            "https://gradebook-sync.ayoubsadok-gradebook.workers.dev/version?t=" + System.currentTimeMillis()
        ).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("User-Agent", "EnglishGradebook")
        return try {
            if (conn.responseCode !in 200..299) {
                null
            } else {
                JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun notifyUpdate(context: Context, versionCode: Long, versionName: String, notes: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                MainActivity.CHANNEL_ID,
                "App updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Tells you when a new version of English Gradebook is available"
            }
            manager.createNotificationChannel(channel)
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            versionCode.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val label = if (versionName.isNotBlank()) versionName else versionCode.toString()
        val detail = notes.split("\n").firstOrNull { it.isNotBlank() } ?: "Your data stays safe."
        val notification = NotificationCompat.Builder(context, MainActivity.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_update)
            .setContentTitle("English Gradebook update available")
            .setContentText("Version $label is ready. $detail")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Version $label is ready. $detail"))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        try {
            manager.notify(2001, notification)
        } catch (e: SecurityException) {
        }
    }
}
