# Tsubasa Android Client

Unofficial, noncommercial, source-available Android client experiment for your own authorized servers. Early alpha source preview; not an upstream project, not a commercial product or service, and not an audited security product.

## Features and limitations

- Android 10+; ARM64 phones. Tsubasa uses pinned Yamabiko v310.34 and an Android VPN adapter, four transport paths, TCP streams and optional experimental UDP streams.
- Seven local profile types: Tsubasa, Hysteria 2, bandwidth-configured Hysteria 2, VLESS REALITY, VLESS WebSocket TLS, Trojan TLS, VLESS TCP TLS Vision. The optional standard profile engine is a separately executed sing-box binary through a local authenticated SOCKS bridge; see licensing and distribution gates below.
- Bounded node-list YAML file and HTTPS URL import with a review step. It does not interpret whole Clash configs, proxy groups, external rule providers, or arbitrary executable core configs. No subscriptions or server access included.
- Global mode is recommended. The experimental CN/LAN split is based on an APNIC allocation snapshot, not domain policy or authoritative geolocation; some applications can fail. WeChat bypass is independent and opt-in. No kill switch or always-on support. The phone can restore ordinary network access on disconnect; it is not a no-leak claim.
- Tunnel status is not a guarantee of Internet reachability. Tsubasa path RTT is a transport diagnostic, not an end-to-end response time. Private profile material is stored locally using Android Keystore only when requested; do not commit your credentials. Server TLS verification is on by default. No app telemetry service.
- Version 0.1.0-alpha.1 source preparation: no binary release, signing scheme, production service, or field reliability claim. The private application and its signing identity are not included and cannot be upgraded by this package.

## Build (local or manual CI)

Requires Linux x86_64, JDK17, Gradle 8.13, SDK platform 35/build-tools 35.0.0, Android NDK 28.2.13676358, Go 1.27.3 and Go 1.26.0. Use only authentic upstream downloads, verify exact commit/digests and keep module verification enabled. See [BUILD.md](BUILD.md). The checked-in workflow has **no binary upload or release step**, and should be run only after the relevant license checks.

## License

This client is a noncommercial/source-available project pending final release review. It preserves the upstream Yamabiko and Tsubasa PolyForm Noncommercial 1.0.0 notices; do not describe the project as OSI-open-source. sing-box remains a distinct GPL-3.0-or-later executable and is not relicensed by this repository. Before distributing a combined APK, resolve the license compatibility question and provide complete corresponding source and build instructions for the actual GPL component, all applicable third-party notices, and its full GPL text. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Use only your own authorized servers and networks. No endorsement by AFK-in-RL, SagerNet, heiher or any third-party service is implied.
