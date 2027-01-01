# Changelog — Savarez Monitor

## v3.1.0 (2027-01-01)
- **In-App Update Checker:** Cek versi terbaru & baca changelog langsung di dialog aplikasi, dengan tombol **Download APK** via Android `DownloadManager`.
- **Fix Scroll Containers:** Memoize hasil filter, sort, dan grid `chunked(2)` di tab Containers agar scrolling 120Hz tetap mulus.
- **Changelog Otomatis:** GitHub Release sekarang menyertakan catatan perubahan dari `CHANGELOG.md`.

## v3.0.0 (2027-01-01)
- Redesain **Overview** menjadi grid 2×2 kompak (`CPU`, `RAM`, `Temp`, `Fan`) + kartu lebar (`Network`, `Disk`, `AdGuard`, `Host Info`).
- Redesain **Containers** & **Services** menjadi grid 2 kolom dengan pencarian, sort `CPU/RAM`, filter `Semua/UP/DOWN`, dan mini-bar 8 heartbeat.
- Tambah **Home Screen Widget Android**, **Banner Peringatan Otomatis**, **Riwayat Alert**, **Interval Refresh**, **Haptic Feedback**, **Pull-to-Refresh**, dan shortcut **Termius** (dengan `<queries>` manifest).
- Pindah build GitHub Actions ke **Release APK**.
