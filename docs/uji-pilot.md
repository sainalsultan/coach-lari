# Uji penerimaan dan pilot

## Uji perangkat

| Skenario | Hasil yang harus dicatat |
| --- | --- |
| HP, layar terkunci, satu sesi penuh | Aba-aba Indonesia berbunyi offline saat fase mulai. Jeda membekukan waktu. Lanjut meneruskan sisa fase. Pada akhir 20 menit aktif, riwayat mencatat Selesai. |
| Jam fisik bulat, HP terputus | Uji minimal pada Galaxy Watch4 atau model Wear OS yang lebih baru. Catat waktu setiap pergantian dengan stopwatch. Selisih maksimal dua detik di luar jeda. Cocokkan dua getaran untuk joging dan satu untuk jalan saat layar meredup. |
| Jeda dan Akhiri | Konfirmasi membatalkan atau mengakhiri secara eksplisit. Sesi sebelum fase terakhir berstatus Dihentikan, dengan durasi aktif tanpa jeda. |
| Proses sesi hilang atau reboot | Buka aplikasi kembali dan verifikasi status Terhenti dengan durasi terakhir yang tersimpan. Coba mulai ulang. |
| Pengingat termasuk saat hemat baterai | Catat jadwal dan waktu notifikasi. Uji gagal izin, snooze 30 menit sekali, pindah satu sesi, perubahan jadwal, perubahan jam dan zona, serta restart. Periksa notifikasi lama batal dan satu kejadian hanya memberi satu pengingat per perangkat. |
| Sinkronisasi ulang | Nilai sesi standar Berat di jam tanpa HP, hubungkan kembali, lalu pastikan rekamannya tampil sekali di riwayat HP. Terima saran versi lebih ringan dan periksa perubahan template di jam. |
| Rute dan izin | Bandingkan jarak lintasan yang diketahui. Verifikasi celah saat jeda dan sinyal hilang, Tanpa Rute saat izin presisi ditolak, serta pace hanya untuk rute lengkap minimal 100 m. |
| Pemisahan akun | Paksa retry sesi tertunda setelah berganti akun. Masuk kembali ke akun asal dan periksa bahwa data dikirim tepat sekali serta tanggal mulai tetap sama lintas zona. |
| Penghapusan | Uji permintaan lewat HP dan halaman web, serta periksa sisa antrean, Cloud Firestore, Auth, dan salinan di jam. |
| Rekomendasi | Uji Ringan, Pas, Berat, dan Lewati. Saran muncul untuk sesi Standar dengan penilaian Berat. Tombol Tetap Standar menutup saran. |

## Pilot 14 hari

Rekrut 12–16 pemula, sedikitnya enam dengan Wear OS, setelah memperoleh persetujuan. Pada sesi pertama, amati peserta mengatur jadwal dan memulai latihan. Minta peserta jam menafsirkan dua pola getaran sebelum menjelaskan jawabannya. Rekap dengan kode peserta, perangkat, waktu selesai, dan komentar. Pisahkan keterlambatan pengingat, izin ditolak, dan keputusan melewatkan latihan.

| Metrik | Pembilang dan penyebut | Ambang |
| --- | --- | --- |
| Sesi pertama | Peserta yang selesai dalam 48 jam ÷ peserta yang mulai pilot | 70% |
| Sesi kedua | Peserta yang selesai lagi dalam tujuh hari ÷ peserta dengan sesi pertama tuntas pada hari 1–7 | 50% |
| Getaran dipahami | Peserta yang benar membaca dua transisi tanpa melihat layar ÷ peserta yang mengikuti uji getaran | 80% |
| Riwayat dibuka kembali | Peserta yang membuka riwayat atau detail rute pada hari lain ÷ peserta dengan sesi tercatat | Pantau |

Lanjutkan ke beta setelah perangkat dan ketiga ambang lolos. Jika pilot belum berjalan, tulis status tiap skenario sebagai belum diuji.
