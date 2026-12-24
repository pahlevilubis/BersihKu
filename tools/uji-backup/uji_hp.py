#!/usr/bin/env python3
"""Uji menu Backup di emulator Android: izin, layar, isi file (termasuk lokasi GPS), dan bersihkan dari HP."""
import hashlib, http.client, os, re, subprocess, sys, time, xml.etree.ElementTree as ET
import piexif
from PIL import Image, ImageDraw

OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
PKG = 'com.bersihku.app'
salah = 0

def adb(*a, check=True, raw=False):
    r = subprocess.run(['adb', *a], capture_output=True)
    if check and r.returncode: print('adb', a, r.stderr.decode(errors='replace'))
    return r.stdout if raw else r.stdout.decode(errors='replace')

def sh(c): return adb('shell', c)

def cek(apa, ok, info=''):
    global salah
    print(('  ok    ' if ok else '  SALAH ') + apa, '' if ok else info, flush=True)
    if not ok: salah += 1

def foto(nama):
    time.sleep(1.2)
    open(f'{OUT}/{nama}.png', 'wb').write(adb('exec-out', 'screencap', '-p', raw=True))

def layar():
    for _ in range(6):
        sh('uiautomator dump /data/local/tmp/ui.xml')
        x = adb('exec-out', 'cat', '/data/local/tmp/ui.xml', raw=True)
        try: return ET.fromstring(x)
        except ET.ParseError: time.sleep(1)
    return ET.Element('kosong')

def teks(): return [n.get('text') or n.get('content-desc') or '' for n in layar().iter('node')]

