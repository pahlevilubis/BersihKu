import com.bersihku.app.backup.BackupItem
import com.bersihku.app.backup.BackupLog
import com.bersihku.app.backup.LaptopScript
import com.bersihku.app.backup.LaptopServer
import com.bersihku.app.backup.MediaCollector
import com.bersihku.app.backup.MediaGroup
import com.bersihku.app.backup.MediaGroups
import com.bersihku.app.data.ScannedFile
import com.bersihku.app.data.fileTypeOf
import java.io.File
import java.util.Random
import kotlin.system.exitProcess

/*
 * Uji menu Backup tanpa HP:
 *   logika          -> cek pengelompokan, file kembar, nama untuk Windows, catatan
 *   buat <hp>       -> buat isi HP tiruan
 *   layani <hp> <catatan> <bat> <skrip-hasil> -> jalankan server sungguhan untuk HP tiruan itu
 */
private var failed = 0
private fun <T> same(what: String, got: T, want: T) {
    if (got == want) println("  ok   $what") else { failed++; println("  SALAH $what\n        dapat: $got\n        harus: $want") }
}

private const val T2023 = 1_685_600_000_000L // Juni 2023

fun main(args: Array<String>) {
    when (args[0]) {
        "logika" -> logic()
        "buat" -> make(File(args[1]))
        "layani" -> serve(File(args[1]), File(args[2]), File(args[3]), File(args[4]))
    }
    if (failed > 0) { println("$failed pemeriksaan gagal"); exitProcess(1) }
}

private fun place(rel: String): String =
    MediaGroups.place("/r", ScannedFile("/r/$rel", 10, T2023, fileTypeOf(rel)), readFile = false).target

private fun logic() {
    println("Pengelompokan")
    same("kamera", place("DCIM/Camera/20240115_101010.jpg"), "Foto/Kamera/2024/20240115_101010.jpg")
    same("video kamera", place("DCIM/Camera/20240115_101010.mp4"), "Video/Kamera/2024/20240115_101010.mp4")
    same("tanpa tanggal di nama", place("DCIM/Camera/foto.jpg"), "Foto/Kamera/2023/foto.jpg")
    same("angka panjang bukan tanggal", place("DCIM/Camera/1720240115999.jpg"), "Foto/Kamera/2023/1720240115999.jpg")
    same("WA diterima", place("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-20250203-WA0001.jpg"), "Foto/WhatsApp/Diterima/2025/IMG-20250203-WA0001.jpg")
    same("WA terkirim", place("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/Sent/VID-20250203-WA0001.mp4"), "Video/WhatsApp/Terkirim/2025/VID-20250203-WA0001.mp4")
    same("WA lama", place("WhatsApp/Media/WhatsApp Images/IMG-20190203-WA0001.jpg"), "Foto/WhatsApp/Diterima/2019/IMG-20190203-WA0001.jpg")
    same("screenshot", place("DCIM/Screenshots/Screenshot_20240115-101010_Chrome.jpg"), "Foto/Screenshot/2024/Screenshot_20240115-101010_Chrome.jpg")
    same("rekaman layar", place("DCIM/Screen recordings/Screen_Recording_20240115.mp4"), "Video/Screenshot/2024/Screen_Recording_20240115.mp4")
    same("capcut", place("DCIM/CapCut/abc.mp4"), "Video/Edit/CapCut/abc.mp4")
    same("sinemaku", place("Pictures/SinemaKu/abc.jpg"), "Foto/Edit/SinemaKu/abc.jpg")
    same("edit dari nama", place("DCIM/Camera/20240115_101010~2.jpg"), "Foto/Edit/Galeri Samsung/20240115_101010~2.jpg")
    same("instagram", place("Pictures/Instagram/IMG_1.jpg"), "Foto/Instagram/IMG_1.jpg")
    same("telegram", place("Pictures/Telegram/IMG_1.jpg"), "Foto/Telegram/IMG_1.jpg")
    same("download", place("Download/a.png"), "Foto/Download/a.png")
    same("unduhku", place("Movies/UnduhKu/a.mp4"), "Video/Download/UnduhKu/a.mp4")
    same("folder lain", place("Pictures/Keluarga/a.png"), "Foto/Lainnya/Keluarga/a.png")
    same("langsung di Pictures", place("Pictures/a.png"), "Foto/Lainnya/Pictures/a.png")
    same("langsung di memori", place("a.png"), "Foto/Lainnya/Memori HP/a.png")
    println("Yang dilewati")
    fun skip(p: String) = MediaGroups.isSkipped("/r", "/r/$p")
    same("status WA orang", skip("Android/media/com.whatsapp/WhatsApp/Media/.Statuses/a.jpg"), true)
    same("stiker", skip("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers/a.webp"), true)
    same("thumbnail", skip("DCIM/.thumbnails/1.jpg"), true)
    same("sampah galeri", skip("DCIM/Camera/.trashed-1-a.jpg"), true)
    same("foto biasa", skip("DCIM/Camera/a.jpg"), false)
    println("Nama untuk Windows")
    same("tanda terlarang", MediaGroups.safeName("a:b?c*\"<>|.jpg"), "a_b_c_____.jpg")
    same("nama khusus", MediaGroups.safeName("con.jpg"), "_con.jpg")
    same("titik di akhir", MediaGroups.safeName("abc. "), "abc")
    same("nama panjang", MediaGroups.safeName("x".repeat(300) + ".jpg").let { it.length to it.endsWith(".jpg") }, 120 to true)
    println("Catatan")
    val f = File.createTempFile("catatan", ".tsv").apply { delete() }
    val a = ScannedFile("/x/a.jpg", 5, 7, fileTypeOf("a.jpg"))
    BackupLog(f).add(listOf(a), "ff", "Foto/a.jpg")
    same("terbaca lagi", BackupLog(f).find(a)?.laptopPath, "Foto/a.jpg")
    same("file berubah = tidak aman", BackupLog(f).find(ScannedFile("/x/a.jpg", 6, 7, a.type)) == null, true)
    BackupLog(f).remove(listOf("/x/a.jpg"))
    same("dihapus", BackupLog(f).find(a) == null, true)
    val i = BackupItem(a, MediaGroup.KAMERA, "t", listOf(ScannedFile("/x/b.jpg", 5, 7, a.type)))
    same("asli dihapus, kembarannya menggantikan", i.without(setOf("/x/a.jpg"))?.file?.path, "/x/b.jpg")
    same("semua dihapus", i.without(setOf("/x/a.jpg", "/x/b.jpg")) == null, true)
}

