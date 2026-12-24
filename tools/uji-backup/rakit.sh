#!/bin/sh
# Rakit bagian murni Kotlin (tanpa Android) menjadi uji.jar
set -e
cd "$(dirname "$0")/../.."
S=app/src/main/java/com/bersihku/app
KOTLINC=${KOTLINC:-kotlinc}
$KOTLINC -nowarn -include-runtime -d "${1:-uji.jar}" $S/data/Models.kt $S/data/FileTypes.kt \
  $S/backup/MediaGroups.kt $S/backup/MediaCollector.kt $S/backup/BackupLog.kt \
  $S/backup/LaptopServer.kt $S/backup/LaptopPage.kt $S/backup/LaptopScript.kt tools/uji-backup/UjiBackup.kt
