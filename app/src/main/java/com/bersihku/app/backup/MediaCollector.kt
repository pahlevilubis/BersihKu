package com.bersihku.app.backup

import com.bersihku.app.data.FileType
import com.bersihku.app.data.ScannedFile
import com.bersihku.app.data.fileTypeOf
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.file.FileVisitOption
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.EnumSet

/** Satu foto/video yang akan disalin. [copies] = file lain di HP yang isinya sama persis (tidak ikut disalin). */
class BackupItem(
    val file: ScannedFile,
    val group: MediaGroup,
    val target: String,
    val copies: List<ScannedFile>,
) {
    fun without(gone: Set<String>): BackupItem? {
        if (file.path !in gone) return if (copies.none { it.path in gone }) this else BackupItem(file, group, target, copies.filter { it.path !in gone })
        val rest = copies.filter { it.path !in gone }
        val next = rest.firstOrNull() ?: return null
        return BackupItem(next, group, target, rest.drop(1))
    }
}

/** Mencari semua foto & video di HP, mengelompokkan menurut asalnya, dan menemukan yang kembar. */
object MediaCollector {

    /** [onProgress]: tahap (0 = mencari, 1 = mencocokkan yang kembar), jumlah file, persen. */
    fun collect(
        rootFile: File,
        skipDirs: Set<String>,
        cancelled: () -> Boolean,
        onProgress: (step: Int, count: Int, percent: Int) -> Unit,
    ): List<BackupItem> {
        val root = slash(rootFile.absolutePath)
        val skip = skipDirs.mapTo(HashSet()) { slash(it) }
        skip.add("$root/Android/data")
        skip.add("$root/Android/obb")
        val files = ArrayList<ScannedFile>(16_384)
        var last = 0L
        try {
            Files.walkFileTree(
                rootFile.toPath(),
                EnumSet.noneOf(FileVisitOption::class.java),
                Int.MAX_VALUE,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        if (cancelled()) return FileVisitResult.TERMINATE
                        val p = slash(dir.toString())
                        if (p != root && (p in skip || p.substringAfterLast('/').startsWith("."))) return FileVisitResult.SKIP_SUBTREE
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        if (!attrs.isRegularFile || attrs.size() <= 0L) return FileVisitResult.CONTINUE
                        val p = slash(file.toString())
                        val type = fileTypeOf(p.substringAfterLast('/'))
                        if (type != FileType.FOTO && type != FileType.VIDEO) return FileVisitResult.CONTINUE
                        if (MediaGroups.isSkipped(root, p)) return FileVisitResult.CONTINUE
                        files.add(ScannedFile(p, attrs.size(), attrs.lastModifiedTime().toMillis(), type))
                        val now = System.currentTimeMillis()
                        if (now - last > 150) {
                            last = now
                            onProgress(0, files.size, 0)
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE
                    override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE
                },
            )
        } catch (e: IOException) {
            // Folder yang tidak bisa dibaca dilewati saja
        }
        if (cancelled()) return emptyList()

        val placed = files.associateTo(HashMap(files.size * 2)) { it.path to MediaGroups.place(root, it) }
        val order = compareBy<ScannedFile>({ placed.getValue(it.path).group.ordinal }, { it.modified }, { it.path })

        val out = ArrayList<BackupItem>(files.size)
        val bySize = files.groupBy { it.size }.values
        val maybe = bySize.filter { it.size > 1 }.sumOf { it.size }.coerceAtLeast(1)
        var checked = 0
        for (same in bySize) {
            if (cancelled()) return emptyList()
            for (group in identical(same)) {
                val sorted = group.sortedWith(order)
                val main = sorted[0]
                val pl = placed.getValue(main.path)
                out.add(BackupItem(main, pl.group, pl.target, sorted.drop(1)))
            }
            if (same.size > 1) {
                checked += same.size
                val now = System.currentTimeMillis()
                if (now - last > 150) {
                    last = now
                    onProgress(1, files.size, checked * 100 / maybe)
                }
            }
        }
        out.sortWith(compareBy({ it.group.ordinal }, { it.target }, { it.file.path }))
        return out
    }

    /** Pisahkan file berukuran sama menjadi kelompok yang isinya benar-benar sama. */
    private fun identical(same: List<ScannedFile>): List<List<ScannedFile>> {
        if (same.size == 1) return listOf(same)
        val out = ArrayList<List<ScannedFile>>()
        val heads = same.groupBy { hash(it.path, 64L * 1024) ?: "?${it.path}" }
        for (h in heads.values) {
            if (h.size == 1) out.add(h) else out.addAll(h.groupBy { hash(it.path, Long.MAX_VALUE) ?: "?${it.path}" }.values)
        }
        return out
    }

    private fun hash(path: String, limit: Long): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(128 * 1024)
        var left = limit
        FileInputStream(path).use { input ->
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) break
                md.update(buf, 0, n)
                left -= n
            }
        }
        toHex(md.digest())
    } catch (e: IOException) {
        null
    }

    private fun slash(p: String): String = if (File.separatorChar == '/') p else p.replace(File.separatorChar, '/')
}

private val hexChars = "0123456789abcdef".toCharArray()

internal fun toHex(d: ByteArray): String {
    val out = CharArray(d.size * 2)
    for (i in d.indices) {
        val v = d[i].toInt() and 0xFF
        out[i * 2] = hexChars[v ushr 4]
        out[i * 2 + 1] = hexChars[v and 0x0F]
    }
    return String(out)
}
