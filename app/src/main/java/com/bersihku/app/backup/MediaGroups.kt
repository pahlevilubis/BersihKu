package com.bersihku.app.backup

import com.bersihku.app.data.FileType
import com.bersihku.app.data.ScannedFile
import java.io.RandomAccessFile
import java.util.Calendar

/**
 * Asal foto/video. Urutannya juga dipakai untuk memilih file asli kalau ada yang kembar:
 * makin atas makin layak disimpan.
 */
enum class MediaGroup(val folder: String, val label: String) {
    KAMERA("Kamera", "Kamera"),
    EDIT("Edit", "Hasil edit"),
    SCREENSHOT("Screenshot", "Screenshot & rekaman layar"),
    INSTAGRAM("Instagram", "Instagram"),
    DOWNLOAD("Download", "Download"),
    LAINNYA("Lainnya", "Lainnya"),
    TELEGRAM("Telegram", "Telegram"),
    WHATSAPP("WhatsApp", "WhatsApp"),
}

/** Menentukan foto/video itu dari mana, dan mau ditaruh di folder mana di laptop. */
object MediaGroups {

    /** Folder milik aplikasi edit foto/video (huruf kecil). */
    private val editorFolders = mapOf(
        "capcut" to "CapCut", "inshot" to "InShot", "vn" to "VN", "vlognow" to "VN",
        "kinemaster" to "KineMaster", "alight motion" to "Alight Motion", "alightmotion" to "Alight Motion",
        "filmora" to "Filmora", "filmorago" to "Filmora", "powerdirector" to "PowerDirector", "vivavideo" to "VivaVideo",
        "youcut" to "YouCut", "picsart" to "PicsArt", "snapseed" to "Snapseed", "adobelightroom" to "Lightroom",
        "adobe lightroom" to "Lightroom", "lightroom" to "Lightroom", "photoshopexpress" to "Photoshop Express",
        "photoshop express" to "Photoshop Express", "psx" to "Photoshop Express", "canva" to "Canva",
        "vsco" to "VSCO", "remini" to "Remini", "photoroom" to "PhotoRoom", "polish" to "Polish", "pixlr" to "Pixlr",
        "meitu" to "Meitu", "beautyplus" to "BeautyPlus", "snow" to "SNOW", "b612" to "B612", "foodie" to "Foodie",
        "faceapp" to "FaceApp", "pixellab" to "PixelLab", "photo editor" to "Photo Editor", "photoeditor" to "Photo Editor",
        "edited" to "Edited", "sinemaku" to "SinemaKu",
    )
    private val screenFolders = setOf(
        "screenshots", "screenshot", "screen recordings", "screenrecordings", "screen recorder", "screenrecorder", "screenrecord",
    )
    private val editName = Regex("(~\\d+|[-_ ]edit(ed)?|\\(edited\\)|[-_]collage)$")
    private val dateInName = Regex("(?<!\\d)((?:19|20)\\d{2})[-_.]?(0[1-9]|1[0-2])[-_.]?(0[1-9]|[12]\\d|3[01])(?!\\d)")
    private val editMark = "PhotoEditor_Re_Edit_Data".toByteArray(Charsets.US_ASCII)
    private const val SAMSUNG_EDIT = "Galeri Samsung"

    class Placed(val group: MediaGroup, /** Contoh: Foto/WhatsApp/Diterima/2025/IMG-20250101-WA0001.jpg */ val target: String)

    /** Bukan foto milikmu: thumbnail, isi folder tersembunyi (termasuk status WA orang lain), dan stiker. */
    fun isSkipped(root: String, path: String): Boolean {
        val rel = path.removePrefix(root).lowercase()
        if (rel.contains("/.")) return true
        if (rel.startsWith("/android/data/") || rel.startsWith("/android/obb/")) return true
        if (rel.startsWith("/lost.dir/")) return true
        return rel.contains(" stickers/")
    }

