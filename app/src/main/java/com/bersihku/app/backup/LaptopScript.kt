package com.bersihku.app.backup

/** Mengisi alamat & kunci HP ke dalam BackupFoto.bat (aslinya ada di assets). */
object LaptopScript {
    const val ASSET = "BackupFoto.bat"

    fun build(template: String, hosts: String, token: String): ByteArray =
        template
            .replace("__ALAMAT__", hosts.filter { it.isDigit() || it in ".:," })
            .replace("__KUNCI__", token.filter { it.isLetterOrDigit() })
            .replace("\r\n", "\n")
            .replace("\n", "\r\n")
            .toByteArray(Charsets.US_ASCII)
}
