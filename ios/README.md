# Tsubasa iOS — developer preview (0.1.0-alpha.1)

Free for noncommercial use; source available under the PolyForm Noncommercial License 1.0.0. This is an independent client adaptation of [Yamabiko](https://github.com/AFK-in-RL/yamabiko) / [Tsubasa](https://github.com/AFK-in-RL/tsubasa), not an upstream endorsement or official iOS store release.

**Experimental, unsigned, and not installation-ready.** The ARM64 iOS 16+ app and Network Extension were compiled and linked using Xcode 16.4. The Go importer ran six test suites (68 PASS markers, including subtests); a host Swift contract smoke and independent bundle checks passed. Physical iPhone installation, Network Extension entitlement signing, shared Keychain behavior, actual VPN traffic, sleep/reconnect and long-term operation remain untested. No App Store commitment or kill-switch, split-routing, WeChat bypass or IPv6 leak-prevention claim.

## What it contains

- SwiftUI local YAML import, selection and local profile management.
- Global-only IPv4 packet tunnel using the pinned Yamabiko/Tsubasa protocol implementation; only the selected authorized peer is used.
- Shared Keychain design for profile data. OS provider configuration stores opaque IDs, not plaintext credentials.
- Native status fields for measured paths, RTT and directional wire loss, only when available. These are not post-FEC residual loss.
- No bundled server, account or production PSK. There is no remote subscription or telemetry feature.

The sample test files under `overlay/mobile/testdata/` are synthetic, intentionally non-routable `.invalid` endpoints and test-only dummy strings. They are not server credentials and are not compiled into the app.

## Build the unsigned app yourself

Use a legitimate Mac with Xcode 16.4 or compatible later version, Go 1.27.3, XcodeGen 2.49.1 or compatible version, `git` and Python 3. This archive contains the exact project-specific overlay and corrected tests. The upstream public repository is fetched at the SHA in `SOURCE-LOCK.txt`; exact resolved `go.mod` and `go.sum` are in `locks/`.

```sh
shasum -a 256 -c SHA256SUMS
bash build-unsigned.sh --approved-unsigned-build "$PWD/../tsubasa-ios-build"
```

Use a new output directory. The recipe verifies original upstream locks and pinned YAML dependency hashes, runs host tests, binds Go Mobile, verifies final resolved module locks, and builds both targets with code signing disabled. It produces an `.app` bundle, not a provisioned IPA. This packaged recipe adds final lock comparison to the tested CI recipe; compiler and source versions remain pinned.

To run on your own iPhone, you need your own legitimate Apple signing identity and provisioning with the required Network Extension and shared Keychain capabilities for both targets; adjust unique bundle IDs and entitlement group consistently. Do not assume a free personal team supports these entitlements. This release does not offer shared signing credentials, an App Store version or a bypass. Start from your own authorized Tsubasa server profile; never reuse the same assigned inner address for simultaneous devices.

## License and attribution

The full upstream Yamabiko/Tsubasa licenses and required notices, as well as the Go module and toolchain license notices, are provided in `licenses/`. Preserve attribution and all applicable notices for redistribution. Commercial use is not licensed by this release. The official Go module checksums authenticate downloaded dependencies.

Public upstream sources:
- https://github.com/AFK-in-RL/yamabiko/tree/90e58af184911a80f76281f2c586c2ca544f3592
- https://github.com/AFK-in-RL/tsubasa/tree/3a8e12a849bc0fed77b96d8869ab92fcabb1a43f
- https://developer.apple.com/documentation/networkextension/nepackettunnelprovider
- https://developer.apple.com/documentation/xcode/configuring-keychain-sharing
