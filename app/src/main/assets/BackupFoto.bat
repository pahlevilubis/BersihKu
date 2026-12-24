<# :
@echo off
setlocal
title Backup Foto - BersihKu
set "BK_FILE=%~f0"
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -Command "$s=[IO.File]::ReadAllText($env:BK_FILE); . ([ScriptBlock]::Create($s))"
set "BK_KODE=%errorlevel%"
if not defined BERSIHKU_UJI pause
exit /b %BK_KODE%
#>

# BackupFoto.bat - pasangan aplikasi BersihKu di HP.
# Menyalin foto & video dari HP ke laptop lewat WiFi rumah atau kabel USB.
# File ini hanya MENAMBAH file di folder tujuan: tidak pernah menghapus atau menimpa file yang sudah ada.

$ErrorActionPreference = 'Stop'
$alamatBawaan = '__ALAMAT__'
$kunciBawaan  = '__KUNCI__'
$uji = [bool]$env:BERSIHKU_UJI

[Net.ServicePointManager]::Expect100Continue = $false
[Net.ServicePointManager]::UseNagleAlgorithm = $false
$utf8 = New-Object Text.UTF8Encoding($false)

function Tulis([string]$teks, [string]$warna = 'Gray') { Write-Host $teks -ForegroundColor $warna }

function Ukuran([double]$b) {
    if ($b -ge 1e9) { return ('{0:N1} GB' -f ($b / 1e9)) }
    if ($b -ge 1e6) { return ('{0:N0} MB' -f ($b / 1e6)) }
    return ('{0:N0} KB' -f ($b / 1e3))
}

function Lama([double]$detik) {
    if ($detik -ge 3600) { return ('{0} jam {1} mnt' -f [int][Math]::Floor($detik / 3600), [int][Math]::Floor(($detik % 3600) / 60)) }
    if ($detik -ge 60) { return ('{0} mnt' -f [int][Math]::Ceiling($detik / 60)) }
    return ('{0} dtk' -f [int][Math]::Ceiling($detik))
}

# Laptop jangan tidur selama menyalin, dan klik di jendela ini jangan sampai membuat proses berhenti sementara.
function Jaga-Laptop([bool]$nyala) {
    if ($uji) { return }
    try {
        if (-not ('BersihKu.Jendela' -as [type])) {
            Add-Type -Namespace BersihKu -Name Jendela -MemberDefinition (
                '[DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint f);' +
                '[DllImport("kernel32.dll")] public static extern IntPtr GetStdHandle(int n);' +
                '[DllImport("kernel32.dll")] public static extern bool GetConsoleMode(IntPtr h, out uint m);' +
                '[DllImport("kernel32.dll")] public static extern bool SetConsoleMode(IntPtr h, uint m);')
        }
        if ($nyala) {
            [void][BersihKu.Jendela]::SetThreadExecutionState([uint32]2147483649)
            $h = [BersihKu.Jendela]::GetStdHandle(-10)
            [uint32]$m = 0
            if ([BersihKu.Jendela]::GetConsoleMode($h, [ref]$m)) {
                [void][BersihKu.Jendela]::SetConsoleMode($h, [uint32](($m -band 0xFFFFFFBF) -bor 0x80))
            }
        } else {
            [void][BersihKu.Jendela]::SetThreadExecutionState([uint32]2147483648)
        }
    } catch { }
}

# ---------- Simpanan (alamat HP, kunci, dan folder tujuan terakhir) ----------

$folderSimpan = Join-Path $env:APPDATA 'BersihKu'
$fileSimpan = Join-Path $folderSimpan 'backup-foto.txt'
$simpan = @{ alamat = ''; kunci = ''; tujuan = '' }
if ([IO.File]::Exists($fileSimpan)) {
    foreach ($b in [IO.File]::ReadAllLines($fileSimpan, $utf8)) {
        $i = $b.IndexOf('=')
        if ($i -gt 0) { $simpan[$b.Substring(0, $i)] = $b.Substring($i + 1) }
    }
}
function Simpan-Catatan {
    try {
        [void][IO.Directory]::CreateDirectory($folderSimpan)
        [IO.File]::WriteAllLines($fileSimpan, [string[]]($simpan.Keys | ForEach-Object { $_ + '=' + $simpan[$_] }), $utf8)
    } catch { }
}

