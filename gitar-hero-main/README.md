# Beat MP3 – Guitar Hero Edition

Game rhythm musik 5 jalur bergaya futuristik neon untuk Android native. Mendukung pemutaran file MP3/WAV/M4A/OGG lokal milik pengguna, analisis beat & tempo otomatis (FFT + spectral flux + autokorelasi BPM), editor chart visual, serta dukungan touchscreen dan controller Bluetooth/USB secara penuh offline tanpa iklan.

## Arsitektur Modul (`app/src/main/java/com/example/`)

| Modul | Fungsi |
| :--- | :--- |
| `MainActivity.kt` | Host landscape fullscreen imersif, pemilih audio SAF (`OpenDocument`), dan penerus `KeyEvent`/`MotionEvent`. |
| `BeatMp3ViewModel.kt` | Orkestrasi state MVVM, impor MP3, pipeline analisis background, dan transisi antar layar. |
| `AudioEngine.kt` | Pemutar `MediaPlayer` stabil + jam monotonik presisi tinggi + efek hit/miss `SoundPool`. |
| `BeatAnalyzer.kt` | Dekoder streaming `MediaExtractor` + `MediaCodec`, FFT Radix-2, deteksi onset spektral, estimasi BPM, dan ekstraksi waveform. |
| `NoteGenerator.kt` | Pembangun chart 5 jalur deterministik & musikal (Easy, Normal, Hard, Expert) berdasarkan frekuensi & beat grid asli. |
| `NoteChart.kt` | Model data `Note`, `Difficulty`, `TrackInfo`, `NoteChart`, serta penyimpanan JSON lokal (`ChartStorage`). |
| `BuiltInTrackGenerator.kt` | Synthesizer WAV instrumental offline (3 lagu bawaan) agar game langsung siap dimainkan saat pertama kali dibuka. |
| `GameEngine.kt` | Simulasi rhythm, sinkronisasi `audioOffsetMs`, penilaian `Perfect`/`Great`/`Good`/`Miss`, sustain hold, combo multiplier (1x–4x), dan particle pool. |
| `GameRenderer.kt` | Renderer 2.5D perspective 5 jalur (`Hijau`, `Merah`, `Kuning`, `Biru`, `Oranye`) berbasis Jetpack Compose `Canvas`. |
| `InputController.kt` | Input terpadu multi-touch 5 zona, keyboard Bluetooth/USB, dan gamepad Bluetooth/USB (termasuk trigger analog & D-pad HAT). |
| `ScoreManager.kt` | Penyimpanan high score, akurasi terbaik, max combo, rank (`S+`..`D`), dan riwayat main offline. |
| `SettingsManager.kt` | Offset audio (`-250ms`..`+250ms`), kecepatan note (`0.7x`..`2.0x`), volume SFX, dan binding tombol controller. |

## Kontrol Default

- **Touchscreen:** 5 zona lebar di layar bawah (mendukung multi-touch chord & sustain hold).
- **Keyboard BT/USB:** `A` `S` `J` `K` `L` (juga preset `1`–`5` dan `Z`–`B`, bisa diubah di **Pengaturan**).
- **Gamepad BT/USB:** `L2` `L1` `X` `R1` `R2` (serta D-pad / face buttons, bisa di-remap langsung di **Pengaturan**).
- **Pause:** `Esc` / `P` / `START`.

## Cara Build di AndroidIDE / GitHub / PC

Project ini sudah diringankan (seluruh dependency berat yang tidak dipakai seperti Firebase, Room, Retrofit, Moshi, OkHttp, dan KSP sudah dinonaktifkan, serta alokasi RAM Gradle diturunkan ke `-Xmx2g` dengan `workers.max=2`) agar ringan di HP RAM 8 GB.

### 1. AndroidIDE (Wajib JDK 17+)
Karena Gradle 9.3.1 mewajibkan **JDK 17 atau lebih baru**, error `Gradle requires JVM 17 or later... currently configured to use JVM 8` **tidak bisa dihilangkan dari kode `.kt`/`.xml`**, melainkan harus mengganti versi Java di AndroidIDE:
1. Buka **AndroidIDE → Settings → Gradle / Java**.
2. Pilih **JDK 17** atau **JDK 21** (bukan JDK 8).
3. Jika memakai terminal / Termux di dalam AndroidIDE:
   ```bash
   pkg install openjdk-17
   export JAVA_HOME=/data/data/com.itsaky.androidide/files/usr/opt/openjdk
   java -version
   ```
   Lalu jalankan `./gradlew :app:assembleDebug`.

### 2. Build Otomatis di Cloud (Tanpa Setup JDK di HP)
Repo ini sudah menyertakan **`.github/workflows/build-apk.yml`**. Push project ke GitHub, buka tab **Actions → Build Debug APK**, lalu unduh file **`BeatMP3-debug-apk`** langsung dari browser HP.

### 3. Build di Android Studio (PC)
Buka project hasil ekspor ZIP di Android Studio lalu jalankan `./gradlew assembleDebug` (JDK 17+ sudah bawaan).

## Pengujian Audio Sendiri

Ketuk tombol **Pilih MP3** di layar utama untuk memilih lagu MP3/WAV/M4A/OGG dari penyimpanan HP melalui Android Storage Access Framework (tidak memerlukan izin baca penyimpanan luas). Aplikasi akan otomatis menganalisis tempo, onset beat, dan membuat chart untuk keempat tingkat kesulitan. Gunakan tombol **Chart** untuk menyempurnakan posisi note secara manual.
