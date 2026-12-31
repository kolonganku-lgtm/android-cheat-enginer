# Android Cheat Engine (AetherSX2)

## 1. Buat AetherSX2 bisa di-debug (wajib tanpa root)
**Backup memory card dan save state dulu**: APK bertanda tangan baru mengharuskan uninstall versi lama.

    apktool d aethersx2.apk -o aether
    # AndroidManifest.xml: tambahkan android:debuggable="true" pada <application>
    apktool b aether -o mod.apk
    zipalign -p 4 mod.apk aligned.apk
    keytool -genkey -v -keystore my.jks -keyalg RSA -validity 10000 -alias k
    apksigner sign --ks my.jks --out aether-debug.apk aligned.apk

Cek: `adb shell run-as xyz.aethersx2.android id` harus menampilkan uid aplikasi, bukan error.

## 2. Pakai
1. Build: buka folder di Android Studio, lalu Run.
2. Aktifkan Shizuku (Wireless debugging).
3. Jalankan game, buka Android Cheat Engine, tekan Mulai Overlay (izinkan overlay dan Shizuku).
4. CE > Region > Scan awal > ubah nilai di game > Cari =. Ulangi sampai hasil sedikit.
5. Isi nilai baru, ketuk alamat untuk menulis.

## 3. Membuat PNACH
1. Temukan alamat, isi nilai yang diinginkan, lalu **tekan lama** hasilnya.
2. Tekan Salin PNACH, tempel ke file bernama `<CRC game>.pnach`.
3. Taruh di folder `cheats` emulator, aktifkan Cheats di pengaturan, lalu muat ulang game.

Alamat hanya benar jika region yang dipilih berawal tepat di RAM PS2.
