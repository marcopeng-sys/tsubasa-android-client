# Tsubasa Android Client

**A personal VPN client for unreliable links, powered by Tsubasa.**

When a network drops packets, a fast connection on paper can still feel slow. Tsubasa is designed for these conditions: its error correction and multiple transport paths can recover missing packets without waiting for every retransmission. This project brings that experience to Android for people who run their own authorized VPN servers.

**Status:** Early alpha · Android 10+ · ARM64 · Noncommercial · Unofficial

> **APK availability:** This candidate is a prerelease under testing. Please watch [Releases](https://github.com/marcopeng-sys/tsubasa-android-client/releases) for the first build.

## What makes this different?

- **Built for packet loss:** Tsubasa's forward error correction and multipath transport aim to keep connections moving when a link is unreliable. This costs some extra bandwidth and CPU, especially on lossy paths.
- **An actual Android VPN:** Android VPN adapter with a simple connection screen, global routing, user-selectable app bypass (optional WeChat shortcut), and optional LAN-only or CN/LAN app + IP split.
- **Bring your own server:** YAML node-list import (file or HTTPS URL), profile selection, optional encrypted on-device storage, and verified HTTPS URL import by default. No bundled accounts, subscriptions, servers or keys.
- **Tsubasa-only standalone build:** Uses the native Yamabiko Android adapter. Other proxy protocol engines and their bridge are intentionally not included in this candidate. Unsupported nodes are skipped during import; no fallback engine or account included.

## Start here

1. Learn about the transport in the upstream [Tsubasa](https://github.com/AFK-in-RL/tsubasa) and [Yamabiko](https://github.com/AFK-in-RL/yamabiko) repositories. Use only servers and networks you own or are authorized to use.
2. Explore the [sample YAML](examples/sample.yaml) with placeholders; it is not a working free VPN subscription.
3. Developers can follow [BUILD.md](BUILD.md) for pinned source inputs and local build steps. The independent native-from-source CI template has not yet been executed; there is **no release or binary upload step** in the workflow.

## Current progress

| Feature | Status |
| --- | --- |
| Tsubasa Android client adapter, TCP streams and four transport paths | Alpha source |
| Local YAML profiles and optional encrypted profile storage | Alpha source |
| Global plus user-selected app bypass | Alpha source |
| LAN-only or CN/LAN app + IP split | Experimental |
| App-aware internal routing | Experimental; unknown and protected owners proxy |
| Selected-line latency and raw path loss estimates; FEC session counts | Alpha source |
| Public signed APK and reproducible release verification | In preparation |

This standalone source candidate is `0.1.0-alpha.5` (Tsubasa only). The ARM64 app uses pinned verified upstream native inputs; the independent native source rebuild remains a separate verification item. Global mode is currently recommended. The precise CN/LAN split uses public APNIC IP allocations and Android socket ownership, not authoritative geolocation or domain rules. Protected apps (including ChatGPT), system UIDs, unknown package owners and DNS remain tunneled. It requests Android package visibility solely to resolve local socket ownership; no app inventory is uploaded. Global remains recommended for new installations. An explicitly selected alpha.3 preset migrates on upgrade. Local-only app selection excludes shared UIDs and the VPN app itself; an explicit user choice bypasses the whole VPN for that app. There is no kill switch or always-on guarantee. Optional UDP streams are experimental. Tsubasa transport RTT is not end-to-end application latency. Raw per-path rolling session loss estimates (up/down) are pre-FEC path observations, not end-to-end application loss. Missing or invalid samples display “—”. FEC session counters are recovered/delivered source data, not an estimate of remaining application packet loss. No app telemetry service is included.

## Help build it

If you are experimenting with Tsubasa on a high-loss or unstable connection, your observations are especially useful.

- **Star or watch** the repository if this is a project you want to follow.
- **Fork** it if you want to explore the Android integration or propose improvements.
- **Open an [issue](https://github.com/marcopeng-sys/tsubasa-android-client/issues)** with Android version, app version, transport, Wi-Fi/mobile network, behavior and sanitized logs. Never include PSKs, subscription URLs, private addresses or credentials.
- **Contribute:** reproducible device tests, latency/packet-loss reporting, efficient background operation, routing policy and accessible UI improvements are welcome. Please keep changes small and include a test case.

## License and acknowledgements

This is an independent, **noncommercial, source-available** hobby project, not an official upstream client and not an audited security product. It is not OSI-open-source. Tsubasa and Yamabiko use the PolyForm Noncommercial 1.0.0 license; their original LICENSE and Required Notices are retained. The standalone source and binary intentionally omit sing-box, HEV and their related runtime paths. The actual linked native dependency license texts and required notices are retained, and exact source/bootstrap pins are documented. Combined-engine builds are a separate project and remain under licensing review. See [LICENSE](LICENSE), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [BUILD.md](BUILD.md).

Thanks to [AFK-in-RL](https://github.com/AFK-in-RL) for Tsubasa and Yamabiko, and the maintainers of the other components. No affiliation or endorsement is implied.

---

**中文简介：** 一个面向高丢包、非稳定网络的非官方安卓 Tsubasa 客户端实验项目。支持自主 VPS、配置导入及多个线路配置。此版本为待测试的候选版本，欢迎提供脱敏的实际测试反馈、提交问题或 Fork。仅限合法授权的网络与非商业用途。
