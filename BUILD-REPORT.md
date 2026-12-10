# BUILD REPORT — PLA Room Player v1

Tanggal: Kamis, 2026-12-10 (WIB)
Repo: https://github.com/anwarlutfi58-cmd/pla-room-player
Package: `com.pla.roomplayer` — Nama aplikasi: **PLA Room Player**

## Hasil akhir

| Cek | Hasil |
|---|---|
| GitHub Actions **Build APK** run 48505526051 | ✅ SUCCESS — https://github.com/anwarlutfi58-cmd/pla-room-player/actions/runs/48505526051 (head commit `1e16c17`) |
| Artifact **PLA-Room-Player** | ✅ Satu-satunya artifact, zip 8.474.607 byte berisi `app-release.apk` 9.628.540 byte (±9,2 MB), tidak kosong, belum kedaluwarsa |
| Struktur repo | ✅ SATU workflow (`.github/workflows/build.yml`), SATU artifact |
| Sidik jari sertifikat APK | ✅ `3C:F4:FF:F1:73:AF:5E:17:D9:F3:18:F3:B8:71:E0:56:22:7B:A1:CA:BA:54:3F:EF:25:E7:A3:51:E1:13:C2:8F` (CN=Anwar, O=Anwar editor, C=ID) — diverifikasi dari blok tanda tangan v2 APK unduhan CI dan **SAMA PERSIS** dengan sertifikat kunci tetap PLA (PLA Game / PLA Player), jadi update berikutnya langsung ditimpa tanpa lepas-pasang |
| Tes unit + Robolectric | ✅ 24/24 lulus di CI (11 parser+dedup, 7 antrean, 6 Robolectric) |
| Tes emulator (API 34, di CI) | ✅ `PlaybackConnectionTest` LULUS — MediaController nyata terhubung ke PlaybackService dan nada uji benar-benar diputar, pause bekerja |
| Live proof pencarian | ✅ `liveproof/live_proof.py` (jalur Invidious yang sama dengan aplikasi): "Separuh Aku" → 20 hasil, pertama "NOAH - Separuh Aku (Official Music Video)" (Musica Studios, 261 dtk), 5 format audio ditemukan |

Dua build merah di tengah jalan diperbaiki di putaran yang sama
(adapter ViewHolder; nama parameter tes) — run final di atas hijau
penuh termasuk langkah emulator.

## Cara kerja

- **Layanan cerdas pembaca komentar**: `TikTokAccessibilityService`
  hanya menargetkan paket TikTok (`com.zhiliaoapp.musically`,
  `com.ss.android.ugc.trill`), hanya membaca teks yang tampil di
  layar, dan hanya bekerja bila **Mode Room** hidup di Pengaturan
  aplikasi DAN layanan diizinkan di Pengaturan Aksesibilitas Android.
  Aplikasi **tidak pernah** mengetuk/menulis/membalas apa pun di
  TikTok.
- **Pemicu (selain ini diam total)**: komentar diawali `!req` atau
  `play req` (tidak peka kapital/spasi). Parser murni & toleran:
  menangani nama peminta dalam bentuk "nama:" / token username khas
  di depan pemicu — nama tidak pernah dikarang dari kata biasa;
  kata cari kosong/<3 huruf ditolak; duplikat dari pembacaan layar
  berulang ditahan penjaga duplikat (jendela 60 detik per
  pengguna+kata cari).
- **Batas per orang**: pilihan host 1 / 2 / 5 (bawaan 1), menghitung
  request yang masih Menunggu; yang berlebih dicatat berstatus
  "Ditolak: antrean pengguna penuh" dan tidak pernah diputar.
- **Antrean FIFO**: request lolos → cari lagu YouTube (berlapis
  NewPipeExtractor → Invidious, hasil teratas) → antrean berstatus
  Menunggu/Diputar/Selesai/Dilewati/Tidak ditemukan → putar otomatis
  berurutan lewat Media3 `MediaSessionService` (action manifest yang
  benar `androidx.media3.session.MediaSessionService`), TikTok tetap
  di depan. Kontrol host: Putar/Jeda, Berikutnya (Lewati), Hapus satu
  request, Bersihkan Antrean.
- **Pengaturan**: Mode Room hidup/mati, status layanan aksesibilitas
  + tombol buka pengaturannya, batas per orang 1/2/5, Kualitas
  Streaming Rendah/Menengah/Tinggi, dan log **Komentar Terakhir
  Terbaca**. Semua teks Indonesia, semua pengumuman teks status +
  contentDescription (dibacakan CSR/TalkBack pengguna) — **tidak ada
  TTS** di aplikasi ini.

## Yang hanya bisa dibuktikan di HP Lutfi

1. Pasang APK **PLA-Room-Player** dari run 48505526051.
2. Buka Pengaturan aplikasi → hidupkan Mode Room → tombol "Buka
   Pengaturan Aksesibilitas" → izinkan layanan PLA Room Player.
3. Buka room TikTok Live; dari akun/perangkat lain (atau komentar
   yang lewat) kirim komentar `!req Separuh Aku` dan
   `play req Ada Apa Denganmu`.
4. Periksa halaman Pengaturan → "Komentar Terakhir Terbaca" (harus
   memuat komentar request itu) dan halaman Antrean (request harus
   masuk dan lagunya berbunyi, TikTok tetap di depan).

Pembacaan komentar TikTok sungguhan hanya terbukti di perangkat
dengan room live, karena struktur teks UI TikTok tidak ada di
emulator; parser dibuat toleran (pemicu dicari di simpul teks mana
pun) dan log komentar terakhir disediakan untuk diagnosa cepat.

## Batas jujur

- Komentar yang tidak sempat tampil di layar (room sangat ramai)
  bisa terlewat — yang dibaca hanya yang tampil di layar.
- Bila TikTok mengubah tampilan komentarnya, parser perlu diperbaiki
  lagi. Bila YouTube mengubah sistemnya, pencarian/aliran bisa macet
  dan perlu perbaikan lagi.
- Suara terdengar di room bila mikrofon pemakai memang terbuka di
  room itu, karena putarannya berasal dari HP pemakai.
- Aplikasi tidak masuk Play Store — pasang dari APK (sideload).
