# Persiapan Google Play

Coach Lari menargetkan API 36 untuk HP dan API 35 untuk Wear OS. Package staging `id.coachlari.app` sama di HP dan jam. Distribusikan bundle jam pada faktor bentuk Wear OS dengan aplikasi Play Console dan pengaturan Play App Signing yang sama. Jangan gunakan package demo untuk rilis. [Target API Google Play](https://support.google.com/googleplay/android-developer/answer/11926878)

## Bundle dan tanda tangan

Gunakan Android SDK dan konfigurasi staging dari README. Atur `COACH_LARI_KEYSTORE`, `COACH_LARI_STORE_PASSWORD`, `COACH_LARI_KEY_ALIAS`, dan `COACH_LARI_KEY_PASSWORD` ke upload key Anda. Simpan keystore di luar repo.

```bash
./gradlew :phone:bundleStagingRelease :wear:bundleStagingRelease
```

Kedua AAB tersedia di `<modul>/build/outputs/bundle/stagingRelease/`. Tanpa upload key, hasil build tidak bertanda tangan. Periksa kompatibilitas 16 KB pada bundle final dan naikkan versionCode pada rilis berikutnya. [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756) · [16 KB page size](https://developer.android.com/guide/practices/page-sizes)

## Deklarasi dan pengujian

| Bagian | Informasi untuk Play Console |
| --- | --- |
| Foreground service | Timer aktif memakai `specialUse` untuk aba-aba yang dipicu pengguna. Sesi luar ruangan yang diizinkan memakai `location`. Wear OS juga memakai `health` ketika menggunakan Health Services dengan izin aktivitas. Rekam video mulai, berhenti, indikasi latihan, dan perekaman pada kedua faktor bentuk. |
| Health apps | Deklarasikan **Activity and Fitness**. Jelaskan latihan interval, riwayat, dan penggunaan GNSS saat latihan. |
| Data safety | Tinjau identitas dari Google Login, data kebugaran dan lokasi presisi yang dikirim ke Firebase, Data Layer, serta Maps SDK bila diaktifkan. Pastikan jawaban mencerminkan SDK dan perilaku build yang diajukan. |
| Penghapusan akun | Hubungkan halaman penghapusan web ke konfigurasi Firebase yang disetujui dan jadikan URL-nya dapat diakses publik. Isi URL itu di Play Console. Uji reautentikasi, penghapusan Firebase, dan pembersihan salinan perangkat. |
| Kebijakan dan listing | Sediakan URL kebijakan privasi publik, screenshot HP dan jam, peringkat konten, target audiens, dan deklarasi iklan sesuai build. |

Selesaikan uji perangkat dan pilot sebelum beta. Siapkan pengujian internal atau tertutup sesuai jenis akun developer serta tautan kebijakan dan penghapusan akun. [Foreground services](https://support.google.com/googleplay/android-developer/answer/13392821) · [Data safety](https://support.google.com/googleplay/android-developer/answer/10787469) · [Penghapusan akun](https://support.google.com/googleplay/android-developer/answer/13327111) · [Kualitas Wear OS](https://developer.android.com/docs/quality-guidelines/wear-app-quality)
