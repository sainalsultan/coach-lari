# Persiapan Google Play

Konfigurasi aplikasi memakai package `id.coachlari.app` pada kedua perangkat agar Wear OS Data Layer dapat menghubungkannya. Bundle HP memakai versionCode 100 dan target API 36. Bundle Wear OS memakai versionCode 101, min API 33 dan target API 35. Gunakan aplikasi Play Console yang sama dan jalur distribusi faktor bentuk Wear OS untuk AAB jam. Pastikan package tersedia untuk akun penerbit sebelum rilis pertama. [Target API Google Play](https://support.google.com/googleplay/android-developer/answer/11926878)

## Build bertanda tangan

Aktifkan Play App Signing. Siapkan satu upload key dan atur variabel lingkungan berikut secara lokal atau sebagai rahasia CI. Gunakan file keystore dengan path absolut.

- `COACH_LARI_KEYSTORE`
- `COACH_LARI_STORE_PASSWORD`
- `COACH_LARI_KEY_ALIAS`
- `COACH_LARI_KEY_PASSWORD`

Jalankan `./gradlew :phone:bundleRelease :wear:bundleRelease`. Kedua AAB berada di `<modul>/build/outputs/bundle/release/`. Jika variabel belum lengkap, perintah menghasilkan bundle tanpa tanda tangan untuk verifikasi build. Naikkan kedua versionCode pada rilis berikutnya. [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756)

## Deklarasi dan listing

| Di Play Console | Dasar pengisian untuk MVP |
| --- | --- |
| Foreground service | Deklarasikan `specialUse` untuk timer yang dimulai dari layar latihan dan memberi aba-aba ketika layar terkunci atau jam meredup. Rekam alur Mulai, fase aktif dan Jeda/Akhiri pada kedua perangkat. Layanan berhenti saat dijeda, dituntaskan, atau dihentikan. Aplikasi tidak mengakses lokasi atau sensor kebugaran. Google meninjau penggunaan tipe ini. |
| Health apps | Deklarasikan **Activity and Fitness**. Deskripsikan latihan interval dan riwayat yang pengguna buat di perangkat. Hindari klaim medis dalam listing. |
| Data safety | Catatan tidak dikirim ke pengelola. Hasil dan template dipertukarkan antarperangkat pengguna lewat Wear OS Data Layer. Verifikasi data dari setiap SDK, perutean Google Play services dan pertanyaan formulir sebelum menyimpan jawaban untuk distribusi. Pilot dapat memakai rekap manual hanya dengan persetujuan peserta. |
| Kebijakan privasi | Isi URL kebijakan publik yang aktif. Versi repo tersedia di [Kebijakan Privasi Coach Lari](https://github.com/sainalsultan/coach-lari/blob/main/docs/kebijakan-privasi.md). Ringkasan kebijakan juga tersedia di Beranda aplikasi HP. |
| Listing | Siapkan deskripsi berbahasa Indonesia, ikon, screenshot HP dan screenshot aplikasi pada jam bulat. Isi akses aplikasi sesuai kondisi aktual, peringkat konten, target audiens, serta deklarasi iklan sesuai build yang diajukan. |

Rujukan resmi [Foreground services di Play Console](https://support.google.com/googleplay/android-developer/answer/13392821) · [Health apps](https://support.google.com/googleplay/android-developer/answer/14738291) · [Data safety](https://support.google.com/googleplay/android-developer/answer/10787469) · [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview) · [Kualitas aplikasi Wear OS](https://developer.android.com/docs/quality-guidelines/wear-app-quality).

Uji di jalur internal sebelum beta. Lihat hasil prapeluncuran, kriteria [uji pilot](uji-pilot.md), dan persyaratan pengujian tertutup apabila akun developer personal Anda memenuhi kondisi tersebut. Periksa dukungan 16 KB pada bundle dan ulangi pada setiap penambahan SDK native. [16 KB page size](https://developer.android.com/guide/practices/page-sizes) · [Persyaratan pengujian akun personal](https://support.google.com/googleplay/android-developer/answer/14151465)
