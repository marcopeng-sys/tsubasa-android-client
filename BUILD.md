# Reproducible source inputs (prototype)

Do not use private caches or signer for public builds. This tree holds only tracked app source, synthetic tests, dependency pins and notices. A source build is intentionally explicit and fails closed on missing prerequisites. No release publication is enabled.

Install JDK 17, Gradle 8.13, SDK API35, build-tools 35.0.0, NDK 28.2.13676358. Use official Go 1.27.3 for Yamabiko/gomobile and official Go 1.26.0 for sing-box. Set `ANDROID_HOME`, `ANDROID_SDK_ROOT`, `ANDROID_NDK_HOME`; `GO27` and `GO26` to actual compiler paths. Keep Go module sumdb enabled. 
```sh
bash scripts/build-native.sh
bash scripts/test-host.sh
gradle -p android --no-daemon :app:assembleDebug
```
The default output is ARM64. Use `-Pemulator` for x86_64 (separate package build for testing, not the previously used synthetic UI test mode). Debug signing is ephemeral and solely local. Release signing is not configured.

Pin verification logs can be generated locally. For public binary distribution, complete the separate release obligations in THIRD_PARTY_NOTICES.md. The public native rebuild workflow template has not been executed against this independent repo; a private baseline app compilation does not certify it. Build outputs and dependency downloads are ignored by Git. Do not commit them.

The APNIC allocation asset is a 5,497-prefix snapshot (from public delegation data dated 2026-12-24). Route-plan digest checking in source prevents silent changes. Allocation country is not authoritative geolocation. See APNIC Resource ranges by RIR.
