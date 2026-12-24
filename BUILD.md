# Tsubasa-only Android source build

Requires Linux x86_64, JDK 17, Gradle 8.13, Android SDK 35/build-tools 35.0.0, NDK 28.2.13676358, official Go 1.27.3. Set ANDROID_HOME, ANDROID_SDK_ROOT, ANDROID_NDK_HOME, and GO27. Module checksum verification remains enabled.

```sh
bash scripts/build-native.sh
bash scripts/test-host.sh
gradle -p android --no-daemon :app:assembleDebug
python3 smoke/verify_tsubasa_only.py android/app/build/outputs/apk/debug/app-debug.apk arm64-v8a
```

The default product is ARM64. Use `-Pemulator` to build x86_64 locally for a distinct runtime check. No release signing or automatic release is configured by this source-only workflow. Do not redistribute development signing keys.

The Yamabiko source commit, Tsubasa version, Go module lock and gomobile input version are pinned. The original standalone native extension and selected-path patch are included under native-patches; no other engine is built. Fresh native build sets GOFLAGS=-trimpath and the explicit official gomobile bind -trimpath flag to exclude local build directories from the released binding. The exact compiled AAR and native SHA256 are recorded by the release acceptance process.

Complete component licenses, actual source refs, and corresponding source inputs are documented in THIRD_PARTY_NOTICES.md. Tsubasa and Yamabiko are PolyForm Noncommercial source-available. No other proxy core or bridge is built into this candidate.
