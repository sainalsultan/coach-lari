# Kebijakan privasi Coach Lari

Coach Lari menyimpan jadwal dan pengaturan di HP. Aplikasi dapat digunakan sebagai tamu. Riwayat tamu tersimpan di perangkat dan terpisah dari riwayat akun.

Jika Anda masuk dengan Google, Firebase Authentication mengelola identitas akun. Coach Lari menyinkronkan ringkasan latihan dan rute yang tersedia ke Firebase Firestore. Ringkasan mencakup ID sesi, waktu dan zona, durasi, mode, perangkat, status, penilaian yang diberikan, dan jarak bila tersedia. Akses rute dan ringkasan dibatasi ke UID pemilik.

Lokasi presisi digunakan saat pengguna memulai sesi Luar Ruangan dan pemantauan berhenti saat dijeda atau selesai. Rute hanya tersedia jika izin dan perangkat mendukungnya. Rute disimpan per segmen dan dapat ditampilkan melalui Maps SDK ketika peta dasar tersedia. Pratinjau offline memakai geometri yang tersimpan.

Setelah Anda mengonfirmasi koneksi di HP, jam menerima referensi UID dan template melalui Wear OS Data Layer. Hasil dari jam dikirim ke HP. Data Layer dapat memakai koneksi langsung atau relai terenkripsi dari Google. Coach Lari tidak mengirim token login ke jam.

Anda dapat meminta penghapusan akun dari menu **Akun** atau halaman penghapusan akun yang disediakan di situs rilis. Penghapusan menghapus data latihan, rute, dan akun dari Firebase. UID penanda penghapusan dipertahankan untuk menolak unggahan lama. Salinan akun di perangkat dibersihkan setelah menerima status penghapusan. Untuk menghapus data tamu, hapus penyimpanan aplikasi Coach Lari di perangkat.

Untuk pertanyaan, hubungi pengelola melalui repositori Coach Lari. Hindari menyertakan lokasi atau informasi pribadi dalam laporan publik. [Kontak pengelola](https://github.com/sainalsultan/coach-lari/issues)
