# PLA Room Player

Pemutar request lagu untuk room musik TikTok Live — membantu host
memutarkan request penonton secara otomatis.

## Cara kerja

1. Host menyalakan **Mode Room** di Pengaturan aplikasi dan mengizinkan
   layanan **Pembaca Komentar TikTok** di Pengaturan Aksesibilitas
   Android (tombol pintas ada di Pengaturan aplikasi).
2. Host membuka room TikTok Live seperti biasa. Layanan membaca teks
   komentar yang **tampil di layar** (paket `com.zhiliaoapp.musically`
   dan `com.ss.android.ugc.trill`) — hanya membaca, tidak pernah
   mengetuk/menulis/membalas apa pun di TikTok.
3. Hanya dua format yang dianggap request, selain itu diabaikan total:
   - `!req <judul/artis>` — contoh: `!req Separuh Aku`
   - `play req <judul/artis>` — contoh: `play req Separuh Aku`
4. Request yang lolos dicari lagunya di YouTube (hasil teratas), masuk
   **antrean FIFO**, dan diputar otomatis berurutan lewat pemutar latar
   Media3 (TikTok tetap di depan). Batas request menunggu per orang
   bisa dipilih host: **1 / 2 / 5** (bawaan 1). Request duplikat dari
   pembacaan layar berulang ditahan oleh penjaga duplikat.
5. Halaman Antrean menampilkan peminta, kata cari, judul lagu hasil,
   dan status (Menunggu/Diputar/Selesai/Dilewati/Ditolak/Tidak
   ditemukan), dengan kontrol host: Putar/Jeda, Berikutnya (Lewati),
   Hapus satu request, Bersihkan Antrean. Halaman Pengaturan juga
   memuat **Komentar Terakhir Terbaca** untuk memeriksa pembacaan.

Semua pengumuman berupa teks status dan `contentDescription` yang
dibacakan pembaca layar pengguna (CSR/TalkBack). Aplikasi ini **tidak**
memiliki suara TTS sendiri.

## Batas jujur

- Komentar yang tidak sempat tampil di layar (room sangat ramai) bisa
  terlewat — yang dibaca hanya yang tampil.
- Bila TikTok mengubah tampilan komentarnya, parser mungkin perlu
  diperbaiki lagi.
- Suara terdengar di room bila mikrofon pemakai memang terbuka di
  room itu, karena putarannya berasal dari HP pemakai.
- Aplikasi dipasang dari APK (bukan Play Store). Bila YouTube mengubah
  sistemnya, pencarian/aliran bisa macet dan perlu perbaikan lagi.

## Teknis

- Package `com.pla.roomplayer`, Kotlin + Media3 (`MediaSessionService`
  untuk putar latar), pencarian berlapis NewPipeExtractor → Invidious.
- Build lewat GitHub Actions (satu workflow, satu artifact
  **PLA-Room-Player**), release ditandatangani kunci tetap PLA yang
  sama dengan PLA Game agar update bisa langsung ditimpa.
