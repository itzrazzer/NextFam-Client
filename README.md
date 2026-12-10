# NextFam Client 5.0 (Fabric, Minecraft 1.21.11, Java 21)

Build: push ke GitHub -> Actions -> artifact NextFam-Client (NextFam-Client.jar).
Pakai: taruh jar + Fabric API 1.21.11 di folder mods.
Menu: Right Shift   |   Pack Studio: Right Ctrl
Config: config/nextfam/ (hud-layout.json, hud-settings.json, themes.json, animations.json, keybinds.json, cosmetics.json, crosshair.json, profiles/, capes/)
Cape custom: taruh file .png di config/nextfam/capes/ lalu pilih di menu: Cape > OPTIONS.
Font: Poppins (SIL OFL 1.1), lihat assets/nextfam/LICENSE-Poppins.txt

## 5.2
- Logo NextFam untuk pemain NextFam lain: butuh internet. Default memakai topik publik ntfy.sh (tanpa server).
  Server sendiri: jalankan server/presence_server.py dan set config/nextfam/presence.json -> {"mode":"custom","url":"https://..."}
- Cape resmi Mojang (diunduh dari textures.minecraft.net) dan impor cape dari URL.
- Pose blok pedang 1.7, ukuran totem di tangan, Fullbright / Night Vision.

## 6.0 - Music & Audio
### Spotify (HUD + Floating Lyrics) - satu koneksi bersama
1. Buka https://developer.spotify.com/dashboard -> Create app. Redirect URI: `http://127.0.0.1:48721/callback` (harus persis; port bisa diubah di config/nextfam/spotify.json).
2. Salin **Client ID** (publik; tidak ada client secret). Di NextFam: Music > Spotify Integration > klik langkah 3 (ambil dari clipboard).
3. Nyalakan Spotify Integration: browser terbuka sekali untuk izin. Setelah itu refresh token tersimpan terenkripsi (config/nextfam/spotify.tokens) dan Minecraft berikutnya terhubung otomatis.
Catatan: Spotify membatasi app mode "development" (akun pengguna harus ditambahkan di dashboard) - cek aturan terbaru Spotify.
Lirik: LRCLIB (https://lrclib.net), API terbuka tanpa kunci; hanya judul/artis/durasi yang dikirim.

### Custom Hit Sound
- 22 sound bawaan (asli, dibuat dengan tools/gen_hit_sounds.py) di assets/nextfam/sounds/hit/*.ogg.
- Sound sendiri: config/nextfam/sounds/*.mp3|*.ogg. MP3 dikonversi otomatis ke OGG Vorbis (encoder Java bawaan, com.nextfam.audio.OggVorbisEncoder) dan disimpan di sounds/cache/.
- MP3 butuh library JLayer (LGPL, ikut dibundel via Gradle). Jika resolusi dependency gagal: `gradle build -PnoMp3=true` (MP3 nonaktif, OGG tetap jalan).

## 6.1 - Spotify tanpa login / Premium
Default sekarang **Windows media**: membaca aplikasi Spotify desktop lewat Windows (SMTC) dengan satu proses PowerShell di latar.
Tidak perlu akun developer, Client ID, OAuth, atau Premium; terhubung otomatis begitu Spotify Integration + (Spotify HUD atau Floating Lyrics) aktif.
Syarat: Windows 10/11 dan aplikasi Spotify desktop (Free atau Premium) terbuka. Mode "Spotify Web API" tetap ada sebagai opsi (butuh app developer sendiri).

## 7.0 - Pengaturan yang mudah
- Halaman OPTIONS tiap modul: LIVE PREVIEW, tombol MOVE / RESET / COPY / PASTE, bagian MODULE OPTIONS, ACTIONS, GENERAL (hotkey) dan APPEARANCE (bisa dilipat).
- Tooltip penjelasan di tiap pengaturan, titik kuning = sudah diubah dari default, klik kanan = kembali ke default.
- Tab PRESETS: Quick Setup (PvP, Survival, Builder, Streamer, Minimal, Max FPS) + tema. Setup sebelumnya disimpan otomatis sebagai profil `backup-last`.
- Hotkey untuk menyalakan / mematikan modul apa pun (Toggle Hotkey), ALL ON / ALL OFF untuk modul yang sedang tampil.
- Tombol buka menu dan Pack Studio bisa diganti di SETTINGS. Klik kanan profil = hapus.
- Modul baru: Low Health Warning, Durability Warning, Death Point, Session Timer, Kill Counter; crosshair berubah warna saat membidik entity.
