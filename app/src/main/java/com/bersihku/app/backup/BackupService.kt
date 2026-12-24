package com.bersihku.app.backup

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.bersihku.app.MainActivity
import com.bersihku.app.R
import com.bersihku.app.backup.BackupManager.Phase
import com.bersihku.app.data.formatCount
import com.bersihku.app.data.formatSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Menjaga server backup tetap hidup saat layar HP mati, sampai laptop selesai menyalin. */
class BackupService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: LaptopServer? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    private val doneFiles = AtomicInteger()
    private val sentBytes = AtomicLong()

    /** Ukuran file yang sudah beres, dipakai untuk persen (file yang cuma dicocokkan juga dihitung). */
    private val doneBytes = AtomicLong()
    private val currentBytes = AtomicLong()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (server == null) {
            holdLocks()
            scope.launch { run() }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("WakelockTimeout")
    private fun holdLocks() {
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BersihKu:backup").apply { acquire() }
        @Suppress("DEPRECATION")
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "BersihKu:backup").apply { acquire() }
    }

    private suspend fun run() {
        val items = BackupManager.state.value.chosen
        val template = assets.open(LaptopScript.ASSET).use { String(it.readBytes()) }
        val token = BackupManager.token(this)
        val s = LaptopServer(
            items = items,
            log = BackupManager.log(this),
            token = token,
            phoneName = Build.MODEL ?: "HP",
            script = { hosts -> LaptopScript.build(template, hosts, token) },
            mayRecord = BackupManager.withLocation,
            listener = Events(),
        )
        server = s
        try {
            s.start(8765..8775)
        } catch (e: Exception) {
            BackupManager.update { it.copy(phase = Phase.SIAP, note = "Backup tidak bisa dimulai: ${e.message}") }
            stopSelf()
            return
        }
        BackupManager.update { it.copy(port = s.port) }

        var lastSent = 0L
        var smooth = 0.0
        var tick = 0
        while (scope.isActive) {
            delay(500)
            tick++
            val now = sentBytes.get()
            smooth = if (tick <= 2) (now - lastSent) * 2.0 else smooth * 0.85 + (now - lastSent) * 2.0 * 0.15
            lastSent = now
            val quiet = ((System.currentTimeMillis() - s.lastActivity) / 1000).toInt()
            BackupManager.update {
                it.copy(
                    addresses = if (tick % 6 == 0) LanAddress.list() else it.addresses,
                    doneFiles = doneFiles.get(),
                    doneBytes = doneBytes.get() + currentBytes.get(),
                    speed = smooth.toLong(),
                    quietSeconds = quiet,
                )
            }
            if (tick % 4 == 0) getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification())
            if (BackupManager.state.value.phase == Phase.SELESAI) {
                stopSelf()
                return
            }
            if (quiet > IDLE_LIMIT_SECONDS) {
                BackupManager.update { it.copy(note = "Backup dihentikan karena tidak ada kabar dari laptop selama 30 menit.") }
                stopSelf()
                return
            }
        }
    }

    private inner class Events : LaptopServer.Listener {
        override fun onCode(code: String) = BackupManager.update { it.copy(code = code) }

        override fun onLaptop(name: String) = BackupManager.update { it.copy(laptop = name) }

        override fun onPlan(files: Int, bytes: Long, already: Int) {
            doneFiles.set(0)
            doneBytes.set(0)
            currentBytes.set(0)
            BackupManager.update { it.copy(phase = Phase.MENGIRIM, planFiles = files, planBytes = bytes, already = already) }
        }

        override fun onFileStart(item: BackupItem) {
            currentBytes.set(0)
            BackupManager.update { it.copy(current = item.file.name) }
        }

        override fun onBytes(n: Long) {
            sentBytes.addAndGet(n)
            currentBytes.addAndGet(n)
        }

        override fun onFileSafe(item: BackupItem) {
            currentBytes.set(0)
            doneBytes.addAndGet(item.file.size)
            doneFiles.incrementAndGet()
        }

        override fun onFinished(failed: Int) =
            BackupManager.update { it.copy(phase = Phase.SELESAI, failed = failed, doneFiles = doneFiles.get()) }

        override fun hosts(): List<String> = LanAddress.list().map { "${it.ip}:${server?.port ?: 8765}" }
    }

    override fun onDestroy() {
        scope.cancel()
        server?.stop()
        server = null
        try {
            wake?.release()
            wifi?.release()
        } catch (_: RuntimeException) {
        }
        BackupManager.update { if (it.running) it.copy(phase = Phase.SIAP) else it }
        BackupManager.refreshSafe(this)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Backup ke laptop", NotificationManager.IMPORTANCE_LOW)
        )
        val st = BackupManager.state.value
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BackupService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif_backup)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Hentikan", stop).build())
        if (st.phase == Phase.MENGIRIM) {
            val percent = if (st.planBytes > 0) (st.doneBytes * 100 / st.planBytes).toInt().coerceIn(0, 100) else 0
            b.setContentTitle("Menyalin ke ${st.laptop ?: "laptop"}: $percent%")
            b.setContentText("${formatCount(st.doneFiles)} dari ${formatCount(st.planFiles)} file • ${formatSize(st.speed)}/detik")
            b.setProgress(100, percent, false)
        } else {
            b.setContentTitle("Backup foto & video")
            b.setContentText("Menunggu laptop…")
        }
        return b.build()
    }

    companion object {
        private const val CHANNEL = "backup"
        private const val NOTIF_ID = 41
        private const val ACTION_STOP = "stop"
        private const val IDLE_LIMIT_SECONDS = 30 * 60
    }
}