    fun place(root: String, f: ScannedFile, readFile: Boolean = true): Placed {
        val rel = f.path.removePrefix(root)
        val parts = rel.trim('/').split('/')
        val dirs = parts.dropLast(1).map { it.lowercase() }
        val name = f.name
        val base = name.substringBeforeLast('.').lowercase()
        val inCamera = dirs.size >= 2 && dirs[0] == "dcim" && (dirs[1] == "camera" || dirs[1] == "expert raw" || dirs[1].startsWith("100"))
        val editor = dirs.firstNotNullOfOrNull { editorFolders[it] }

        val group: MediaGroup
        val sub: String
        when {
            dirs.any { it.startsWith("whatsapp") || it.startsWith("com.whatsapp") } -> {
                group = MediaGroup.WHATSAPP
                sub = when {
                    dirs.any { it.contains("animated gifs") } -> "GIF"
                    "sent" in dirs -> "Terkirim/${yearOf(f)}"
                    else -> "Diterima/${yearOf(f)}"
                }
            }
            dirs.any { it in screenFolders } || base.startsWith("screenshot_") || base.startsWith("screen_recording") -> {
                group = MediaGroup.SCREENSHOT
                sub = yearOf(f)
            }
            dirs.any { it.startsWith("telegram") || it.startsWith("org.telegram") } -> {
                group = MediaGroup.TELEGRAM
                sub = ""
            }
            "instagram" in dirs -> {
                group = MediaGroup.INSTAGRAM
                sub = ""
            }
            editor != null -> {
                group = MediaGroup.EDIT
                sub = editor
            }
            editName.containsMatchIn(base) || (readFile && inCamera && hasSamsungEdit(f)) -> {
                group = MediaGroup.EDIT
                sub = SAMSUNG_EDIT
            }
            inCamera -> {
                group = MediaGroup.KAMERA
                sub = yearOf(f)
            }
            dirs.firstOrNull() == "download" || "unduhku" in dirs -> {
                group = MediaGroup.DOWNLOAD
                sub = if ("unduhku" in dirs) "UnduhKu" else ""
            }
            else -> {
                group = MediaGroup.LAINNYA
                val general = setOf("dcim", "pictures", "movies", "android", "media", "documents")
                val at = dirs.indexOfFirst { it !in general }
                sub = if (at >= 0) safeName(parts[at]) else dirs.firstOrNull()?.let { safeName(parts[0]) } ?: "Memori HP"
            }
        }
        val top = if (f.type == FileType.VIDEO) "Video" else "Foto"
        val target = listOf(top, group.folder, sub, safeName(name)).filter { it.isNotEmpty() }.joinToString("/")
        return Placed(group, target)
    }

    /** Tahun dari nama file (lebih bisa dipercaya), kalau tidak ada dari tanggal file. */
    private fun yearOf(f: ScannedFile): String {
        val cal = Calendar.getInstance()
        val now = cal.get(Calendar.YEAR)
        val y = dateInName.find(f.name)?.groupValues?.get(1)?.toInt()
        if (y != null && y in 1990..now + 1) return y.toString()
        cal.timeInMillis = f.modified
        return cal.get(Calendar.YEAR).toString()
    }

    /**
     * Galeri Samsung menyimpan hasil edit di folder yang sama dengan foto aslinya, tapi menaruh
     * catatan edit di ujung file. Itu yang dicari di sini.
     */
    private fun hasSamsungEdit(f: ScannedFile): Boolean {
        if (f.type != FileType.FOTO || f.size < 1024) return false
        return try {
            RandomAccessFile(f.path, "r").use { raf ->
                val n = minOf(64L * 1024, raf.length()).toInt()
                val buf = ByteArray(n)
                raf.seek(raf.length() - n)
                raf.readFully(buf)
                contains(buf, editMark)
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun contains(buf: ByteArray, mark: ByteArray): Boolean {
        var i = 0
        val last = buf.size - mark.size
        while (i <= last) {
            if (buf[i] == mark[0]) {
                var k = 1
                while (k < mark.size && buf[i + k] == mark[k]) k++
                if (k == mark.size) return true
            }
            i++
        }
        return false
    }

    private val reserved = Regex("^(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?$", RegexOption.IGNORE_CASE)

    /** Nama yang boleh dipakai di Windows. */
    fun safeName(name: String): String {
        val sb = StringBuilder(name.length)
        for (c in name) sb.append(if (c < ' ' || c in "<>:\"/\\|?*" || c == '\u007f') '_' else c)
        var n = sb.toString().trim().trimEnd('.', ' ')
        if (n.isEmpty()) n = "_"
        if (reserved.matches(n)) n = "_$n"
        if (n.length > 120) {
            val dot = n.lastIndexOf('.')
            val ext = if (dot > 0 && n.length - dot <= 10) n.substring(dot) else ""
            var cut = 120 - ext.length
            if (n[cut - 1].isHighSurrogate()) cut--
            n = n.substring(0, cut).trimEnd('.', ' ') + ext
        }
        return n
    }
}
