/* CrowNest's self-update, ported from keel-chat's Updater (APP-DESIGN.md "Android apps self-update"; no Google Play).
 * When CrowNest comes to the front it checks UPDATE_HOST/android/latest.json and downloads a newer APK from that host
 * only. It installs once CrowNest has been in the background for INSTALL_DELAY, so it never restarts under Ari's thumb
 * (Firefox restores the tabs on the next start). Only our own package at a higher versionCode is ever installed, and
 * Android itself refuses an APK not signed with the same key (the key stays on the Keel box). */
package com.arizerner.crownest

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Updater {
    const val UPDATE_HOST = "https://download.arizerner.com/crownest"
    private const val LATEST = "$UPDATE_HOST/android/latest.json"
    private const val CHECK_EVERY = 30 * 60 * 1000L
    private const val INSTALL_DELAY = 2 * 60 * 1000L
    @Volatile private var ready: File? = null
    @Volatile private var lastCheck = 0L
    private val main = Handler(Looper.getMainLooper())
    private var pendingInstall: Runnable? = null

    /** Called once from the main process's Application.onCreate. */
    fun attach(app: Application) {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                pendingInstall?.let { main.removeCallbacks(it) }; pendingInstall = null
                check(app)
            }
            override fun onStop(owner: LifecycleOwner) {
                if (ready == null) return
                val r = Runnable { installIfReady(app) }
                pendingInstall = r
                main.postDelayed(r, INSTALL_DELAY)
            }
        })
    }

    private fun installed(c: Context): Long =
        if (Build.VERSION.SDK_INT >= 28) c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode
        else @Suppress("DEPRECATION") c.packageManager.getPackageInfo(c.packageName, 0).versionCode.toLong()

    private fun check(c: Context) {
        val now = System.currentTimeMillis()
        if (ready != null || now - lastCheck < CHECK_EVERY) return
        lastCheck = now
        Thread {
            try {
                val j = JSONObject(URL(LATEST).readText())
                if (j.getLong("versionCode") <= installed(c)) return@Thread
                val url = j.getString("url")
                if (!url.startsWith("$UPDATE_HOST/")) return@Thread   // our own host only
                val f = File(c.cacheDir, "crownest-update.apk")
                (URL(url).openConnection() as HttpURLConnection).run {
                    connectTimeout = 20000; readTimeout = 60000
                    inputStream.use { i -> f.outputStream().use { i.copyTo(it) } }
                }
                val info = c.packageManager.getPackageArchiveInfo(f.path, 0)
                val code = if (Build.VERSION.SDK_INT >= 28) info?.longVersionCode ?: 0
                           else @Suppress("DEPRECATION") (info?.versionCode ?: 0).toLong()
                if (info?.packageName != c.packageName || code <= installed(c)) { f.delete(); return@Thread }
                ready = f
            } catch (_: Exception) { }
        }.start()
    }

    private fun note(c: Context, text: String, target: Intent) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel("crownest-updates") == null)
            nm.createNotificationChannel(NotificationChannel("crownest-updates", "CrowNest updates", NotificationManager.IMPORTANCE_DEFAULT))
        val pi = PendingIntent.getActivity(c, 7101, target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, "crownest-updates").setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("CrowNest update").setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(c).notify(7101, n) } catch (_: SecurityException) { }
    }

    private fun installIfReady(c: Context) {
        pendingInstall = null
        val f = ready ?: return
        if (!c.packageManager.canRequestPackageInstalls()) {
            note(c, "A new version is ready. Tap, then turn on \"Allow from this source\" so CrowNest can update itself.",
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")))
            return
        }
        ready = null
        Thread {
            try {
                val pi = c.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    s.openWrite("crownest.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    val cb = PendingIntent.getBroadcast(c, id, Intent(c, Result::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                    s.commit(cb.intentSender)
                }
            } catch (_: Exception) { }
        }.start()
    }

    /** The first update needs Ari's OK on Android's confirm screen; a failure says why. */
    class Result : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                val confirm = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                              else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { c.startActivity(it) }
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                note(c, "Update didn't install: ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"}",
                    c.packageManager.getLaunchIntentForPackage(c.packageName) ?: Intent())
            }
        }
    }
}