private fun make(root: File) {
    val rnd = Random(7)
    fun put(rel: String, size: Int, tail: String = "", time: Long = T2023) {
        val f = File(root, rel)
        f.parentFile.mkdirs()
        val b = ByteArray(size).also { rnd.nextBytes(it) }
        f.outputStream().use { it.write(b); it.write(tail.toByteArray()) }
        f.setLastModified(time + rnd.nextInt(1_000_000))
    }
    fun copy(from: String, to: String) {
        val t = File(root, to)
        t.parentFile.mkdirs()
        File(root, from).copyTo(t)
        t.setLastModified(T2023 + 5_000_000)
    }
    val wa = "Android/media/com.whatsapp/WhatsApp/Media"
    for (i in 1..120) put("DCIM/Camera/20240115_1010%02d_%d.jpg".format(i % 60, i), 20_000 + rnd.nextInt(300_000))
    put("DCIM/Camera/20240116_090000.mp4", 60_000_000)
    put("DCIM/Camera/20240117_090000.jpg", 90_000, tail = "PhotoEditor_Re_Edit_Data{\"a\":1}SEFHxxSEFT")
    for (i in 1..40) put("$wa/WhatsApp Images/IMG-20250203-WA%04d.jpg".format(i), 5_000 + rnd.nextInt(90_000))
    put("$wa/WhatsApp Video/VID-20250203-WA0001.mp4", 3_000_000)
    copy("DCIM/Camera/20240115_101001_1.jpg", "$wa/WhatsApp Images/Sent/IMG-20250204-WA0001.jpg")
    put("$wa/.Statuses/status.jpg", 9_000)
    put("$wa/WhatsApp Stickers/STK-1.webp", 9_000)
    put("DCIM/.thumbnails/1.jpg", 9_000)
    // Nama sama dari dua folder berbeda, isinya beda: dua-duanya harus selamat
    put("Download/foto.jpg", 12_000)
    put("Download/lain/foto.jpg", 12_000)
    put("Download/lain2/FOTO.jpg", 13_000)
    put("Pictures/Keluarga/Lebaran [2024] & Anak's 100% \u2764\ud83d\ude00 \u5bb6\u65cf.jpg", 15_000)
    put("Pictures/Keluarga/tanpa.titik.jpg", 15_100)
    put("Pictures/lama.jpg", 1_000, time = 100_000L)
    println("HP tiruan dibuat")
}

private fun serve(root: File, log: File, template: File, out: File) {
    val items = MediaCollector.collect(root, emptySet(), { false }, { _, _, _ -> })
    val token = "0123456789abcdef0123456789abcdef"
    val putus = System.getenv("UJI_PUTUS")?.toLong() ?: 0L
    var bytes = 0L
    var cut = false
    lateinit var server: LaptopServer
    val listener = object : LaptopServer.Listener {
        override fun onCode(code: String) { File(out.path + ".kode").writeText(code) }
        override fun onLaptop(name: String) = println("laptop: $name")
        override fun onPlan(files: Int, bytes: Long, already: Int) = println("rencana: salin=$files sudah=$already")
        override fun onFileStart(item: BackupItem) = Unit
        override fun onBytes(n: Long) {
            bytes += n
            // Tiru WiFi yang putus sekali di tengah file
            if (putus > 0 && !cut && bytes > putus) { cut = true; println("koneksi diputus"); throw java.io.IOException("putus") }
        }
        override fun onFileSafe(item: BackupItem) = Unit
        override fun onFinished(failed: Int) { println("selesai gagal=$failed byte=$bytes"); System.out.flush(); Thread { Thread.sleep(300); server.stop(); exitProcess(0) }.start() }
        override fun hosts() = listOf("127.0.0.1:${server.port}")
    }
    server = LaptopServer(items, BackupLog(log), token, "HP Uji", { h -> LaptopScript.build(template.readText(), h, token) }, true, listener)
    // Tiru file yang dihapus dari HP setelah daftar dibuat
    System.getenv("UJI_HAPUS")?.let { File(root, it).delete() }
    server.start(8765..8775)
    println("item=${items.size} kembar=${items.sumOf { it.copies.size }} port=${server.port}")
    out.writeBytes(LaptopScript.build(template.readText(), "127.0.0.1:${server.port}", token))
    File(out.path + ".siap").writeText("ya")
    Thread.sleep(240_000)
    println("kelamaan"); exitProcess(3)
}
