# Changelog — Savarez Monitor

## v3.5.0 (2027-01-01)
- **Baterai Server ThinkPad (`BAT1`):** Kartu baru di Overview menampilkan persentase %, bar level baterai, status daya (`AC Connected` / `Discharging W`), dan indikator warna.
- **Suhu SSD (`smartctl`):** Badge suhu berwarna (hijau `<45°C`, kuning `45–55°C`, merah `>55°C`) di pojok kanan kartu `OS Disk (/)` & `Backup Disk (/mnt/backup)`.
- **Alert Otomatis Baru:** Peringatan muncul di banner atas jika baterai `< 25%` saat discharging atau suhu SSD `> 55°C`.

## v3.4.0 (2027-01-01)
- **Smart Wave Disk Bar:** Gelombang progres di kartu `OS Disk` & `Backup Disk` mengalir saat SSD aktif (`read/write > 1 KB/s`) dan diam halus saat idle agar makin hemat baterai.
- **Indikator Aktivitas Read/Write SSD:** Dot indikator & warna teks `R/W` otomatis menyala **hijau** saat membaca (*read*) dan **kuning** saat menulis (*write*) ke SSD.
- **Floating Navbar Translucent + Shadow:** Navbar mengambang terasa lebih ringan dengan efek semi-transparan dan bayangan halus.
- **Tombol Cepat "Salin IP":** Di kartu `Host Info`, langsung salin IP aktif server ke clipboard.

## v3.3.0 (2027-01-01)
- **Floating Navbar:** Bottom navigation bar sekarang mengambang (*floating*) dengan sudut membulat (`28dp`).
- **Wavy Disk Progress Bar:** Bar progres di kartu `OS Disk` & `Backup Disk` dibuat bergelombang halus (Material 3 expressive style).
- **Fix Tinggi Kartu CPU vs RAM:** Menambahkan subtitle `Load` di kartu `CPU` agar sejajar dan sama tinggi dengan kartu `RAM`.

## v3.2.0 (2027-01-01)
- **Markdown Renderer di Dialog Update:** Judul (`#`, `##`), teks **tebal**, `kode`, dan bullet list (`•`) sekarang tampil rapi di dialog changelog.
- **Redesain Tab Containers Super Ringan:** Diganti ke list 1 baris ramping dengan indikator dot warna CPU & garis pemisah tipis untuk scrolling 120Hz yang jauh lebih mulus.
- **Detail Container + Salin Nama:** Tap baris container untuk melihat detail beban CPU/RAM & salin nama ke clipboard.
- **Indikator Warna Koneksi:** Header sekarang menampilkan **hijau** untuk `LAN`, **biru** untuk `Tailscale`, dan **merah** untuk `Offline`.

## v3.1.0 (2027-01-01)
- **In-App Update Checker:** Cek versi terbaru & baca changelog langsung di dialog aplikasi, dengan tombol **Download APK** via Android `DownloadManager`.
- **Fix Scroll Containers:** Memoize hasil filter, sort, dan grid `chunked(2)` di tab Containers agar scrolling 120Hz tetap mulus.
- **Changelog Otomatis:** GitHub Release sekarang menyertakan catatan perubahan dari `CHANGELOG.md`.

## v3.0.0 (2027-01-01)
- Redesain **Overview** menjadi grid 2×2 kompak (`CPU`, `RAM`, `Temp`, `Fan`) + kartu lebar (`Network`, `Disk`, `AdGuard`, `Host Info`).
- Redesain **Containers** & **Services** menjadi grid 2 kolom dengan pencarian, sort `CPU/RAM`, filter `Semua/UP/DOWN`, dan mini-bar 8 heartbeat.
- Tambah **Home Screen Widget Android**, **Banner Peringatan Otomatis**, **Riwayat Alert**, **Interval Refresh**, **Haptic Feedback**, **Pull-to-Refresh**, dan shortcut **Termius** (dengan `<queries>` manifest).
- Pindah build GitHub Actions ke **Release APK**.
