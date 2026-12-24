package com.bersihku.app.backup

import com.bersihku.app.data.ScannedFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes

class FileStat(val size: Long, val modified: Long)

/** Ukuran & tanggal file saat ini. Sengaja pakai cara baca yang sama dengan [MediaCollector] supaya angkanya persis. */
fun statOf(path: String): FileStat? = try {
    val a = Files.readAttributes(Paths.get(path), BasicFileAttributes::class.java)
    if (a.isRegularFile) FileStat(a.size(), a.lastModifiedTime().toMillis()) else null
} catch (e: IOException) {
    null
}

/**
 * Catatan file yang sudah terbukti utuh di laptop. Hanya file yang tercatat di sini (dan sejak itu
 * tidak berubah) yang boleh ditawarkan untuk dihapus dari HP.
 */
class BackupLog(private val file: File) {

    class Entry(val size: Long, val modified: Long, val sha: String, val laptopPath: String, val time: Long)

    private val entries = HashMap<String, Entry>()

    init {
        load()
    }

    /** Catatan untuk file ini, atau null kalau belum pernah dibackup / sudah berubah sejak dibackup. */
    @Synchronized
    fun find(f: ScannedFile): Entry? = entries[f.path]?.takeIf { it.size == f.size && it.modified == f.modified }

    /** Seperti [find], tapi memeriksa file aslinya sekarang juga (dipakai sesaat sebelum menghapus). */
    fun isStillSafe(path: String): Boolean {
        val e = synchronized(this) { entries[path] } ?: return false
        val now = statOf(path) ?: return false
        return now.size == e.size && now.modified == e.modified
    }

    @Synchronized
    fun add(files: List<ScannedFile>, sha: String, laptopPath: String) {
        val now = System.currentTimeMillis()
        val sb = StringBuilder()
        for (f in files) {
            if (hasBreak(f.path)) continue
            val e = Entry(f.size, f.modified, sha, laptopPath, now)
            entries[f.path] = e
            sb.append(line(f.path, e))
        }
        append(sb)
    }

    @Synchronized
    fun remove(paths: Collection<String>) {
        val sb = StringBuilder()
        for (p in paths) if (entries.remove(p) != null) sb.append("-\t").append(p).append('\n')
        append(sb)
    }

    private fun line(path: String, e: Entry) =
        "+\t$path\t${e.size}\t${e.modified}\t${e.sha}\t${e.laptopPath.replace('\t', ' ')}\t${e.time}\n"

    private fun hasBreak(p: String) = p.any { it == '\t' || it == '\n' || it == '\r' }

    private fun append(text: CharSequence) {
        if (text.isEmpty()) return
        try {
            file.parentFile?.mkdirs()
            FileOutputStream(file, true).use { it.write(text.toString().toByteArray()) }
        } catch (_: IOException) {
            // Catatan gagal disimpan = file dianggap belum aman saat aplikasi dibuka lagi
        }
    }

    private fun load() {
        if (!file.exists()) return
        var lines = 0
        try {
            file.forEachLine { l ->
                lines++
                val c = l.split('\t')
                if (c[0] == "-" && c.size == 2) {
                    entries.remove(c[1])
                } else if (c[0] == "+" && c.size == 7) {
                    val size = c[2].toLongOrNull()
                    val mod = c[3].toLongOrNull()
                    val time = c[6].toLongOrNull()
                    if (size != null && mod != null && time != null) entries[c[1]] = Entry(size, mod, c[4], c[5], time)
                }
            }
        } catch (_: IOException) {
        }
        // Rapikan kalau isinya sudah kebanyakan baris lama
        if (lines > entries.size * 2 + 1000) {
            try {
                val tmp = File(file.path + ".tmp")
                tmp.bufferedWriter().use { w -> for ((p, e) in entries) w.write(line(p, e)) }
                if (!tmp.renameTo(file)) tmp.delete()
            } catch (_: IOException) {
            }
        }
    }
}
