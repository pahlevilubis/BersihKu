package com.bersihku.app.backup

import com.bersihku.app.data.ScannedFile
import java.io.BufferedInputStream
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Server kecil di HP. Laptop mengambil daftar file dan file-nya lewat sini, lalu mengirim balik
 * sidik jari (SHA-256) dari file yang sudah tersimpan. Kalau sama persis, file dicatat aman.
 *
 * Pengaman: hanya alamat jaringan lokal (WiFi rumah / kabel USB) yang dilayani, halaman awal butuh
 * kode 6 angka dari layar HP, dan pengambilan file butuh kunci acak 128-bit.
 */
class LaptopServer(
    private val items: List<BackupItem>,
    private val log: BackupLog,
    private val token: String,
    private val phoneName: String,
    /** Isi BackupFoto.bat dengan alamat & kunci yang sudah diisi. */
    private val script: (hosts: String) -> ByteArray,
    /** false = lokasi GPS foto mungkin tidak ikut terbaca, jadi file belum boleh dicatat aman. */
    private val mayRecord: Boolean,
    private val listener: Listener,
) {
    interface Listener {
        fun onCode(code: String)
        fun onLaptop(name: String)
        /** Rencana dari laptop: berapa yang harus disalin dan berapa yang sudah ada di sana. */
        fun onPlan(files: Int, bytes: Long, already: Int)
        fun onFileStart(item: BackupItem)
        fun onBytes(n: Long)
        fun onFileSafe(item: BackupItem)
        fun onFinished(failed: Int)
        fun hosts(): List<String>
    }

    private class Sent(val sha: String, val size: Long, val modified: Long)

    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "backup-laptop").apply { isDaemon = true } }
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val sent = ConcurrentHashMap<Int, Sent>()
    private var server: ServerSocket? = null
    private var wrong = 0

    @Volatile
    private var stopped = false

    @Volatile
    var code: String = newCode()
        private set

    @Volatile
    var lastActivity: Long = System.currentTimeMillis()
        private set

    var port = 0
        private set

    /** Mulai mendengarkan. Mengembalikan port yang dipakai. */
    fun start(ports: IntRange): Int {
        var error: IOException? = null
        for (p in ports) {
            val s = ServerSocket()
            try {
                s.reuseAddress = true
                s.bind(InetSocketAddress(p))
                server = s
                port = s.localPort
                break
            } catch (e: IOException) {
                error = e
                s.close()
            }
        }
        val s = server ?: throw error ?: IOException("Port tidak tersedia")
        listener.onCode(code)
        pool.execute {
            while (!stopped) {
                val c = try {
                    s.accept()
                } catch (e: IOException) {
                    break
                }
                if (!isLocal(c.inetAddress)) {
                    closeQuietly(c)
                    continue
                }
                sockets.add(c)
                try {
                    pool.execute { serve(c) }
                } catch (e: RejectedExecutionException) {
                    closeQuietly(c)
                }
            }
        }
        return port
    }

    fun stop() {
        stopped = true
        try {
            server?.close()
        } catch (_: IOException) {
        }
        for (s in sockets) closeQuietly(s)
        pool.shutdownNow()
    }

    private fun isLocal(a: InetAddress): Boolean =
        a.isLoopbackAddress || (a is Inet4Address && (a.isSiteLocalAddress || a.isLinkLocalAddress))

    private fun closeQuietly(s: Socket) {
        sockets.remove(s)
        try {
            s.close()
        } catch (_: IOException) {
        }
    }

    // ---------------- HTTP ----------------

    private class Request(val method: String, val path: String, val query: Map<String, String>, val body: ByteArray, val keepAlive: Boolean)

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = 5 * 60_000
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream(), 16 * 1024)
            val output = socket.getOutputStream()
            while (!stopped) {
                val req = read(input) ?: break
                lastActivity = System.currentTimeMillis()
                handle(req, output)
                output.flush()
                lastActivity = System.currentTimeMillis()
                if (!req.keepAlive) break
            }
        } catch (_: IOException) {
            // Laptop memutus koneksi; ia akan menyambung lagi sendiri
        } finally {
            closeQuietly(socket)
        }
    }

    private fun readLine(input: InputStream, limit: Int): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else throw IOException("Permintaan terpotong")
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > limit) throw IOException("Permintaan terlalu panjang")
        }
    }

    private fun read(input: InputStream): Request? {
        val first = readLine(input, 4096) ?: return null
        val p = first.split(' ')
        if (p.size != 3) throw IOException("Permintaan tidak dikenal")
        var length = 0
        var keep = p[2] == "HTTP/1.1"
        for (i in 0..100) {
            val h = readLine(input, 8192) ?: throw IOException("Permintaan terpotong")
            if (h.isEmpty()) break
            val name = h.substringBefore(':').trim().lowercase()
            val value = h.substringAfter(':', "").trim()
            when (name) {
                "content-length" -> length = value.toIntOrNull() ?: throw IOException("Panjang tidak valid")
                "connection" -> if (value.equals("close", true)) keep = false
            }
        }
        if (length < 0 || length > 8 * 1024 * 1024) throw IOException("Isi terlalu besar")
        val body = ByteArray(length)
        var off = 0
        while (off < length) {
            val n = input.read(body, off, length - off)
            if (n < 0) throw IOException("Isi terpotong")
            off += n
        }
        val query = p[1].substringAfter('?', "").split('&').filter { it.contains('=') }.associate {
            it.substringBefore('=') to decode(it.substringAfter('='))
        }
        return Request(p[0], p[1].substringBefore('?'), query, body, keep)
    }

    private fun decode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (e: IllegalArgumentException) {
        s
    }

    private fun head(out: OutputStream, status: String, type: String, length: Long, extra: String = "") {
        out.write(
            ("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: $length\r\nCache-Control: no-store\r\n" +
                "X-Content-Type-Options: nosniff\r\n$extra\r\n").toByteArray()
        )
    }

    private fun reply(out: OutputStream, status: String, text: String, type: String = "text/plain; charset=utf-8") {
        val b = text.toByteArray()
        head(out, status, type, b.size.toLong())
        out.write(b)
    }

    private fun handle(req: Request, out: OutputStream) {
        val seg = req.path.trim('/').split('/')
        when {
            seg[0] == "t" && seg.size >= 3 -> {
                if (!same(seg[1], token)) return reply(out, "403 Forbidden", "Kunci tidak cocok")
                api(req, seg.drop(2), out)
            }
            seg[0].isEmpty() -> reply(out, "200 OK", LaptopPage.needCode(), HTML)
            seg[0].length == 6 && seg[0].all { it in '0'..'9' } -> {
                if (!checkCode(seg[0])) return reply(out, "403 Forbidden", LaptopPage.wrongCode(), HTML)
                when (seg.getOrNull(1)) {
                    null, "" -> reply(out, "200 OK", LaptopPage.download(phoneName, items.size, items.sumOf { it.file.size }), HTML)
                    "BackupFoto.bat" -> {
                        val b = script(listener.hosts().joinToString(","))
                        head(out, "200 OK", "application/octet-stream", b.size.toLong(), "Content-Disposition: attachment; filename=\"BackupFoto.bat\"\r\n")
                        out.write(b)
                    }
                    "kunci" -> reply(out, "200 OK", token)
                    else -> reply(out, "404 Not Found", "Tidak ada")
                }
            }
            else -> reply(out, "404 Not Found", "Tidak ada")
        }
    }

    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    /** Kode salah: jeda 1 detik, dan setelah 10 kali kode diganti baru. */
    @Synchronized
    private fun checkCode(c: String): Boolean {
        if (same(c, code)) return true
        try {
            Thread.sleep(1000)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        if (++wrong >= 10) {
            wrong = 0
            code = newCode()
            listener.onCode(code)
        }
        return false
    }

    private fun api(req: Request, seg: List<String>, out: OutputStream) {
        val item = seg.getOrNull(1)?.toIntOrNull()?.let { items.getOrNull(it) }
        when (seg[0]) {
            "halo" -> {
                listener.onLaptop(req.query["laptop"]?.take(40)?.ifBlank { null } ?: "Laptop")
                reply(out, "200 OK", "BERSIHKU 1\n$phoneName")
            }
            "daftar" -> {
                val sb = StringBuilder(items.size * 96)
                items.forEachIndexed { i, it ->
                    val e = log.find(it.file)
                    sb.append(i).append('\t').append(it.file.size).append('\t').append(it.file.modified).append('\t')
                        .append(if (e != null) '1' else '0').append('\t').append(e?.laptopPath ?: it.target).append('\n')
                }
                reply(out, "200 OK", sb.toString())
            }
            // Isi: nomor file yang dulu tercatat aman, tapi sekarang tidak ditemukan di laptop
            "hilang" -> {
                val gone = String(req.body).split('\n').mapNotNull { it.trim().toIntOrNull()?.let(items::getOrNull) }
                log.remove(gone.flatMap { i -> i.copies.map { it.path } + i.file.path })
                reply(out, "200 OK", "OK")
            }
            "rencana" -> {
                val c = String(req.body).trim().split('\n').map { it.trim().toLongOrNull() ?: 0L }
                listener.onPlan(c.getOrElse(0) { 0L }.toInt(), c.getOrElse(1) { 0L }, c.getOrElse(2) { 0L }.toInt())
                reply(out, "200 OK", "OK")
            }
            "file" -> if (item == null) reply(out, "404 Not Found", "Tidak ada") else sendFile(seg[1].toInt(), item, out)
            "aman" -> if (item == null) reply(out, "404 Not Found", "Tidak ada") else confirm(seg[1].toInt(), item, req, out)
            "selesai" -> {
                reply(out, "200 OK", "OK")
                listener.onFinished(req.query["gagal"]?.toIntOrNull() ?: 0)
            }
            else -> reply(out, "404 Not Found", "Tidak ada")
        }
    }

    private fun sendFile(id: Int, item: BackupItem, out: OutputStream) {
        val before = statOf(item.file.path) ?: return reply(out, "404 Not Found", "File sudah tidak ada")
        val input = try {
            FileInputStream(item.file.path)
        } catch (e: IOException) {
            return reply(out, "404 Not Found", "File tidak bisa dibaca")
        }
        input.use {
            listener.onFileStart(item)
            sent.remove(id)
            head(out, "200 OK", "application/octet-stream", before.size)
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(256 * 1024)
            var left = before.size
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                // File memendek di tengah jalan: putuskan supaya laptop tahu file ini tidak lengkap
                if (n < 0) throw IOException("File berubah saat dikirim")
                md.update(buf, 0, n)
                out.write(buf, 0, n)
                left -= n
                lastActivity = System.currentTimeMillis()
                listener.onBytes(n.toLong())
            }
            out.flush()
            sent[id] = Sent(toHex(md.digest()), before.size, before.modified)
        }
    }

    /** Laptop melaporkan sidik jari file yang sudah ada di sana. Isi: baris 1 = SHA-256, baris 2 = lokasi di laptop. */
    private fun confirm(id: Int, item: BackupItem, req: Request, out: OutputStream) {
        val lines = String(req.body).split('\n')
        val theirs = lines[0].trim().lowercase()
        val where = lines.getOrNull(1)?.trim()?.ifEmpty { null } ?: item.target
        val now = statOf(item.file.path) ?: return reply(out, "404 Not Found", "File sudah tidak ada")
        var mine = sent[id]
        if (mine == null || mine.size != now.size || mine.modified != now.modified) {
            val sha = try {
                digest(item.file.path)
            } catch (e: IOException) {
                return reply(out, "404 Not Found", "File tidak bisa dibaca")
            }
            mine = Sent(sha, now.size, now.modified)
            sent[id] = mine
        }
        if (mine.sha != theirs) return reply(out, "409 Conflict", "BEDA")
        if (mayRecord) {
            val safe = ArrayList<ScannedFile>()
            safe.add(ScannedFile(item.file.path, now.size, now.modified, item.file.type))
            // File kembar isinya sudah terbukti sama, asal belum berubah sejak diperiksa
            for (c in item.copies) {
                val s = statOf(c.path) ?: continue
                val unchanged = now.size == item.file.size && now.modified == item.file.modified
                if (unchanged && s.size == c.size && s.modified == c.modified) safe.add(c)
            }
            log.add(safe, mine.sha, where)
        }
        listener.onFileSafe(item)
        reply(out, "200 OK", "OK")
    }

    private fun digest(path: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(256 * 1024)
        FileInputStream(path).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
                lastActivity = System.currentTimeMillis()
            }
        }
        return toHex(md.digest())
    }

    companion object {
        private const val HTML = "text/html; charset=utf-8"

        private fun newCode(): String = (100_000 + SecureRandom().nextInt(900_000)).toString()
    }
}
