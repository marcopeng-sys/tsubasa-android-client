# Tsubasa iOS 0.1.0-alpha.1 — unsigned developer preview

A first experimental iOS companion for Tsubasa, based on the public Yamabiko 310.34 native core.

- iOS 16+ · ARM64 · Global-only VPN architecture.
- Local YAML import, profile selection/management, shared Keychain design for credentials and native connection status.
- No bundled server, account, PSK or telemetry.
- Verified build: Go importer (six suites, including 68 passing test/subtest markers), host Swift contract, Xcode 16.4 app + Packet Tunnel extension compile, static ARM64 bundle checks.

**Simulator preview:** the screenshot is the actual production UI launched on an iPhone 16 Pro simulator (iOS 18.5), disconnected with no imported profiles. The red encrypted-profile-store warning is real: this disposable simulator has no properly provisioned shared Keychain entitlement. No connection was attempted.

**Not install-ready.** The app bundle and extension are unsigned; no physical iPhone installation, real VPN connection, routing or reliability tests have been completed. Use your own legitimate Apple signing/provisioning and Network Extension/Keychain entitlements if building for a device. No App Store commitment, split-tunnel, per-app routing or kill-switch claim. 

The exact unsigned app ZIP is included for developer inspection. Source overlay, pinned upstream revision/modules, corrected tests and reproduction recipe are in the source ZIP. Retain the companion license ZIP and all attribution. Free for noncommercial use; source available under PolyForm Noncommercial 1.0.0. Original upstream credit: AFK-in-RL ([Yamabiko](https://github.com/AFK-in-RL/yamabiko) / [Tsubasa](https://github.com/AFK-in-RL/tsubasa)).
