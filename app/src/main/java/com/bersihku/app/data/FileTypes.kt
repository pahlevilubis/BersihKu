package com.bersihku.app.data

/** Jenis file dari akhiran namanya. */
fun fileTypeOf(name: String): FileType =
    when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg", "png", "webp", "heic", "heif", "avif", "gif", "bmp", "dng", "tif", "tiff" -> FileType.FOTO
        "mp4", "mkv", "3gp", "3g2", "mov", "avi", "webm", "m4v", "wmv", "flv", "mpg", "mpeg", "mts" -> FileType.VIDEO
        "mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "amr", "wma", "mid", "midi" -> FileType.AUDIO
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "rtf", "odt", "epub" -> FileType.DOKUMEN
        "apk", "apks", "xapk", "apkm" -> FileType.APK
        "zip", "rar", "7z", "tar", "gz" -> FileType.ARSIP
        else -> FileType.LAINNYA
    }
