package com.bersihku.app.backup

/** Halaman yang muncul di browser laptop. */
internal object LaptopPage {

    fun needCode() = page(
        "Kurang kodenya",
        "<p>Ketik alamat lengkap yang tampil di layar HP, termasuk <b>6 angka</b> di belakangnya.</p>",
    )

    fun wrongCode() = page(
        "Kodenya tidak cocok",
        "<p>Cek lagi 6 angka yang tampil di layar HP, lalu ketik ulang alamatnya. Kode berganti setiap kali backup dimulai.</p>",
    )

    fun download(phone: String, files: Int, bytes: Long) = page(
        "Siap menyalin dari ${esc(phone)}",
        "<p class=\"big\">${"%,d".format(files).replace(',', '.')} foto &amp; video &middot; ${size(bytes)}</p>" +
            "<ol><li><b>Klik tombol ini</b><br><a class=\"btn\" href=\"BackupFoto.bat\" id=\"dl\">Unduh BackupFoto.bat</a></li>" +
            "<li><b>Buka file itu dari folder Downloads</b><br>File ini dikirim langsung dari HP-mu, bukan dari internet, " +
            "jadi Windows bisa bertanya dulu sebelum menjalankannya.</li>" +
            "<li><b>Pilih folder tujuan</b><br>Cukup tekan Enter kalau cocok. Sesudah itu tinggal ditunggu.</li></ol>" +
            "<p class=\"note\">Simpan BackupFoto.bat. Backup berikutnya cukup tekan Mulai di HP lalu klik dua kali file itu lagi; " +
            "yang disalin hanya foto dan video baru.</p>" +
            // Alamat halaman ini tanpa garis miring di akhir, jadi tautannya dilengkapi di sini
            "<script>document.getElementById('dl').href=location.pathname.replace(/\\/+$/,'')+'/BackupFoto.bat'</script>",
    )

    private fun size(b: Long): String =
        if (b >= 1_000_000_000L) "%.1f GB".format(b / 1e9).replace('.', ',') else "${b / 1_000_000} MB"

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun page(title: String, body: String) = """<!doctype html>
<html lang="id"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>BersihKu: Backup Foto</title>
<style>
body{margin:0;background:#0c1412;color:#e6eeeb;font:17px/1.6 "Segoe UI",system-ui,sans-serif}
main{max-width:620px;margin:0 auto;padding:56px 24px}
h1{font-size:30px;line-height:1.25;margin:0 0 8px}
.brand{color:#5ee6b5;font-weight:600;margin:0 0 20px}
.big{color:#ffc46b;font-size:20px;margin:0 0 28px}
ol{padding-left:24px;margin:0}li{margin:0 0 24px;padding-left:6px}
.btn{display:inline-block;margin-top:10px;padding:14px 26px;border-radius:14px;background:#5ee6b5;color:#00382a;font-weight:700;text-decoration:none}
.btn:hover,.btn:focus-visible{background:#8fefcb}
.note{color:#a3b3ae;border-top:1px solid #26332f;padding-top:18px;font-size:15px}
</style></head><body><main><p class="brand">BersihKu</p><h1>$title</h1>$body</main></body></html>"""
}
