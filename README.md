# Coach Lari v0.2

Coach Lari membantu pemula membangun rutinitas jalan dan joging. Android menampilkan jadwal, panduan audio offline, kalender, dan lintasan. Wear OS menjalankan timer dan merekam GNSS tanpa HP, lalu mengirim sesi akun ketika terhubung kembali.

| Modul | Isi |
| --- | --- |
| `:phone` | Compose Material 3, jadwal, Fused Location Provider, Google Credential Manager, Firebase, kalender, dan peta. |
| `:wear` | Compose for Wear OS, getaran, Health Services ExerciseClient, dan koneksi akun dari HP. |
| `:core` | Timer monotonik, filter lokasi, polyline, Room, ViewModel, layanan latihan, dan Wear OS Data Layer. |
| `firebase/` | Konfigurasi emulator, Security Rules, fungsi hapus akun, halaman web, dan tes. |

## Build dan jalankan dengan Android Studio

1. Buka direktori repo di **Android Studio Narwhal 3 Feature Drop (2025.1.3)** atau versi IDE yang mendukung AGP 8.13.0. Gradle Wrapper proyek memakai Gradle 8.13. [Kompatibilitas Android Studio dan AGP](https://developer.android.com/studio/releases#android_gradle_plugin_and_android_studio_compatibility)
2. Di **Settings → Build, Execution, Deployment → Build Tools → Gradle**, pilih **Gradle JDK 17** atau **JetBrains Runtime 21** bawaan Android Studio jika runtime itu sudah berjalan di Mac Anda. Di **SDK Manager**, pasang **Android SDK Platform 36** dan **Android SDK Build-Tools 35.0.0**, lalu jalankan Gradle Sync. [JDK untuk build Android](https://developer.android.com/build/jdks)
3. Di **Build Variants**, pilih **demoDebug** untuk modul `:phone` dan `:wear`. Jalankan HP di Android 12+ dan jam di Wear OS 4+. Gunakan perangkat fisik atau emulator yang tersedia di mesin Anda.
4. Coba latihan tamu langsung. Untuk login dan sinkronisasi demo, jalankan Firebase Emulator Suite dengan petunjuk di bawah, lalu buka **Akun** dan pilih **Pelari A** atau **Pelari B**. Riwayat v0.1 dipindahkan ke Room sebagai sesi tamu. Zona lama belum tercatat di v0.1 sehingga migrasi memakai zona perangkat.
5. Pilih **Luar Ruangan** dan izinkan lokasi presisi untuk merekam rute simulasi. Gunakan **Dalam Ruangan** atau tolak izin untuk menguji timer tanpa rute.

Untuk **macOS Catalina pada Mac Intel**, salah satu opsi JDK 17 adalah **BellSoft Liberica 17.0.21.1+5 macOS amd64**. Biner JDK tersebut menargetkan macOS 10.12 atau lebih baru. Ekstrak arsipnya, lalu arahkan **Gradle JDK** ke direktori hasil ekstraksi yang berisi `bin/java`. [Unduh Liberica JDK 17 untuk Mac Intel](https://download.bell-sw.com/java/17.0.21.1+5/bellsoft-jdk17.0.21.1+5-macos-amd64.tar.gz)

Untuk **Run** ke perangkat fisik dari Catalina, periksa `platform-tools/adb version` dari direktori SDK yang dipakai Android Studio. Jika `adb` gagal karena versi macOS, gunakan **Platform-Tools 37.0.1 untuk Mac** di direktori `platform-tools` SDK tersebut. Biner `adb` Intel pada versi itu menargetkan macOS 10.14 atau lebih baru. [Unduh Platform-Tools 37.0.1 untuk Mac](https://dl.google.com/android/repository/platform-tools_r37.0.1-darwin.zip)

Untuk build dari Terminal macOS, set `JAVA_HOME` ke JDK yang dipakai Android Studio. Jika JDK 17 sudah terpasang, jalankan `export JAVA_HOME=$(/usr/libexec/java_home -v 17)`. Untuk runtime bawaan, gunakan direktori `Contents/jbr/Contents/Home` di dalam aplikasi Android Studio. Periksa pilihan Anda dengan `./gradlew --version`.

```bash
./gradlew :phone:assembleDemoDebug :wear:assembleDemoDebug
./gradlew :phone:assembleStagingDebug :wear:assembleStagingDebug
./gradlew :core:testDebugUnitTest :phone:testDemoDebugUnitTest :core:lintDebug :phone:lintDemoDebug :wear:lintDemoDebug
```

Varian demo memakai package `id.coachlari.app.demo`. Varian staging memakai `id.coachlari.app`. Instal varian yang sama dan APK bertanda tangan sama pada HP dan jam. GitHub Actions membangun kedua varian dan menyimpan laporan unit test serta keluaran tes Firebase. Gradle menyimpan APK debug lokal di `<modul>/build/outputs/apk/<varian>/debug/`.

## Firebase lokal

Gunakan Node.js 22, npm, dan JDK 21 untuk Firebase Emulator Suite. Build dan Gradle Sync Android juga dapat memakai JDK 17.

```bash
npm ci --prefix firebase
npm ci --prefix firebase/functions
npm --prefix firebase run emulators
```

| Emulator | Port |
| --- | --- |
| Auth | 9099 |
| Firestore | 8787 |
| Functions | 5001 |
| Hosting lokal | 5000 |

Proyek emulator adalah `demo-coach-lari`. Default host Android Emulator adalah `10.0.2.2`. Untuk HP fisik yang terhubung lewat USB, tambahkan `COACH_LARI_EMULATOR_HOST=127.0.0.1` di `local.properties`, build ulang, dan teruskan port.

```bash
adb reverse tcp:9099 tcp:9099
adb reverse tcp:8787 tcp:8787
adb reverse tcp:5001 tcp:5001
```

Hentikan suite yang sedang berjalan sebelum menjalankan `npm --prefix firebase test`. Tes menyalakan suite sendiri, membandingkan izin pemilik, akun lain dan pengguna anonim, menjalankan batch yang sama dua kali, dan memverifikasi penghapusan akun di Auth, Functions, dan Firestore. Halaman hapus akun tersedia lokal di `http://127.0.0.1:5000/delete-account.html` dan memakai akun Pelari A di emulator.

## Gunakan konfigurasi staging

Pilih **stagingDebug** untuk Google Credential Manager dan GNSS perangkat. Gunakan proyek Firebase staging milik Anda. Aktifkan Google Sign-In dan daftarkan package serta SHA-1/SHA-256 dari build yang dipakai. Ambil konfigurasi dari proyek tersebut.

```properties
COACH_LARI_FIREBASE_PROJECT_ID=
COACH_LARI_FIREBASE_APP_ID=
COACH_LARI_FIREBASE_API_KEY=
COACH_LARI_GOOGLE_WEB_CLIENT_ID=
COACH_LARI_MAPS_API_KEY=
```

Isi sebagai variabel lingkungan atau di `local.properties`. ID klien Google adalah ID klien OAuth web. Maps SDK opsional. Gunakan kunci yang dibatasi ke package dan fingerprint build serta aktifkan penagihan di lingkungan yang disetujui. Tanpa kunci atau koneksi, detail menyajikan pratinjau lintasan lokal. Firebase staging dan halaman web publik perlu dikonfigurasi secara terpisah oleh pengelola proyek.

## Uji HP dan jam fisik

1. Pasangkan HP dengan Galaxy Watch4 atau yang lebih baru. Dari **Akun** di HP, pilih jam yang terhubung dan konfirmasi. Jam yang belum terhubung menyimpan sesi tamu lokal.
2. Dalam mode luar ruangan, selesaikan kedua template di HP dengan layar terkunci. Uji jeda, lanjut, berhenti, izin lokasi ditolak, dan pemulihan setelah proses mati. Bandingkan jarak dengan lintasan yang diketahui dan periksa celah saat sinyal hilang.
3. Jalankan sesi luar ruangan di jam dengan HP terputus. Untuk GNSS asli gunakan `stagingDebug`. Pastikan jam mendukung lokasi mandiri di Health Services. Bandingkan waktu getaran dengan stopwatch, lalu hubungkan ulang dan pastikan entri muncul satu kali di HP serta Firestore.
4. Uji unggahan offline dan penggantian akun. Rekam sebagai A tanpa jaringan, masuk sebagai B, dan pastikan riwayat serta antrean A tersembunyi. Kembali ke A, pulihkan jaringan dan paksa sinkronisasi ulang. Lihat hasilnya dari instalasi HP lain dengan akun A.
5. Uji kedua cara penghapusan pada akun uji. Pastikan ringkasan, lintasan dan akun hilang, antrean lama ditolak, serta salinan di jam dibersihkan setelah menerima status.

Sesi memakai tanggal dan zona saat Mulai. Putus segmen saat jeda, sinyal terputus lebih dari 15 detik, akurasi melebihi 25 m, atau ada lompatan. Fix lebih dari 30 detik, terlambat urutan, dan titik di luar segmen aktif diabaikan. Jarak dihitung sebelum penyederhanaan polyline. Pace rata-rata tersedia untuk rute lengkap minimal 100 m.

[Uji penerimaan dan pilot](docs/uji-pilot.md) · [Persiapan Google Play](docs/google-play.md) · [Kebijakan privasi](docs/kebijakan-privasi.md)