def cari(pola, tunggu=20):
    akhir = time.time() + tunggu
    while time.time() < akhir:
        for n in layar().iter('node'):
            for t in (n.get('text'), n.get('content-desc')):
                if t and re.search(pola, t):
                    a = list(map(int, re.findall(r'\d+', n.get('bounds'))))
                    return t, ((a[0] + a[2]) // 2, (a[1] + a[3]) // 2)
        time.sleep(1)
    return None

def ketuk(pola, tunggu=20):
    c = cari(pola, tunggu)
    if not c:
        print('  tidak ketemu:', pola, [t for t in teks() if t][:40]); return False
    sh('input tap %d %d' % c[1]); time.sleep(1); return True

# ---------- isi HP ----------
os.makedirs('hp', exist_ok=True)
asal = {}
def buat(rel, warna, gps=False, ukuran=(1600, 1200)):
    p = 'hp/' + rel; os.makedirs(os.path.dirname(p), exist_ok=True)
    im = Image.new('RGB', ukuran, warna); d = ImageDraw.Draw(im)
    for i in range(0, ukuran[0], 40): d.line((i, 0, ukuran[0] - i, ukuran[1]), fill=(255, 255, 255), width=3)
    ex = {'0th': {piexif.ImageIFD.Make: b'samsung', piexif.ImageIFD.Model: b'SM-G998B'}}
    if gps: ex['GPS'] = {1: b'S', 2: ((6, 1), (12, 1), (3123, 100)), 3: b'E', 4: ((106, 1), (49, 1), (1234, 100))}
    im.save(p, quality=92, exif=piexif.dump(ex)); asal[rel] = p
WA = 'Android/media/com.whatsapp/WhatsApp/Media'
for i in range(1, 25): buat(f'DCIM/Camera/20250{1 + i % 9}15_1010{i:02d}.jpg', (i * 9, 120, 200 - i * 6), gps=True)
for i in range(1, 16): buat(f'{WA}/WhatsApp Images/IMG-20250203-WA{i:04d}.jpg', (30, i * 14, 90), ukuran=(1000, 1300))
for i in range(1, 6): buat(f'DCIM/Screenshots/Screenshot_2025031{i}-101010_Chrome.jpg', (90, 60, i * 40), ukuran=(1080, 2300))
buat('Pictures/SinemaKu/hasil.jpg', (200, 120, 20))
buat('Download/brosur.jpg', (20, 120, 120))
subprocess.run('ffmpeg -loglevel error -y -f lavfi -i testsrc=duration=8:size=1280x720:rate=30 -b:v 12M -metadata location=-06.2000+106.8000/ hp/v.mp4', shell=True, check=True)
os.replace('hp/v.mp4', 'hp/DCIM/Camera/20250401_120000.mp4'); asal['DCIM/Camera/20250401_120000.mp4'] = 'hp/DCIM/Camera/20250401_120000.mp4'
os.makedirs(f'hp/{WA}/WhatsApp Images/Sent', exist_ok=True)
kembar = f'{WA}/WhatsApp Images/Sent/IMG-20250204-WA0001.jpg'
subprocess.run(['cp', asal['DCIM/Camera/20250215_101001.jpg'], 'hp/' + kembar], check=True)
adb('push', 'hp/.', '/sdcard/')
sh('content call --uri content://media --method scan_volume --arg external_primary')
sidik = {k: hashlib.sha256(open(p, 'rb').read()).hexdigest() for k, p in asal.items()}

# ---------- buka aplikasi ----------
print(sh('getprop ro.build.version.release').strip(), 'android')
print(adb('install', '-r', sys.argv[2]))
sh('logcat -c')
sh(f'appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow')
sh(f'am start -W -n {PKG}/.MainActivity')
cek('halaman utama terbuka', cari('Backup foto & video ke laptop') is not None)
foto('1-utama')
ketuk('Backup foto & video ke laptop')
cek('foto & video ditemukan', cari(r'^47 foto & video', 40) is not None, teks())
foto('2-pilih')
ketuk('^Mulai Backup$')
time.sleep(2); foto('3-izin')
for _ in range(4):
    if not cari(r'(?i)^(allow all|allow|izinkan|izinkan semua)$', 6): break
    ketuk(r'(?i)^(allow all|allow|izinkan|izinkan semua)$', 6)
cek('izin lokasi foto diberikan lewat dialog', 'ACCESS_MEDIA_LOCATION: granted=true' in sh(f'dumpsys package {PKG}'))
al = cari(r'^\d+\.\d+\.\d+\.\d+:\d+/\d{6}$', 25)
foto('4-menunggu')
cek('alamat dan kode tampil', al is not None, teks())
if not al:
    print(sh('logcat -d -b crash -b main *:E | tail -60')); sys.exit(1)
_, port, kode = re.match(r'(.+):(\d+)/(\d+)', al[0]).groups()
cek('layanan latar depan jalan', 'BackupService' in sh('dumpsys activity services ' + PKG))
adb('forward', 'tcp:8765', 'tcp:' + port)

# ---------- pura-pura jadi laptop ----------
c = http.client.HTTPConnection('127.0.0.1', 8765, timeout=60)
def minta(p, isi=None):
    c.request('GET' if isi is None else 'POST', p, isi); r = c.getresponse(); return r.status, r.read()
s, b = minta(f'/{kode}'); cek('halaman laptop', s == 200 and b'BackupFoto.bat' in b)
s, b = minta(f'/{kode}/BackupFoto.bat')
cek('BackupFoto.bat terisi alamat & kunci', s == 200 and b'__' not in b.split(b'function')[0].replace(b"'__", b'') and b'\r\n' in b, b[:300])
kunci = minta(f'/{kode}/kunci')[1].decode()
T = f'/t/{kunci}/'
print(minta(T + 'halo?laptop=ALIENWARE'))
daftar = [l.split('\t') for l in minta(T + 'daftar')[1].decode().splitlines()]
minta(T + 'rencana', f'{len(daftar)}\n{sum(int(r[1]) for r in daftar)}\n0'.encode())
beda = []
ada = set(sidik.values()); n = 0
for r in daftar:
    s, b = minta(T + 'file/' + r[0])
    h = hashlib.sha256(b).hexdigest()
    if h not in ada: beda.append(r[4])
    if minta(T + 'aman/' + r[0], f'{h}\n{r[4]}'.encode())[0] != 200: beda.append('aman ' + r[4])
    n += 1
    if n == len(daftar) // 2:
        sh('input keyevent KEYCODE_SLEEP'); time.sleep(3)
        cek('tetap jalan saat layar mati', minta(T + 'halo?laptop=ALIENWARE')[0] == 200)
        sh('input keyevent KEYCODE_WAKEUP'); sh('wm dismiss-keyguard'); time.sleep(1); foto('5-menyalin')
cek('isi semua file sama persis dengan aslinya (GPS ikut)', not beda, beda)
minta(T + 'selesai?gagal=0')
cek('layar selesai', cari('^Backup selesai$', 15) is not None, teks())
cek('kartu bilang semuanya sudah ada', any('Semuanya sudah ada di laptop' == t for t in teks()), teks())
foto('6-selesai')

# ---------- bersihkan ----------
ketuk('^Bersihkan dari HP$')
cek('daftar yang aman terbuka', cari(r'^Sudah aman di laptop$') is not None)
foto('7-bersihkan')
# Satu file berubah setelah dibackup: tidak boleh ikut terhapus
sh('echo tambahan >> /sdcard/Download/brosur.jpg')
ketuk('^Pilih semua$'); foto('8-dipilih')
ketuk('^Hapus$'); time.sleep(1); foto('9-konfirmasi')
sh('true'); d = [n for n in layar().iter('node') if n.get('text') == 'Hapus']
a = list(map(int, re.findall(r'\d+', d[-1].get('bounds')))); sh('input tap %d %d' % ((a[0] + a[2]) // 2, (a[1] + a[3]) // 2))
time.sleep(4); foto('10-sesudah')
sisa = sh("find /sdcard/DCIM /sdcard/Download /sdcard/Pictures /sdcard/Android/media -type f \\( -name '*.jpg' -o -name '*.mp4' \\) 2>/dev/null | grep -v thumbnails").split('\n')
sisa = [x for x in sisa if x.strip()]
cek('hanya file yang berubah yang tertinggal di HP', [x.split('/')[-1] for x in sisa] == ['brosur.jpg'], sisa)
cek('file yang dihapus masih ada di Tempat Sampah', int(sh('ls /sdcard/.BersihKu_Sampah | wc -l')) == 47)
mati = sh('logcat -d -b crash')
cek('tidak ada crash', PKG not in mati, mati[-3000:])
print('GAGAL' if salah else 'SEMUA LULUS'); sys.exit(1 if salah else 0)