# ---------- Bicara dengan HP ----------

function Buka-HP([string]$url, $isi, [int]$batasDetik) {
    $r = [Net.HttpWebRequest][Net.WebRequest]::Create($url)
    $r.Proxy = $null
    $r.Timeout = $batasDetik * 1000
    $r.ReadWriteTimeout = 60000
    if ($null -ne $isi) {
        [byte[]]$b = $utf8.GetBytes([string]$isi)
        $r.Method = 'POST'
        $r.ContentLength = $b.Length
        $k = $r.GetRequestStream()
        $k.Write($b, 0, $b.Length)
        $k.Close()
    }
    return $r.GetResponse()
}

function Tanya-HP([string]$url, $isi = $null, [int]$batasDetik = 900) {
    $j = Buka-HP $url $isi $batasDetik
    try {
        $baca = New-Object IO.StreamReader($j.GetResponseStream(), $utf8)
        return $baca.ReadToEnd()
    } finally { $j.Close() }
}

# Jawaban HP kalau menolak (404, 409, ...); 0 = koneksinya yang bermasalah
function Kode-Tolak($kesalahan) {
    $e = $kesalahan.Exception
    while ($null -ne $e) {
        if ($e -is [Net.WebException]) {
            if ($null -ne $e.Response) {
                $k = [int]$e.Response.StatusCode
                $e.Response.Close()
                return $k
            }
            return 0
        }
        $e = $e.InnerException
    }
    return 0
}

function Coba-Sambung([string]$alamat, [string]$kunci) {
    if (-not $alamat -or -not $kunci) { return $null }
    foreach ($a in $alamat.Split(',')) {
        $a = $a.Trim()
        if (-not $a) { continue }
        try {
            $t = Tanya-HP ('http://' + $a + '/t/' + $kunci + '/halo?laptop=' + [Uri]::EscapeDataString($env:COMPUTERNAME)) $null 5
            if ($t.StartsWith('BERSIHKU ')) {
                return @{ alamat = $a; kunci = $kunci; hp = $t.Substring($t.IndexOf("`n") + 1).Trim() }
            }
        } catch { }
    }
    return $null
}

function Sambung-HP {
    if (-not $alamatBawaan.StartsWith('__')) {
        $s = Coba-Sambung $alamatBawaan $kunciBawaan
        if ($s) { return $s }
    }
    $s = Coba-Sambung $simpan.alamat $simpan.kunci
    if ($s) { return $s }
    $kunciTahu = @($kunciBawaan, $simpan.kunci) | Where-Object { $_ -and -not $_.StartsWith('__') }
    while ($true) {
        Tulis ''
        Tulis 'Di HP: buka BersihKu > Backup foto & video ke laptop > Mulai Backup.' 'Yellow'
        Tulis 'Pastikan HP dan laptop memakai WiFi yang sama (atau kabel USB dengan Penambatan USB menyala).'
        if ($uji) { $ketik = $env:BERSIHKU_ALAMAT } else { $ketik = Read-Host 'Ketik alamat yang tampil di HP' }
        if ($ketik -match '^\s*(?:https?://)?(\d+\.\d+\.\d+\.\d+)(?::(\d+))?(?:/(\d{6}))?') {
            $port = '8765'
            if ($Matches[2]) { $port = $Matches[2] }
            $a = $Matches[1] + ':' + $port
            $kode = $Matches[3]
            foreach ($k in $kunciTahu) {
                $s = Coba-Sambung $a $k
                if ($s) { return $s }
            }
            if ($kode) {
                try {
                    $k = (Tanya-HP ('http://' + $a + '/' + $kode + '/kunci') $null 8).Trim()
                    $s = Coba-Sambung $a $k
                    if ($s) { return $s }
                } catch {
                    if ((Kode-Tolak $_) -eq 403) { Tulis 'Kode 6 angkanya tidak cocok. Cek lagi di layar HP.' 'Red' }
                    else { Tulis 'HP belum bisa dihubungi. Cek WiFi-nya, dan pastikan BersihKu masih menunggu.' 'Red' }
                }
            } else { Tulis 'Ketik alamat lengkap dengan 6 angka di belakangnya, contoh: 192.168.1.5:8765/123456' 'Red' }
        } else { Tulis 'Alamatnya belum benar. Contoh: 192.168.1.5:8765/123456' 'Red' }
        if ($uji) { throw 'Tidak bisa tersambung (mode uji)' }
    }
}

