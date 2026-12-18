# GG4

GG4 is an Android ARM64 emulator based on the CB183 Bionic build. It targets Android 12 and later. No games are included.

[Download GG4 for Android](https://github.com/ggtechgaming1-crypto/GG4/raw/refs/heads/main/downloads/GG4.zip)

Extract the ZIP, install GG4.apk and open GG4. Keep the previous app installed while testing. Game directories on shared storage are reused. Private preferences, imported drivers and private saves are separate. Deleting shared games affects both apps.

## Baseline

The original CB183 test reached playable combat in Captain Blood (CUSA50160) on a OnePlus CPH2723 at a 960×540 output size. The two reported screenshots showed 53 and 59 FPS. These are snapshots, not an average. The GG4 package changes the displayed app name and identity while retaining every native library from that test. Device verification of the renamed build is pending.

The package is com.ggtech.gg4. The frontend retains legacy storage paths and internal JNI names for compatibility. The baseline APK was packaged from the tested binary. A source build compiles the Kotlin, Java and frontend C++ code again and is not bit-identical to it.

## Development

The GitHub Actions workflow builds GG4-dev.apk as com.ggtech.gg4.dev. This isolates debug signing and testing from the installed GG4 baseline. It caches Gradle work and checks the runtime digest. Do not commit signing credentials. Use a separately managed signing key for production builds.

For a local build, use Linux, Android SDK 35, NDK, CMake 3.22.1, Gradle 8.10.2, JDK 17 and Python 3.10 or later.

```sh
bash scripts/prepare.sh
python3 scripts/check_display.py
gradle :app:assembleDebug --build-cache
python3 scripts/prepare.py --check-build app/build/outputs/apk/debug/app-debug.apk
```

The bootstrap archive in downloads holds the original GG4 APK. Its SHA-256 is pinned in scripts/prepare.py. Replacing it with a workflow artifact will break the hash check. The launcher and native frontend are editable. The emulator runtime, display bridge and drivers are prebuilt dependencies. The CB183 marker code and regression test are in tools/cb183. See [the runtime notes](tools/cb183/README.md) and [display tests](DISPLAY.md).

## Credits

Based on the work of GG Tech Gaming, shadPS4, Bachata S4, FEX, Winlator, Mesa Turnip and AdrenoTools contributors. Third-party components retain their respective licenses and notices.
