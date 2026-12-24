package com.bersihku.app.backup

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.bersihku.app.data.FileType
import com.bersihku.app.data.ScannedFile
import com.bersihku.app.data.Storage
import com.bersihku.app.data.Trash
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/** Keadaan menu Backup. Dipakai bersama oleh layar dan [BackupService] (yang tetap jalan saat layar mati). */
object BackupManager {

    enum class Phase { KOSONG, MENCARI, SIAP, MENUNGGU, MENGIRIM, SELESAI }

    data class State(
        val phase: Phase = Phase.KOSONG,
        /** Saat MENCARI: 0 = mencari file, 1 = mencocokkan yang kembar. */
        val step: Int = 0,
        val found: Int = 0,
        val percent: Int = 0,
        val items: List<BackupItem> = emptyList(),
        /** Kelompok yang tidak ikut dibackup. */
        val off: Set<MediaGroup> = emptySet(),
        /** File di HP yang sudah terbukti utuh di laptop. */
        val safe: List<ScannedFile> = emptyList(),
        val code: String = "",
        val port: Int = 0,
        val addresses: List<LanAddress.Addr> = emptyList(),
        val laptop: String? = null,
        val planFiles: Int = 0,
        val planBytes: Long = 0L,
        val already: Int = 0,
        val doneFiles: Int = 0,
        val doneBytes: Long = 0L,
        val speed: Long = 0L,
        val current: String = "",
        val failed: Int = 0,
        /** Kapan terakhir ada kabar dari laptop (untuk memberi tahu kalau koneksinya putus). */
        val quietSeconds: Int = 0,
        val note: String? = null,
    ) {
        val running: Boolean get() = phase == Phase.MENUNGGU || phase == Phase.MENGIRIM
        val chosen: List<BackupItem> get() = items.filter { it.group !in off }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var collectJob: Job? = null
    private var logStore: BackupLog? = null
    private var groupOf: Map<String, MediaGroup> = emptyMap()

    /** false = pengguna memilih lanjut tanpa izin lokasi foto. */
    @Volatile
    var withLocation = true
        private set

    internal fun update(f: (State) -> State) = _state.update(f)

    @Synchronized
    internal fun log(ctx: Context): BackupLog =
        logStore ?: BackupLog(File(ctx.applicationContext.filesDir, "backup_laptop.tsv")).also { logStore = it }

    /** Kunci acak yang juga disimpan BackupFoto.bat, supaya backup berikutnya tidak perlu ketik kode lagi. */
    internal fun token(ctx: Context): String {
        val prefs = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)
        prefs.getString("kunci", null)?.let { return it }
        val t = UUID.randomUUID().toString().replace("-", "")
        prefs.edit().putString("kunci", t).apply()
        return t
    }

    // ---------------- Mencari foto & video ----------------

    fun collect(ctx: Context) {
        if (state.value.running || collectJob?.isActive == true) return
        val app = ctx.applicationContext
        update { it.copy(phase = Phase.MENCARI, step = 0, found = 0, percent = 0, note = null) }
        collectJob = scope.launch {
            val job = this
            val items = try {
                MediaCollector.collect(
                    Storage.root,
                    setOf(Trash.dir.absolutePath),
                    cancelled = { !job.isActive },
                ) { step, count, percent ->
                    update { it.copy(step = step, found = count, percent = percent) }
                }
            } catch (e: Exception) {
                update { it.copy(phase = Phase.KOSONG, note = "Pencarian gagal: ${e.message ?: "kesalahan tidak dikenal"}") }
                return@launch
            }
            if (!isActive) return@launch
            setItems(app, items, Phase.SIAP)
        }
    }

    fun cancelCollect() {
        collectJob?.cancel()
        update { if (it.phase == Phase.MENCARI) it.copy(phase = Phase.KOSONG) else it }
    }

    private fun setItems(ctx: Context, items: List<BackupItem>, phase: Phase?) {
        val map = HashMap<String, MediaGroup>(items.size * 2)
        for (i in items) {
            map[i.file.path] = i.group
            for (c in i.copies) map[c.path] = i.group
        }
        groupOf = map
        val safe = safeOf(ctx, items)
        update { it.copy(items = items, safe = safe, phase = phase ?: it.phase) }
    }

    private fun safeOf(ctx: Context, items: List<BackupItem>): List<ScannedFile> {
        val log = log(ctx)
        return items.flatMap { i -> (listOf(i.file) + i.copies).filter { log.find(it) != null } }.sortedByDescending { it.size }
    }

    internal fun refreshSafe(ctx: Context) {
        val safe = safeOf(ctx, state.value.items)
        update { it.copy(safe = safe) }
    }

    fun groupLabel(path: String): String = groupOf[path]?.label ?: MediaGroup.LAINNYA.label

    fun toggle(g: MediaGroup) = update { it.copy(off = if (g in it.off) it.off - g else it.off + g) }

    // ---------------- Setelah backup: bersihkan dari HP ----------------

    /** Dicek ulang sesaat sebelum menghapus: file harus tercatat aman dan belum berubah sejak dibackup. */
    fun isStillSafe(ctx: Context, path: String): Boolean = log(ctx).isStillSafe(path)

    /** File yang sudah dihapus/dipindah dikeluarkan dari daftar. */
    fun forget(ctx: Context, paths: Set<String>) {
        val now = state.value.items
        if (paths.isEmpty() || now.isEmpty()) return
        val left = now.mapNotNull { it.without(paths) }
        setItems(ctx, left, null)
    }

    /** Isi HP berubah banyak (folder dihapus, file dipindah): cari ulang saat menu Backup dibuka lagi. */
    fun invalidate() = update {
        if (it.phase == Phase.SIAP || it.phase == Phase.SELESAI) State(off = it.off) else it
    }

    // ---------------- Izin ----------------

    /** Tanpa izin ini Android diam-diam menghapus lokasi GPS dari foto yang dibaca. */
    fun hasLocationAccess(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun permissionsToAsk(): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            add(Manifest.permission.READ_MEDIA_VIDEO)
            add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }.toTypedArray()

    // ---------------- Mulai & berhenti ----------------

    fun start(ctx: Context) {
        if (state.value.running || state.value.chosen.isEmpty()) return
        withLocation = hasLocationAccess(ctx)
        update {
            it.copy(
                phase = Phase.MENUNGGU, code = "", port = 0, addresses = LanAddress.list(), laptop = null,
                planFiles = 0, planBytes = 0, already = 0, doneFiles = 0, doneBytes = 0, speed = 0,
                current = "", failed = 0, quietSeconds = 0, note = null,
            )
        }
        try {
            ctx.startForegroundService(Intent(ctx, BackupService::class.java))
        } catch (e: Exception) {
            update { it.copy(phase = Phase.SIAP, note = "Backup tidak bisa dimulai: ${e.message}") }
        }
    }

    fun stop(ctx: Context) {
        ctx.stopService(Intent(ctx, BackupService::class.java))
    }

    fun count(list: List<BackupItem>, type: FileType): Int = list.count { it.file.type == type }
}
