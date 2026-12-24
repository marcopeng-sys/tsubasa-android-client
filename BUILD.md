# Tsubasa-only Android source build

Requires Linux x86_64, JDK 17, Gradle 8.13, Android SDK 35/build-tools 35.0.0, NDK 28.2.13676358, official Go 1.27.3. Set ANDROID_HOME, ANDROID_SDK_ROOT, ANDROID_NDK_HOME, and GO27. Module checksum verification remains enabled.

```sh
bash scripts/build-native.sh
bash scripts/test-host.sh
gradle -p android --no-daemon :app:assembleDebug
python3 smoke/verify_tsubasa_only.py android/app/build/outputs/apk/debug/app-debug.apk arm64-v8a
```

The default product is ARM64. Use `-Pemulator` to build x86_64 locally for a distinct runtime check. No release signing or automatic release is configured by this source-only workflow. Do not redistribute development signing keys.

The Yamabiko source commit, Tsubasa version, exact Go module lock and gomobile input version are pinned in scripts/native-lock. The pre-existing verified Dev12 AAR that the isolated local compile can reuse has SHA256 `94af2e991db7982e799fc43c84e3e0273e6bbb3be64d04d14f22d38f2791d050`, and contains ARM64 libgojni.so SHA256 `68625d0bd538a10d3e6fa67b8f78d02edeb3145556228ab11e4968cf9f9604ec`. These are fingerprints of a previously compiled binding, not a claim a fresh toolchain will yield identical bytes. No private artifacts are required by the source rebuild script.

Complete component licenses, actual source refs, and corresponding source inputs are documented in THIRD_PARTY_NOTICES.md. Tsubasa and Yamabiko are PolyForm Noncommercial source-available. No other proxy core or bridge is built into this candidate.
