# SA Livery Maker V4

Android landscape livery texture editor. Package: `com.reyxsa.saliverymaker`.

Versi aplikasi: 4.2.2 (versionCode 8). Fase roadmap: V4 DFF/TXD Support.

## Perubahan 4.2.0: Edit texture ke 3D
- Edit Texture: pilih texture dari folder, lalu texture dibuka sebagai layer dasar di Texture Canvas (canvas tetap 1024 × 512).
- Live 3D: perubahan layer (teks, gambar, warna, stripe) dikirim ke model 3D sekitar 250 ms setelah berhenti mengedit.
- Export PNG: texture yang sedang diedit disimpan dengan nama file aslinya (misalnya `body.png`) dan di-resize kembali ke ukuran asli.

## Perubahan 4.1.0: DFF 3D Viewer
- Import DFF: membuka model kendaraan asli dan menampilkannya di tab 3D (OpenGL ES 2.0).
- Texture Folder: pilih folder berisi file gambar (PNG, JPG, BMP, WEBP). Nama file dicocokkan dengan nama texture di DFF tanpa memperhatikan huruf besar/kecil dan ekstensi. Pilih texture yang ingin diterapkan, lalu TERAPKAN.
- Geser dengan satu jari untuk memutar model, cubit untuk zoom.
- Texture yang tidak ditemukan di folder tetap ditampilkan dengan warna material.

## Perubahan V4
- DFF/TXD support (baca saja):
  - Import TXD: menampilkan daftar texture dalam file `.txd`, lalu memilih satu texture sebagai layer dasar (base) di Texture Canvas.
  - Import DFF: menampilkan daftar nama texture yang dirujuk material dalam file `.dff`.
  - Decode texture: DXT1, DXT3, DXT5, A8R8G8B8/X8R8G8B8, dan R8G8B8.
- Perbaikan undo/redo: satu gerakan drag atau geseran slider kini dihitung sebagai satu langkah undo, bukan per frame.
- Perbaikan Delete: menghapus layer gambar sekarang bisa dibatalkan dengan Undo (gambar tidak lagi di-recycle).
- Load Project: mengosongkan riwayat Undo/Redo agar tidak membawa state proyek sebelumnya.
- Format project `.salivery.json` versi 4 (file versi 3 tetap bisa dibuka).

## Batasan
- DFF/TXD hanya bisa dibaca. Menulis/ekspor TXD dan DFF termasuk roadmap V4 GTA SA Export berikutnya.
- Format texture mobile (ETC/PVRTC/ATC) dan texture berbasis palette belum didukung dan ditandai tidak aktif.
- Layer base dipetakan penuh ke kanvas 1024 × 512, jadi texture ukuran lain akan diregang.
- Vehicle preview tetap konsep vektor, bukan renderer DFF asli.
- Export tetap PNG 1024 × 512.

## Build
Jalankan `gradle :app:assembleDebug` dari folder `SALiveryMaker/`. Workflow GitHub Actions ada di `.github/workflows/build.yml` pada root repo dan menghasilkan artifact `SA-Livery-Maker-V4-debug`.