# Koneksi putus di tengah jalan: tunggu sampai 10 menit
function Tunggu-HP {
    Tulis ''
    Tulis 'Koneksi ke HP terputus. Mencoba menyambung lagi...' 'Yellow'
    $sampai = [DateTime]::UtcNow.AddMinutes(10)
    while ([DateTime]::UtcNow -lt $sampai) {
        $s = Coba-Sambung ($hp.alamat + ',' + $alamatSemua) $hp.kunci
        if ($s) {
            $script:hp = $s
            $script:pangkal = 'http://' + $s.alamat + '/t/' + $s.kunci + '/'
            Tulis 'Tersambung lagi, lanjut.' 'Green'
            return
        }
        Start-Sleep -Seconds 3
    }
    throw 'PUTUS'
}

# ---------- Folder tujuan ----------

function Sisa-Ruang([string]$folder) {
    try { return (New-Object IO.DriveInfo([IO.Path]::GetPathRoot($folder))).AvailableFreeSpace } catch { return [long]-1 }
}

function Pilih-Tujuan {
    if ($env:BERSIHKU_TUJUAN) { return $env:BERSIHKU_TUJUAN }
    $drive = @([IO.DriveInfo]::GetDrives() | Where-Object { $_.IsReady -and ($_.DriveType -eq 'Fixed' -or $_.DriveType -eq 'Removable') } |
        Sort-Object AvailableFreeSpace -Descending)
    $usul = ''
    if ($simpan.tujuan -and [IO.Directory]::Exists($simpan.tujuan)) { $usul = $simpan.tujuan }
    else {
        $tetap = @($drive | Where-Object { $_.DriveType -eq 'Fixed' })
        if ($tetap.Count -gt 0) { $usul = Join-Path $tetap[0].Name 'Backup Foto HP' }
    }
    Tulis ''
    Tulis 'Drive di laptop ini:'
    foreach ($d in $drive) { Tulis ('  {0}  sisa {1}  {2}' -f $d.Name, (Ukuran $d.AvailableFreeSpace), $d.VolumeLabel) }
    while ($true) {
        Tulis ''
        Tulis 'Simpan ke:' 'Yellow'
        Tulis ('  ' + $usul) 'White'
        $j = (Read-Host 'Tekan Enter kalau setuju, atau ketik drive/folder lain (contoh D: atau E:\Foto)').Trim().Trim('"')
        if (-not $j) { $j = $usul }
        if ($j -match '^[A-Za-z]:?\\?$') { $j = $j.Substring(0, 1).ToUpper() + ':\Backup Foto HP' }
        try {
            if (-not [IO.Path]::IsPathRooted($j)) { throw 'x' }
            $j = [IO.Path]::GetFullPath($j)
            [void][IO.Directory]::CreateDirectory($j)
            return $j
        } catch { Tulis 'Folder itu tidak bisa dipakai. Coba yang lain.' 'Red' }
    }
}

# ---------- Menyalin ----------

function Sidik-File([string]$lokasi) {
    $h = Buat-Sidik
    $f = New-Object IO.FileStream($lokasi, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read, 1048576)
    try { return [BitConverter]::ToString($h.ComputeHash($f)).Replace('-', '').ToLower() } finally { $f.Close(); $h.Dispose() }
}

function Buat-Sidik {
    try { return New-Object Security.Cryptography.SHA256Cng } catch { return [Security.Cryptography.SHA256]::Create() }
}

