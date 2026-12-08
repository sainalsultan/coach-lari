# Coach Lari

Coach Lari membantu pelari pemula membangun rutinitas lewat latihan jalan dan joging selama 20 menit. HP Android mengatur jadwal, mengirim pengingat dan memutar aba-aba Bahasa Indonesia secara offline. Wear OS menjalankan sesi mandiri dengan getaran dan menyinkronkan hasil ke HP saat koneksi tersedia.

## Jalankan di Android Studio

1. Buka direktori ini di Android Studio yang mendukung AGP 9.5, lalu pilih JDK 21 untuk Gradle.
2. Pasang Android SDK Platform 37.2 dan Build-Tools 36.0.0 melalui SDK Manager.
3. Jalankan konfigurasi `phone` di Android 12+ dan `wear` di Wear OS 4+. Pakai emulator bulat untuk pengujian tampilan jam.
4. Untuk sinkronisasi, instal keduanya dengan `applicationId` dan tanda tangan yang sama pada HP dan jam yang dipasangkan dan memiliki Google Play services. Build debug dari mesin yang sama memakai kunci debug yang sama.

```bash
./gradlew :phone:assembleDebug :wear:assembleDebug
./gradlew :core:testDebugUnitTest :phone:testDebugUnitTest :core:lintDebug :phone:lintDebug :wear:lintDebug
./gradlew :phone:bundleRelease :wear:bundleRelease
```

Build GitHub Actions juga menyediakan APK debug dan AAB tanpa tanda tangan sebagai artefak pengujian.

## Cara kerja

| Modul | Tanggung jawab |
| --- | --- |
| `phone` | Compose Material 3, jadwal mingguan, AlarmManager, riwayat, rekomendasi dan klip audio offline. |
| `wear` | Compose for Wear OS, hitung mundur, getaran fase dan penilaian. |
| `core` | Model dan timer, ViewModel sesi, penyimpanan DataStore, layanan latihan, dan sinkronisasi Wear OS Data Layer. |

Hilt memasok penyimpanan, ViewModel, layanan, dan implementasi aba-aba setiap perangkat. Timer menghitung waktu aktif dari `SystemClock.elapsedRealtime()`. Layanan latar depan menjaga sesi aktif saat layar meredup atau terkunci. Jeda membekukan waktu aktif dan menghentikan layanan sampai pengguna menekan Lanjut. Jika proses sesi hilang atau perangkat restart, aplikasi menampilkan sesi Terhenti dengan durasi terakhir yang tersimpan.

Pengingat mengikuti waktu setempat dan dijadwalkan ulang setelah perubahan jam, zona waktu, atau restart. Alarm lokal dapat terlambat ketika Android membatasi aktivitas latar belakang. Pengingat jam berasal dari pencerminan notifikasi HP. Wear Data Layer memakai ID sesi yang sama saat mengirim ulang sehingga riwayat HP tetap berisi satu entri. Pemindahan sesi berlaku untuk satu kejadian dan tidak mengubah jadwal rutin.

Empat klip panduan dibuat dari teks Bahasa Indonesia menggunakan eSpeak NG dan disimpan sebagai audio Ogg di modul HP.

## Rilis dan pilot

- [Persiapan Google Play](docs/google-play.md)
- [Kebijakan privasi](docs/kebijakan-privasi.md)
- [Uji penerimaan dan pilot](docs/uji-pilot.md)
