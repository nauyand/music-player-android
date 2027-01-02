# Panduan memindahkan animasi, kaca, dan kelancaran ke aplikasi lain

Ringkasan dari perbaikan tampilan Nautify, disusun supaya bisa dipakai ulang. Kodenya sengaja dipisah
dari urusan musik: file di tabel pertama tidak bergantung pada bagian lain aplikasi ini.

**Syarat:** aplikasi tujuan memakai Kotlin dan Jetpack Compose 1.7 ke atas, minimal Android 8 (API 26).
Kalau aplikasinya memakai XML, Flutter, atau React Native, filenya tidak bisa disalin langsung, tapi
[nilai pegas](#2-nilai-gerakan) dan [aturan kelancaran](#4-aturan-supaya-lancar-di-120-hz) tetap berlaku.

## 1. File yang disalin

Semua ada di `app/src/main/java/com/nada/music/`. Setelah disalin, ganti baris `package` dan `import com.nada...`.

| File | Isinya | Contoh pakai di aplikasi lain |
|---|---|---|
| `ui/motion/Motion.kt` | Semua nilai pegas, `ramp`, `placeIf` | Dasar untuk semua gerakan |
| `ui/motion/MorphSheet.kt` | Bilah kecil memuai jadi layar penuh, ikut jari | Keranjang belanja, detail pesanan, peta, chat mengambang |
| `ui/motion/FlipTransition.kt` | Pergantian isi 3D | Galeri foto, kartu hafalan, produk |
| `ui/motion/RollingText.kt` | Angka yang tiap digitnya bergulir | Hitung mundur, harga, skor, jumlah langkah |
| `ui/motion/PlayPauseIcon.kt` | Ikon putar berubah bentuk jadi jeda | Video, timer, perekam |
| `ui/glass/Glass.kt`, `GlassShaders.kt`, `LiquidShape.kt` | Kaca cair 1 mm | Bilah bawah, kartu, dialog, tombol |
| `audio/BeatMeter.kt`, `BeatAudioSink.kt` | Denyut bass yang pas dengan suara yang terdengar | Pemutar, gim ritme, perekam |

File berikut masih terkait Nautify, tapi bagus dijadikan contoh pemakaian:

| File | Yang bisa dicontek |
|---|---|
| `ui/Dock.kt` | Bilah tab kaca, penanda membal, ikon melompat, dua kaca yang menyatu |
| `ui/player/BeatSeekBar.kt` | Garis waktu batang yang berdenyut, bisa digeser, terbaca TalkBack |
| `ui/player/PlayerSheet.kt` | Gambar yang terbang dari ukuran kecil ke besar |
| `ui/sleep/SleepScreen.kt` | Layar yang mekar melingkar dari sebuah tombol, dan cincin yang digeser jari |
| `ui/sleep/SleepSky.kt` | Pemandangan yang digambar sendiri: langit, bintang, fase bulan, bukit |
| `ui/glass/Backgrounds.kt` | Latar buram dari gambar yang melebur saat berganti |

## 2. Nilai gerakan

Semua gerakan memakai pegas, bukan durasi tetap. Kecepatan jari ikut terbawa saat dilepas, dan gerakan yang
disela di tengah jalan tidak patah.

| Gerakan | Redaman | Kekakuan | Rasanya |
|---|---|---|---|
| `Motion.Sheet`: buka dan tutup layar | 0,72 | 210 | Cair, lewat sedikit lalu kembali |
| `Motion.Flip`: ganti isi 3D | 0,80 | 150 | Berat dan halus |
| `Motion.Pop`: penanda tab | 0,52 | 380 | Muncul membal |
| `Motion.Jump`: ikon melompat | 0,38 | 420 | Lincah |
| `Motion.Morph`: ikon berubah bentuk | 0,62 | 360 | Cepat dan lentur |
| `Motion.Press`: kaca disentuh | 0,40 | 320 | Kenyal |
| `Motion.Reveal`: layar mekar dari tombol | 0,92 | 110 | Lebar dan tenang |
| `Motion.Glide`: benda berat meluncur jauh | 0,66 | 65 | Lambat, sedikit kelewatan |
| `Motion.Settle`: isi layar | 1,00 | 260 | Tenang, tanpa membal |

Redaman lebih kecil berarti lebih membal. Kekakuan lebih besar berarti lebih cepat.

Pecah satu gerakan besar menjadi beberapa tahap dengan `ramp(mulai, selesai, progres)`. Saat pemutar dibuka:
latarnya muncul di 2–40%, bilah tab turun di 0–60%, isinya muncul di 35–95%. Kalau semuanya serempak, hasilnya
terasa seperti sekadar gambar yang dibesarkan.

## 3. Contoh pakai

### Kaca di atas isi layar

```kotlin
val backdrop = rememberGlassBackdrop()
val painter = rememberGlassPainter(refracts = true)

Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().glassBackdrop(backdrop)) { IsiLayar() }
    Canvas(Modifier.fillMaxSize()) {
        val tepi = 16.dp.toPx()
        val bilah = GlassPane(
            Rect(tepi, size.height - 96.dp.toPx(), size.width - tepi, size.height - 32.dp.toPx()),
            radius = 32.dp.toPx(),
        )
        with(painter) {
            drawBackdrop(backdrop, bilah)
            drawLight(bilah)
        }
    }
}
```

Untuk kartu di atas latar yang sudah buram, cukup `Modifier.glass(radius = 24.dp)`.

### Bilah yang memuai jadi layar penuh

```kotlin
val sheet = rememberMorphSheetState()

BoxWithConstraints(Modifier.fillMaxSize()) {
    val tinggi = constraints.maxHeight.toFloat()
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .padding(16.dp)
            .fillMaxWidth()
            .height(64.dp)
            .onGloballyPositioned { sheet.bar = it.boundsInRoot() }
            .sheetDrag(sheet, tinggi)
            .clickable { sheet.open() }
            .graphicsLayer { alpha = 1 - ramp(0f, 0.3f, sheet.progress) },
    ) { IsiBilah() }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                clip = true
                shape = OutlineShape(sheet.outline(size, sheet.radius(27.dp.toPx(), 44.dp.toPx())))
                alpha = ramp(0.02f, 0.4f, sheet.progress)
            }
            .sheetDrag(sheet, tinggi),
    ) { IsiLayarPenuh() }
    if (sheet.isOpen) BackHandler { sheet.close() }
}
```

### Ganti isi 3D dan ikon putar

```kotlin
FlipTransition(foto, forward = true) { GambarFoto(it) }
PlayPauseIcon(playing = berputar, tint = Color.White, modifier = Modifier.size(42.dp))
```

### Denyut mengikuti musik

Dengan Media3 (ExoPlayer), bungkus `AudioSink` di `buildAudioSink` seperti di `playback/PlaybackService.kt`:

```text
BeatAudioSink(DefaultAudioSink.Builder(context).build())
```

Lalu di layar yang berdenyut, nyalakan `BeatMeter.playback.enabled` dan baca `BeatMeter.playback.current()` tiap
bingkai saat menggambar. Hasilnya 0 sampai 1. Contoh lengkapnya di `ui/player/Beat.kt`.

Audio diolah sampai setengah detik sebelum terdengar. `BeatAudioSink` memakai posisi yang sedang terdengar menurut
pemutarnya, jadi denyutnya jatuh tepat di ketukannya, juga setelah lagu digeser, dijeda, atau dipercepat.

## 4. Aturan supaya lancar di 120 Hz

Di 120 Hz, satu bingkai hanya punya waktu 8,3 ms. Penyebab patah-patah di Nautify hampir semuanya sama:
layar disusun ulang padahal cukup digambar ulang.

1. **Baca nilai animasi saat menggambar, bukan di badan composable.** Gunakan `graphicsLayer { }`, `drawBehind { }`,
   atau `Modifier.offset { }`. Hindari `Modifier.alpha(nilai)` dan `Modifier.offset(x = nilai)` untuk nilai yang
   berubah tiap bingkai.
2. **Jangan animasikan warna tema.** Mengubah `MaterialTheme` tiap bingkai menyusun ulang seluruh layar. Ganti
   temanya sekali, dan animasikan warna hanya di latar.
3. **Kirim `State` atau lambda, bukan nilainya**, untuk hal yang sering berubah seperti posisi lagu.
4. **Hindari `SubcomposeAsyncImage` di daftar.** `AsyncImage` ditambah placeholder jauh lebih ringan.
5. **Siapkan layar berat sebelum dibuka.** Layar pemutar selalu tersusun tapi dipotong habis, jadi bingkai
   pertamanya tidak menunggu.
6. **Muat gambar berikutnya lebih dulu**, dan tampilkan versi kecil yang sudah ada di memori selama versi besarnya
   dimuat.
7. **Berhenti menggambar yang tidak terlihat.** Isi di balik layar penuh tidak digambar, dan denyut berhenti saat
   lagu dijeda atau aplikasi tidak tampil.
8. **Minta refresh rate tertinggi** lewat `preferredDisplayModeId` (lihat `MainActivity.requestMaxRefreshRate`).
9. **Nilai kelancaran dari APK rilis.** Compose di APK debug jauh lebih lambat, jadi tidak bisa dijadikan patokan.

Hasilnya di Nautify, dihitung dari jumlah composable yang disusun ulang di uji otomatis:

| Kejadian | Sebelum | Sesudah, dengan semua animasi baru |
|---|---|---|
| Ganti lagu (1,6 detik) | 119.584 | sekitar 1.200 |
| Lagu berjalan (2 detik) | 849 | 31–62 |
| Membuka pemutar (1,5 detik) | tidak diukur | sekitar 500 |

Angka "sebelum" hanya mencakup layar pemutar dan mini player. Angka "sesudah" mencakup seluruh aplikasi.

## 5. Resep kaca 1 mm yang tidak kaku

1 mm sama dengan 6,3 dp. Garis putih rata di sekeliling membuat kaca tipis terlihat seperti plastik kaku.
Yang membuatnya terasa cair:

- **Sudut superelips** (pangkat 2,35), bukan lingkaran, supaya lengkungannya menyambung ke sisi lurus.
- **Kilau memudar di sepanjang tepi**: paling terang di arah cahaya (kiri atas), hilang di tengah, muncul lagi
  lebih redup di seberangnya.
- **Isi terbias hanya di dekat tepi**, paling jauh 17 dp, dengan sedikit pecahan warna.
- **Isi tengah buram**, warnanya dinaikkan 1,35 kali, ditambah rona putih 10%.
- **Bayangan jatuh ke bawah** 7 dp dan hanya di luar kaca.
- **Bereaksi saat disentuh**: melebar sedikit lalu membal, dan arah cahayanya ikut bergeser saat pindah tab.

Kemampuannya berbeda per versi Android, dan dipilih otomatis:

| Android | Yang tampil |
|---|---|
| 13 ke atas | Pembiasan, blur, dan kilau lengkap |
| 12 dan 12L | Blur dan kilau dari gradasi, tanpa pembiasan |
| 8 sampai 11 | Kaca gelap transparan dan kilau dari gradasi |

## 6. Urutan pemasangan

1. Pasang aturan kelancaran dulu. Animasi bagus di layar yang patah-patah tetap terasa jelek.
2. Salin `ui/motion/`, lalu ganti animasi lama dengan nilai di `Motion`.
3. Pasang kaca di satu tempat, biasanya bilah bawah, lalu cek di HP dengan Android 12 ke bawah juga.
4. Tambahkan gerakan besar seperti `MorphSheet` atau `FlipTransition` hanya di satu atau dua tempat utama.
5. Cek dengan animasi HP dimatikan, dengan TalkBack, dan dengan layar diputar.
6. Buat APK rilis, lalu cek di HP dengan **Opsi developer → Tampilkan kecepatan refresh**.

### Menyuruh Claude memasangnya

Buka sesi di proyek aplikasi tujuan, lampirkan file ini dan foldernya, lalu tulis misalnya:

> Pasang gerakan dan kaca dari panduan ini di aplikasi saya. Mulai dari aturan kelancaran, lalu bilah bawah kaca,
> lalu buka detail dari kartu kecil jadi layar penuh. Jangan ubah fungsi yang sudah ada.

## Batasnya

- Tinggi batang di garis waktu adalah pola tetap per lagu, bukan bentuk gelombang asli. Yang mengikuti musik adalah
  denyutnya.
- Kaca yang membiaskan lebih berat daripada kartu biasa. Pakai di satu atau dua permukaan per layar, bukan di tiap
  baris daftar. Untuk daftar, pakai `Modifier.glass` atau warna polos.