$script:terakhirTampil = [DateTime]::MinValue
function Tampil-Maju([bool]$paksa = $false) {
    $kini = [DateTime]::UtcNow
    if (-not $paksa -and ($kini - $script:terakhirTampil).TotalMilliseconds -lt 400) { return }
    $script:terakhirTampil = $kini
    $persen = 100
    if ($totalByte -gt 0) { $persen = [Math]::Min(100, [Math]::Floor($script:byteMaju * 100 / $totalByte)) }
    $jalan = ($kini - $mulai).TotalSeconds
    $cepat = 0
    if ($jalan -gt 1) { $cepat = $script:byteTerima / $jalan }
    $sisa = ''
    if ($cepat -gt 0 -and $totalByte -gt $script:byteMaju) { $sisa = '  sisa ' + (Lama (($totalByte - $script:byteMaju) / $cepat)) }
    $kotak = [int][Math]::Floor($persen / 5)
    $t = ('[{0}{1}] {2}%  {3:N0}/{4:N0} file  {5} dari {6}  {7}/dtk{8}' -f ('#' * $kotak), ('.' * (20 - $kotak)), $persen,
        $script:fileMaju, $totalFile, (Ukuran $script:byteMaju), (Ukuran $totalByte), (Ukuran $cepat), $sisa)
    if ($uji) { if ($paksa) { Tulis $t }; return }
    $lebar = 100
    try { $lebar = [Console]::WindowWidth - 1 } catch { }
    if ($t.Length -gt $lebar) { $t = $t.Substring(0, $lebar) }
    Write-Host ("`r" + $t.PadRight($lebar)) -NoNewline -ForegroundColor Cyan
}

function Lapor-Aman($f, [string]$sidik, [string]$jalur) {
    # $true = HP memastikan isinya sama persis
    try {
        [void](Tanya-HP ($pangkal + 'aman/' + $f.id) ($sidik + "`n" + $jalur))
        return $true
    } catch {
        if ((Kode-Tolak $_) -eq 409) { return $false }
        throw
    }
}

