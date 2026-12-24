# Uji BackupFoto.bat di Windows PowerShell 5.1 (sama dengan Windows 10) terhadap server aslinya.
$ErrorActionPreference = 'Stop'
$kerja = Join-Path $env:RUNNER_TEMP 'uji backup'   # sengaja ada spasi
Remove-Item $kerja -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory $kerja | Out-Null
$jar = (Resolve-Path 'uji.jar').Path
$asli = (Resolve-Path 'app/src/main/assets/BackupFoto.bat').Path
$hp = Join-Path $kerja 'hp'
$catatan = Join-Path $kerja 'catatan.tsv'
$tujuan = Join-Path $kerja 'Backup Foto HP'
$env:APPDATA = Join-Path $kerja 'appdata'
New-Item -ItemType Directory $env:APPDATA | Out-Null
$env:BERSIHKU_UJI = '1'
$env:BERSIHKU_TUJUAN = $tujuan
$script:salah = 0

function Cek($apa, $ok, $info = '') {
    if ($ok) { Write-Host "  ok    $apa" } else { $script:salah++; Write-Host "  SALAH $apa  $info" -ForegroundColor Red }
}
function Jalan([string]$nama, [scriptblock]$sebelum = $null, [switch]$umum) {
    Write-Host "== $nama"
    $bat = Join-Path $kerja 'BackupFoto (1).bat'
    Remove-Item "$bat*" -Force -ErrorAction SilentlyContinue
    $log = Join-Path $kerja 'server.txt'
    $p = Start-Process java -ArgumentList @('-Dfile.encoding=UTF-8', '-cp', "`"$jar`"", 'UjiBackupKt', 'layani', "`"$hp`"", "`"$catatan`"", "`"$asli`"", "`"$bat`"") -PassThru -NoNewWindow -RedirectStandardOutput $log -RedirectStandardError "$log.err"
    for ($i = 0; $i -lt 300 -and -not (Test-Path -LiteralPath "$bat.siap"); $i++) { Start-Sleep -Milliseconds 200 }
    if ($umum) {
        # Salinan umum: alamat belum diisi, jadi harus lewat alamat + kode 6 angka
        [IO.File]::Copy($asli, $bat, $true)
        $env:BERSIHKU_ALAMAT = '127.0.0.1:8765/' + (Get-Content -LiteralPath "$bat.kode" -Raw).Trim()
    }
    if ($sebelum) { & $sebelum }
    $t = [Diagnostics.Stopwatch]::StartNew()
    $keluar = & cmd.exe /d /c "`"$bat`"" 2>&1 | Out-String
    $script:kode = $LASTEXITCODE
    Write-Host $keluar
    if (-not $p.WaitForExit(20000)) { $p.Kill() }
    $script:server = Get-Content -LiteralPath $log -Raw
    Write-Host $script:server
    Get-Content -LiteralPath "$log.err" | Where-Object { $_ -notmatch 'Picked up' } | Write-Host
    Write-Host ("   {0:N1} detik" -f $t.Elapsed.TotalSeconds)
    Cek 'kode keluar 0' ($script:kode -eq 0) $script:kode
}
function Sidik($folder) {
    $h = @{}
    Get-ChildItem -LiteralPath $folder -Recurse -File -Force | ForEach-Object { $h[$_.FullName] = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash }
    return $h
}
function Cek-Lengkap {
    $dariHp = Sidik $hp
    $diLaptop = @{}
    (Sidik $tujuan).GetEnumerator() | ForEach-Object { $diLaptop[$_.Value] = $_.Key }
    $kurang = @($dariHp.GetEnumerator() | Where-Object { $_.Key -notmatch '\\\.|Stickers' -and -not $diLaptop.ContainsKey($_.Value) })
    Cek 'semua foto & video HP ada di laptop dan isinya sama' ($kurang.Count -eq 0) (($kurang | Select-Object -First 5 | ForEach-Object { $_.Key }) -join '; ')
    Cek 'tidak ada file sementara tertinggal' (-not (Test-Path -LiteralPath (Join-Path $tujuan '_sedang_disalin.tmp')))
}
function Isi { @(Get-ChildItem -LiteralPath $tujuan -Recurse -File -Force).Count }

& powershell.exe -NoProfile -Command '"PowerShell " + $PSVersionTable.PSVersion'
& java -cp $jar UjiBackupKt logika
if ($LASTEXITCODE -ne 0) { $script:salah++ }
& java '-Dfile.encoding=UTF-8' -cp $jar UjiBackupKt buat $hp

Jalan '1. Backup pertama' {
    $k = (Get-Content -LiteralPath (Join-Path $kerja 'BackupFoto (1).bat.kode') -Raw).Trim()
    $h = Invoke-WebRequest -UseBasicParsing "http://127.0.0.1:8765/$k"
    Cek 'halaman unduh terbuka' ($h.StatusCode -eq 200 -and $h.Content -match 'BackupFoto.bat')
    $b = Invoke-WebRequest -UseBasicParsing "http://127.0.0.1:8765/$k/BackupFoto.bat" -OutFile (Join-Path $kerja 'unduhan.bat') -PassThru
    Cek 'BackupFoto.bat bisa diunduh' ((Get-Item (Join-Path $kerja 'unduhan.bat')).Length -gt 10000)
    $tolak = 0; try { Invoke-WebRequest -UseBasicParsing 'http://127.0.0.1:8765/000000' | Out-Null } catch { $tolak = [int]$_.Exception.Response.StatusCode }
    Cek 'kode salah ditolak' ($tolak -eq 403) $tolak
    $tolak = 0; try { Invoke-WebRequest -UseBasicParsing 'http://127.0.0.1:8765/t/salah/daftar' | Out-Null } catch { $tolak = [int]$_.Exception.Response.StatusCode }
    Cek 'kunci salah ditolak' ($tolak -eq 403) $tolak
}
Cek-Lengkap
$awal = Isi
Cek 'jumlah file pas (kembar disalin sekali, stiker/status/thumbnail tidak ikut)' ($awal -eq 169) $awal
Cek 'hasil edit Galeri Samsung masuk folder Edit' (Test-Path -LiteralPath "$tujuan\Foto\Edit\Galeri Samsung\20240117_090000.jpg")
$satu = Get-Item -LiteralPath "$hp\DCIM\Camera\20240116_090000.mp4"
$dua = Get-Item -LiteralPath "$tujuan\Video\Kamera\2024\20240116_090000.mp4"
Cek 'tanggal file ikut tersalin' ([Math]::Abs(($satu.LastWriteTimeUtc - $dua.LastWriteTimeUtc).TotalSeconds) -lt 1)

Jalan '2. Dijalankan lagi: tidak ada yang disalin ulang'
Cek 'tidak mengirim apa pun' ($script:server -match 'salin=0 sudah=169' -and $script:server -match 'byte=0')

# Satu file hilang dari laptop, dan satu foto baru yang namanya sudah dipakai file lain milik user
Remove-Item -LiteralPath $dua.FullName
[IO.File]::WriteAllText("$tujuan\Foto\Kamera\2024\20240301_080000.jpg", 'file lain milik saya')
[IO.File]::WriteAllBytes("$hp\DCIM\Camera\20240301_080000.jpg", [byte[]](1..200))
Jalan '3. File hilang di laptop + nama sudah terpakai'
Cek-Lengkap
Cek 'hanya 2 file disalin' ($script:server -match 'salin=2 ')
Cek 'file milik user tidak ditimpa' ([IO.File]::ReadAllText("$tujuan\Foto\Kamera\2024\20240301_080000.jpg") -eq 'file lain milik saya')
Cek 'foto baru diberi nama (1)' (Test-Path -LiteralPath "$tujuan\Foto\Kamera\2024\20240301_080000 (1).jpg")

Remove-Item -LiteralPath $catatan
Jalan '4. BersihKu dipasang ulang (catatan hilang): cukup dicocokkan'
Cek 'tidak mengirim ulang' ($script:server -match 'byte=0')
Cek 'tidak ada file ganda' ((Isi) -eq ($awal + 2)) (Isi)
Jalan '4b. Catatan pulih'
Cek 'semua tercatat lagi' ($script:server -match 'salin=0 ')

Remove-Item -LiteralPath $tujuan, $catatan -Recurse
$env:UJI_PUTUS = '30000000'
$env:UJI_HAPUS = 'Download\lain\foto.jpg'
Jalan '5. WiFi putus di tengah video + ada file yang sudah dihapus dari HP'
$env:UJI_PUTUS = $null; $env:UJI_HAPUS = $null
Cek 'koneksi memang sempat putus' ($script:server -match 'koneksi diputus')
Cek-Lengkap

Remove-Item -LiteralPath $tujuan, $catatan, "$env:APPDATA\BersihKu" -Recurse
Jalan '6. Salinan umum: ketik alamat + kode' -umum
Cek-Lengkap
$env:BERSIHKU_ALAMAT = 'salah'
Jalan '7. Berikutnya: alamat & kunci sudah diingat' -umum
Cek 'tidak mengirim ulang' ($script:server -match 'byte=0')

# Seperti dipakai orang: tanpa mode uji, folder tujuan diketik (yang pertama sengaja salah)
Write-Host '== 8. Mode biasa dengan pertanyaan folder'
$env:BERSIHKU_UJI = $null; $env:BERSIHKU_TUJUAN = $null; $env:BERSIHKU_ALAMAT = $null
Remove-Item -LiteralPath $tujuan, $catatan -Recurse
$bat = Join-Path $kerja 'BackupFoto (1).bat'
Remove-Item "$bat*" -Force -ErrorAction SilentlyContinue
$p = Start-Process java -ArgumentList @('-Dfile.encoding=UTF-8', '-cp', "`"$jar`"", 'UjiBackupKt', 'layani', "`"$hp`"", "`"$catatan`"", "`"$asli`"", "`"$bat`"") -PassThru -NoNewWindow -RedirectStandardOutput (Join-Path $kerja 's8.txt') -RedirectStandardError (Join-Path $kerja 's8.err')
for ($i = 0; $i -lt 300 -and -not (Test-Path -LiteralPath "$bat.siap"); $i++) { Start-Sleep -Milliseconds 200 }
[IO.File]::WriteAllText("$kerja\jawab.txt", "folder asal`r`n`"$tujuan`"`r`n`r`n`r`n")
$q = Start-Process cmd.exe -ArgumentList '/d', '/c', "`"`"$bat`"`"" -PassThru -NoNewWindow -RedirectStandardInput "$kerja\jawab.txt" -RedirectStandardOutput "$kerja\layar.txt"
if (-not $q.WaitForExit(120000)) { $q.Kill() }
$keluar = Get-Content -LiteralPath "$kerja\layar.txt" -Raw
Write-Host $keluar
Cek 'folder salah ditolak lalu ditanya lagi' ($keluar -match 'tidak bisa dipakai')
Cek 'selesai' ($keluar -match 'SELESAI')
Cek-Lengkap
if (-not $p.WaitForExit(20000)) { $p.Kill() }

# Apakah antivirus Windows mencurigai file ini?
$mp = Join-Path $env:ProgramFiles 'Windows Defender\MpCmdRun.exe'
if (Test-Path $mp) {
    $hasil = & $mp -Scan -ScanType 3 -File $bat -DisableRemediation 2>&1 | Out-String
    Write-Host $hasil
    Cek 'Windows Defender tidak mencurigai BackupFoto.bat' ($hasil -notmatch 'found [1-9]|Threat ')
}

if ($script:salah -gt 0) { Write-Host "$($script:salah) pemeriksaan gagal" -ForegroundColor Red; exit 1 }
Write-Host 'SEMUA LULUS'
exit 0
