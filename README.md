# Savarez Monitor

Aplikasi Android native (**Kotlin + Jetpack Compose + Material You**) untuk memantau homelab `savarez-server` (ThinkPad X240) secara real-time, ringan, dan read-only dari HP.

## Fitur Utama

### Overview
- **Grid 2×2 Kompak:** `CPU` (dengan Load Average), `RAM` (dengan GB tersedia), `CPU Temp (°C)`, dan `Fan Speed (RPM)` lengkap dengan grafik sparkline bezier live.
- **Network Traffic (`enp0s25`):** Kecepatan download/upload real-time beserta ringkasan `Min · Avg · Max`.
- **Baterai Server (`BAT1`):** Persentase baterai ThinkPad, progress bar level, dan status daya (`AC Connected` / `Discharging W`).
- **Disk OS (`/`) & Backup (`/mnt/backup`):**
  - *Smart Wave Progress Bar* (mengalir saat SSD aktif `> 1 KB/s`, diam saat idle).
  - Indikator aktivitas **Read/Write** berwarna (**hijau** saat *read*, **kuning** saat *write*).
  - Badge **suhu SSD** (`smartctl`) berwarna (**hijau `<45°C`**, **kuning `45–55°C`**, **merah `>55°C`**).
- **AdGuard Home Stats:** Ringkasan total DNS queries & blocked (jika endpoint `/control/stats` terbuka).
- **Host Info:** Uptime, Load Average (`1m · 5m · 15m`), tombol **Salin IP** (dengan Toast feedback), dan shortcut **SSH** langsung ke **Termius**.

### Containers (Docker)
- Daftar container Docker otomatis dari Netdata (`cgroup_*`) dengan ringkasan total **CPU%** & **RAM MB**.
- List 1 baris ringan dengan indikator dot warna CPU, **pencarian cepat**, dan **sort** (`CPU` / `RAM`).
- Tap container untuk melihat detail beban & tombol **Salin Nama**.

### Services (Uptime Kuma)
- Sinkron langsung dengan Status Page Uptime Kuma (`/api/status-page/savarez-kuma`), dengan fallback ke ping langsung bila Uptime Kuma tidak terjangkau.
- Filter chip **`Semua` / `UP` / `DOWN`**, uptime 24 jam, mini-bar riwayat heartbeat, tombol ping ulang, dan tap untuk membuka URL di browser.

### Lainnya
- **Auto-Switch Jaringan:** Otomatis memilih **LAN** (`192.168.1.5`) atau **Tailscale** (`100.120.215.46`) dengan indikator warna di header (hijau = LAN, biru = Tailscale, merah = Offline).
- **Home Screen Widget:** Widget Android ringan untuk melihat status server, `CPU%`, `RAM%`, dan `Temp °C` dari layar utama.
- **Banner Peringatan & Riwayat Alert:** Notifikasi di dalam aplikasi saat suhu CPU `> 75°C`, suhu SSD `> 55°C`, disk `> 85%`, baterai `< 25%` (discharging), atau ada service `DOWN`.
- **In-App Update Checker:** Membaca versi terbaru & changelog (dengan Markdown renderer) dari GitHub Releases, plus tombol **Download APK** via Android `DownloadManager`.
- **Floating Navbar**, **Haptic Feedback**, **Pull-to-Refresh**, dan pengaturan **Interval Refresh** (`1.5s / 2.5s / 5s / 10s`).

## Build & Release

Build dilakukan otomatis tanpa membebani server melalui **GitHub Actions** ([`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml)):
- Setiap push ke `main` akan mem-build **Release APK** (`savarez-monitor-latest.apk`) dan menerbitkannya ke halaman GitHub Releases lengkap dengan isi [`CHANGELOG.md`](CHANGELOG.md).

## Struktur Singkat

```text
app/src/main/java/me/anandaanugrah/monitor/
├── MainActivity.kt            # UI Jetpack Compose, Netdata & Uptime Kuma client
└── ServerWidgetProvider.kt    # Home Screen Widget Android
```

## Prasyarat Server
- **Netdata** berjalan di port `19999`
- **Uptime Kuma** berjalan di port `3005` dengan Status Page publik (slug default: `savarez-kuma`)