# Hasil: 'ada' (sudah ada di laptop), 'salin' (baru disalin), 'lewat' (sudah dihapus dari HP)
function Ambil-Satu($f) {
    $titik = $f.jalur.LastIndexOf('.')
    if ($titik -le $f.jalur.LastIndexOf('/')) { $titik = $f.jalur.Length }
    $depan = $f.jalur.Substring(0, $titik)
    $akhir = $f.jalur.Substring($titik)

    # Nama yang sudah dipakai file lain tidak ditimpa: pakai "nama (1).jpg", dan seterusnya
    $n = 0
    while ($true) {
        $jalur = $f.jalur
        if ($n -gt 0) { $jalur = $depan + ' (' + $n + ')' + $akhir }
        $lokasi = [IO.Path]::Combine($tujuan, $jalur.Replace('/', '\'))
        if (-not [IO.File]::Exists($lokasi) -and -not [IO.Directory]::Exists($lokasi)) { break }
        if ([IO.File]::Exists($lokasi) -and (New-Object IO.FileInfo($lokasi)).Length -eq $f.ukuran) {
            if (Lapor-Aman $f (Sidik-File $lokasi) $jalur) { return 'ada' }
        }
        $n++
    }
    [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($lokasi))

    for ($coba = 1; $coba -le 3; $coba++) {
        $h = Buat-Sidik
        $j = $null; $masuk = $null; $keluar = $null
        [long]$terima = 0
        $utuh = $false
        try {
            $j = Buka-HP ($pangkal + 'file/' + $f.id) $null 60
            [long]$panjang = $j.ContentLength
            $masuk = $j.GetResponseStream()
            try { $keluar = New-Object IO.FileStream($sementara, [IO.FileMode]::Create, [IO.FileAccess]::Write, [IO.FileShare]::None, 1048576) }
            catch { throw (New-Object InvalidOperationException('TULIS: ' + $_.Exception.GetBaseException().Message)) }
            while ($true) {
                try { $baca = $masuk.Read($wadah, 0, $wadah.Length) }
                catch { throw (New-Object Net.WebException('Kiriman terputus')) }
                if ($baca -le 0) { break }
                try { $keluar.Write($wadah, 0, $baca) }
                catch { throw (New-Object InvalidOperationException('TULIS: ' + $_.Exception.GetBaseException().Message)) }
                [void]$h.TransformBlock($wadah, 0, $baca, $null, 0)
                $terima += $baca
                $script:byteMaju += $baca
                $script:byteTerima += $baca
                Tampil-Maju
            }
            [void]$h.TransformFinalBlock($wadah, 0, 0)
            if ($terima -ne $panjang) { throw (New-Object Net.WebException('Kiriman terpotong')) }
            try { $keluar.Close(); $keluar = $null }
            catch { throw (New-Object InvalidOperationException('TULIS: ' + $_.Exception.GetBaseException().Message)) }
            $utuh = $true
        } finally {
            if (-not $utuh) { $script:byteMaju -= $terima }
            if ($null -ne $keluar) { try { $keluar.Close() } catch { } }
            if ($null -ne $masuk) { try { $masuk.Close() } catch { } }
            if ($null -ne $j) { $j.Close() }
        }
        $sidik = [BitConverter]::ToString($h.Hash).Replace('-', '').ToLower()
        $h.Dispose()
        try {
            $waktu = [DateTimeOffset]::FromUnixTimeMilliseconds($f.waktu).UtcDateTime
            [IO.File]::SetCreationTimeUtc($sementara, $waktu)
            [IO.File]::SetLastWriteTimeUtc($sementara, $waktu)
        } catch { }
        [IO.File]::Move($sementara, $lokasi)
        if ((New-Object IO.FileInfo($lokasi)).Length -eq $terima -and (Lapor-Aman $f $sidik $jalur)) { return 'salin' }
        # Tidak sama dengan yang di HP: buang salinan yang barusan dibuat ini, lalu ambil ulang
        [IO.File]::Delete($lokasi)
        $script:byteMaju -= $terima
    }
    throw 'Isi file tidak cocok setelah 3 kali dicoba'
}

# ---------- Mulai ----------

$kode = 0
$sementara = $null
try {
    Tulis ''
    Tulis '  BACKUP FOTO & VIDEO - BersihKu' 'Green'
    Tulis '  ------------------------------' 'Green'
    Tulis 'Mencari HP...'
    $hp = Sambung-HP
    $alamatSemua = $alamatBawaan
    if ($alamatSemua.StartsWith('__')) { $alamatSemua = $hp.alamat }
    $pangkal = 'http://' + $hp.alamat + '/t/' + $hp.kunci + '/'
    Tulis ('Tersambung ke ' + $hp.hp) 'Green'
    $simpan.alamat = $hp.alamat
    $simpan.kunci = $hp.kunci
    Simpan-Catatan

    $daftar = New-Object Collections.ArrayList
    foreach ($b in (Tanya-HP ($pangkal + 'daftar')).Split("`n")) {
        $k = $b.Split("`t")
        if ($k.Length -ne 5) { continue }
        [void]$daftar.Add([pscustomobject]@{ id = [int]$k[0]; ukuran = [long]$k[1]; waktu = [long]$k[2]; aman = ($k[3] -eq '1'); jalur = $k[4] })
    }

    while ($true) {
        $tujuan = Pilih-Tujuan
        [void][IO.Directory]::CreateDirectory($tujuan)
        $antre = New-Object Collections.ArrayList
        $hilang = New-Object Collections.ArrayList
        [long]$totalByte = 0
        [long]$perlu = 0
        $sudah = 0
        foreach ($f in $daftar) {
            $i = New-Object IO.FileInfo([IO.Path]::Combine($tujuan, $f.jalur.Replace('/', '\')))
            $ada = $i.Exists -and $i.Length -eq $f.ukuran
            if ($f.aman -and $ada) { $sudah++; continue }
            if ($f.aman) { [void]$hilang.Add($f.id) }
            [void]$antre.Add($f)
            $totalByte += $f.ukuran
            if (-not $ada) { $perlu += $f.ukuran }
        }
        $sisa = Sisa-Ruang $tujuan
        if ($sisa -lt 0 -or $sisa -gt ($perlu + 500MB)) { break }
        Tulis ('Ruang di ' + $tujuan + ' kurang: butuh ' + (Ukuran $perlu) + ', sisa ' + (Ukuran $sisa) + '. Pilih drive lain.') 'Red'
        if ($env:BERSIHKU_TUJUAN) { throw 'Ruang kurang' }
    }
    $simpan.tujuan = $tujuan
    Simpan-Catatan
    if ($hilang.Count -gt 0) { [void](Tanya-HP ($pangkal + 'hilang') ($hilang -join "`n")) }
    $totalFile = $antre.Count
    [void](Tanya-HP ($pangkal + 'rencana') ("$totalFile`n$totalByte`n$sudah"))

    Tulis ''
    Tulis ('Folder tujuan : ' + $tujuan) 'White'
    Tulis ('Sudah ada     : {0:N0} file' -f $sudah)
    Tulis ('Akan disalin  : {0:N0} file, {1}' -f $totalFile, (Ukuran $totalByte))
    Tulis 'Jendela ini jangan ditutup sampai selesai. Kalau terputus, jalankan lagi: lanjut dari yang tadi.'
    Tulis ''

    Jaga-Laptop $true
    $sementara = Join-Path $tujuan '_sedang_disalin.tmp'
    $wadah = New-Object byte[] 1048576
    $mulai = [DateTime]::UtcNow
    [long]$script:byteMaju = 0
    [long]$script:byteTerima = 0
    $script:fileMaju = 0
    $baru = 0; $cocok = 0; $lewat = 0
    $gagal = New-Object Collections.ArrayList

    foreach ($f in $antre) {
        $awal = $script:byteMaju
        $putus = 0
        while ($true) {
            try {
                switch (Ambil-Satu $f) { 'salin' { $baru++ } 'ada' { $cocok++ } }
                break
            } catch {
                $salah = $_
                $pesan = $salah.Exception.GetBaseException().Message
                if ($pesan -like 'TULIS:*') {
                    if ((Sisa-Ruang $tujuan) -ge 0 -and (Sisa-Ruang $tujuan) -lt 50MB) { throw 'Drive tujuan sudah penuh.' }
                    [void]$gagal.Add($f.jalur + ' - ' + $pesan.Substring(6).Trim())
                    break
                }
                $e = $salah.Exception
                $jaringan = $false
                while ($null -ne $e) {
                    if ($e -is [Net.WebException] -or $e -is [Net.Sockets.SocketException]) { $jaringan = $true }
                    $e = $e.InnerException
                }
                if (-not $jaringan) { [void]$gagal.Add($f.jalur + ' - ' + $pesan); break }
                $tolak = Kode-Tolak $salah
                if ($tolak -eq 404) { $lewat++; break }
                if ($tolak -ne 0) { [void]$gagal.Add($f.jalur + ' - ditolak HP (' + $tolak + ')'); break }
                $putus++
                if ($putus -gt 5) { [void]$gagal.Add($f.jalur + ' - koneksi terus terputus di file ini'); break }
                Tunggu-HP
            }
        }
        $script:byteMaju = $awal + $f.ukuran
        $script:fileMaju++
        Tampil-Maju
    }
    Tampil-Maju $true

    try { [void](Tanya-HP ($pangkal + 'selesai?gagal=' + $gagal.Count) $null 15) } catch { }

    Tulis ''
    Tulis ''
    if ($gagal.Count -eq 0) { Tulis 'SELESAI. Semua foto & video sudah utuh di laptop.' 'Green' }
    else { Tulis ('Selesai, tapi {0:N0} file gagal. Jalankan lagi untuk mencoba ulang.' -f $gagal.Count) 'Yellow' }
    Tulis ('  Baru disalin   : {0:N0} file' -f $baru)
    Tulis ('  Sudah ada      : {0:N0} file' -f ($sudah + $cocok))
    if ($lewat -gt 0) { Tulis ('  Sudah dihapus dari HP : {0:N0} file' -f $lewat) }
    foreach ($g in ($gagal | Select-Object -First 10)) { Tulis ('  GAGAL: ' + $g) 'Red' }
    if ($gagal.Count -gt 0) { $kode = 2 }
    Tulis ('  Folder         : ' + $tujuan) 'White'
    Tulis ''
    Tulis 'Sekarang di HP: ketuk "Bersihkan dari HP" untuk menghapus yang sudah aman di laptop.' 'Yellow'
    if (-not $uji) { Start-Process explorer.exe ('"' + $tujuan + '"') }
} catch {
    $kode = 1
    $pesan = $_.Exception.GetBaseException().Message
    Tulis ''
    if ($pesan -eq 'PUTUS') {
        Tulis 'HP tidak bisa dihubungi lagi. File yang sudah tersalin tetap aman.' 'Red'
        Tulis 'Tekan Mulai Backup lagi di HP, lalu jalankan file ini lagi: lanjut dari yang tadi.' 'Yellow'
    } else {
        Tulis ('Berhenti: ' + $pesan) 'Red'
        Tulis 'File yang sudah tersalin tetap aman. Jalankan lagi untuk melanjutkan.' 'Yellow'
        if ($uji) { Tulis $_.ScriptStackTrace }
    }
} finally {
    Jaga-Laptop $false
    if ($sementara) { try { [IO.File]::Delete($sementara) } catch { } }
}
exit $kode
