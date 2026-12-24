# Tsubasa Client

**A personal VPN client for unreliable links, powered by Tsubasa.**

When a network drops packets, a fast connection on paper can still feel slow. Tsubasa is designed for these conditions: its error correction and multiple transport paths can recover missing packets without waiting for every retransmission. This project brings that experience to Android, Windows and OpenWrt, plus an unsigned iOS developer preview, for people who run their own authorized VPN servers.

**Status:** Early alpha · Android 10+ ARM64 · Windows x64 preview · OpenWrt ARM64 preview + optional LuCI GUI · iOS 16+ unsigned developer preview · Noncommercial · Unofficial

> **Android download:** [0.1.0-alpha.5 prerelease](https://github.com/marcopeng-sys/tsubasa-client/releases/tag/v0.1.0-alpha.5) · [ARM64 APK](https://github.com/marcopeng-sys/tsubasa-client/releases/download/v0.1.0-alpha.5/Tsubasa-Android-Client-0.1.0-alpha.5-arm64.apk) · [Corresponding source ZIP](https://github.com/marcopeng-sys/tsubasa-client/releases/download/v0.1.0-alpha.5/TSUBASA-ANDROID-CLIENT-0.1.0-alpha.5-SOURCE.zip). Bring your own authorized server. Alpha, not production-ready.

## Windows preview

> **Windows x64 download:** [0.1.0-alpha.1 prerelease](https://github.com/marcopeng-sys/tsubasa-client/releases/tag/windows-v0.1.0-alpha.1) · [Portable ZIP](https://github.com/marcopeng-sys/tsubasa-client/releases/download/windows-v0.1.0-alpha.1/Tsubasa-Windows-Client-0.1.0-alpha.1-x64.zip) · [Corresponding source ZIP](https://github.com/marcopeng-sys/tsubasa-client/releases/download/windows-v0.1.0-alpha.1/Tsubasa-Windows-Client-0.1.0-alpha.1-source.zip).

An independent native Windows WinForms interface uses the unmodified Yamabiko 310.34 CLI core and signed Wintun library. It provides local YAML import, encrypted profiles, a compact single-window dashboard, live core/path statistics and system-tray minimize/restore/stop. See [Windows README and shared YAML guide](windows/README.md), [source and build](windows/) and [release notes](windows/RELEASE-NOTES.md).

Windows 10 (1809+) / 11 x64 with .NET Framework 4.7+ and system curl with UnixSockets. Windows is **Tsubasa-only**, Global IPv4 with on-link routes retained and core IPv6 blocking. It does not include Android's per-app/CN/LAN split, other VPN protocols, remote subscription import, a kill switch, auto-connect or startup. The wrapper is unsigned; Wintun retains its original publisher signature. Controlled Windows runner testing does not establish general production network, UAC/driver or hardware compatibility. Bring your own authorized server and use distinct device-assigned inner IPv4 addresses on concurrent clients.

## OpenWrt preview

> **OpenWrt / ImmortalWrt download:** [0.1.0-alpha.1 prerelease](https://github.com/marcopeng-sys/tsubasa-client/releases/tag/openwrt-v0.1.0-alpha.1) · [ARM64 IPK](https://github.com/marcopeng-sys/tsubasa-client/releases/download/openwrt-v0.1.0-alpha.1/tsubasa-openwrt-client_310.34-3_aarch64_cortex-a53.ipk) · [x86_64 test IPK](https://github.com/marcopeng-sys/tsubasa-client/releases/download/openwrt-v0.1.0-alpha.1/tsubasa-openwrt-client_310.34-3_x86_64.ipk) · [Corresponding source ZIP](https://github.com/marcopeng-sys/tsubasa-client/releases/download/openwrt-v0.1.0-alpha.1/tsubasa-openwrt-client-alpha.1-source.zip) · [SHA256SUMS](https://github.com/marcopeng-sys/tsubasa-client/releases/download/openwrt-v0.1.0-alpha.1/SHA256SUMS).

An independent Tsubasa-only OpenWrt 24.10 opkg package wraps the pinned official Yamabiko 310.34 core. It provides loopback SOCKS5, UCI settings and procd service control. Disabled by default, blank endpoint/inner address/DNS, no credentials or automatic connection. It does **not** take over TUN, NAT, firewall, DNS or system routing. No direct YAML importer; manually configure your own authorized server using [installation, profile mapping and build guide](openwrt/openwrt-ipk/README.md).

ARM64 `aarch64_cortex-a53` is the target package; the x86_64 IPK is for testing only. Actual isolated OpenWrt 24.10.1 x86 VM tested install/start/SOCKS TCP transfer/stop/uninstall; ARM static ELF and package structure verified. Physical ARM64 router and optional Nikki/Mihomo chaining are **not yet verified**. Optional UDP streams are experimental. The standalone source ZIP includes the scoped CI recipe; its nested copy in this multi-platform repo does not trigger a workflow. Noncommercial, source-available only.

### Optional native LuCI companion

> **LuCI download:** [0.1.0-alpha.1 prerelease](https://github.com/marcopeng-sys/tsubasa-client/releases/tag/openwrt-luci-v0.1.0-alpha.1) · [Architecture-independent GUI IPK](https://github.com/marcopeng-sys/tsubasa-client/releases/download/openwrt-luci-v0.1.0-alpha.1/luci-app-tsubasa-client_0.1.0-1_all.ipk) · [Corresponding source ZIP](https://github.com/marcopeng-sys/tsubasa-client/releases/download/openwrt-luci-v0.1.0-alpha.1/tsubasa-luci-alpha.1-source.zip) · [SHA256SUMS](https://github.com/marcopeng-sys/tsubasa-client/releases/download/openwrt-luci-v0.1.0-alpha.1/SHA256SUMS).

Install the matching base `tsubasa-openwrt-client_310.34-3` IPK for your device **first**, then install the optional `luci-app-tsubasa-client` IPK. Open **Services → Tsubasa Client** in LuCI. Refresh or sign in again after installation. The native dashboard provides scoped configuration, write-only PSK entry and explicit Save, Start, Apply and Stop. It reports local service readiness, not tunnel latency or remote connectivity. There is no direct YAML import and no firewall, NAT, DNS, TUN, routing or Nikki takeover. Use your own authorized server and trusted HTTPS management access. See [LuCI companion guide](openwrt/luci/openwrt-luci/README.md).

Actual authenticated Chrome/OpenWrt 24.10.1 x86 VM tests passed installation, anonymous/read-only ACL denial, masked root-only PSK handling, configuration without auto-start, Start and independent SOCKS TCP transfer, Apply/Stop, unchanged network/firewall/DHCP/routes and companion uninstall preserving the base package. The architecture-independent GUI is intended to accompany the ARM64 base package, but physical ARM64 router and Nikki chaining remain **unverified**. Noncommercial alpha; not a security audit.

## iOS developer preview

> **iOS 16+ ARM64 developer preview:** [0.1.0-alpha.1 prerelease](https://github.com/marcopeng-sys/tsubasa-client/releases/tag/ios-v0.1.0-alpha.1) · [Unsigned app bundle ZIP](https://github.com/marcopeng-sys/tsubasa-client/releases/download/ios-v0.1.0-alpha.1/Tsubasa-iOS-v0.1.0-alpha.1-UNSIGNED.app.zip) · [Corresponding source ZIP](https://github.com/marcopeng-sys/tsubasa-client/releases/download/ios-v0.1.0-alpha.1/Tsubasa-iOS-v0.1.0-alpha.1-SOURCE.zip) · [Required license notices](https://github.com/marcopeng-sys/tsubasa-client/releases/download/ios-v0.1.0-alpha.1/Tsubasa-iOS-v0.1.0-alpha.1-LICENSES.zip).

An experimental native SwiftUI client with a Global IPv4 Packet Tunnel extension, local YAML import, profile management and shared Keychain design. The actual unsigned app and extension compiled and linked on Xcode 16.4; Go import and host Swift contract tests passed. An actual iPhone 16 Pro simulator (iOS 18.5) rendered the UI disconnected. The simulator intentionally had no authorized profile or provisioned shared Keychain; its warning is real. There has been **no iPhone installation or actual iOS VPN traffic test**. The unsigned artifact is not install-ready; developers must use their own legitimate signing and Network Extension/Keychain provisioning. No App Store promise, per-app/region split, kill switch or bundled credentials. See [iOS source and build guide](ios/README.md) and [release notes](ios/RELEASE-NOTES.md).

## Create your Tsubasa profile YAML (offline)

> **YAML Tools download:** [0.1.0-alpha.1 prerelease](https://github.com/marcopeng-sys/tsubasa-client/releases/tag/yaml-tools-v0.1.0-alpha.1) · [Offline builder + bilingual quick start ZIP](https://github.com/marcopeng-sys/tsubasa-client/releases/download/yaml-tools-v0.1.0-alpha.1/Tsubasa-YAML-Tools-0.1.0-alpha.1.zip) · [SHA256SUMS](https://github.com/marcopeng-sys/tsubasa-client/releases/download/yaml-tools-v0.1.0-alpha.1/SHA256SUMS).

**[Download the offline HTML profile builder](https://raw.githubusercontent.com/marcopeng-sys/tsubasa-client/main/tools/offline-profile-builder/tsubasa-profile-builder.html)** · [View file / Download raw](tools/offline-profile-builder/tsubasa-profile-builder.html) · [Quick start and bilingual AI prompts](tools/offline-profile-builder/QUICKSTART.md)

Save the HTML file locally (use **Download raw file** or **Save link as** if the browser shows code), then open it in your browser. No web service, account, network requests, or telemetry are required. It formats parameters already assigned by your authorized Tsubasa server; it does not provision a server, create working credentials, assign addresses, or test connectivity. The preview hides passwords; the downloaded YAML contains plaintext credentials, so keep it private.

- **Android and Windows:** import the generated local YAML. The Windows alpha.1 standalone client uses the same tested profile schema.
- **iOS:** the developer preview includes the same local YAML importer; actual provisioning and device import remain untested.
- **OpenWrt:** configure authorized values manually using the optional LuCI dashboard, or UCI and the root-only PSK file. Neither package imports this YAML directly.
- Optional copyable [English AI prompt](tools/offline-profile-builder/QUICKSTART.md#copyable-english-prompt) and [中文提示词](tools/offline-profile-builder/QUICKSTART.md#可复制中文提示词). Use placeholders in cloud AI and replace private values locally.

## Screenshots

Actual client screenshots from controlled synthetic tests, cropped to remove the Windows desktop and Android status bar. No private server details, accounts, credentials, or production performance claims.

<p align="center">
  <img src="docs/images/android-alpha5-controlled.png" width="290" alt="Android alpha.5 connected in a controlled emulator test with four active paths and live transport statistics">
  <br><sub><strong>Android alpha.5.</strong> API 35 emulator and synthetic test link; four active paths and actual observed transport counters. Not an internet speed benchmark.</sub>
</p>

<p align="center">
  <img src="docs/images/windows-alpha1-controlled.png" width="680" alt="Windows alpha.1 native single-window dashboard with a synthetic imported profile and disconnected state">
  <br><sub><strong>Windows alpha.1.</strong> Actual Windows test of the released executable after a synthetic local profile import; disconnected, so live measurements correctly remain unavailable.</sub>
</p>

<p align="center">
  <img src="docs/images/ios-alpha1-simulator-disconnected.png" width="290" alt="Actual iPhone 16 Pro iOS 18.5 simulator showing Tsubasa disconnected and a shared Keychain provisioning warning">
  <br><sub><strong>iOS alpha.1 developer preview.</strong> Actual launched production UI in an iPhone 16 Pro simulator (iOS 18.5), no saved profiles and no VPN connection. The red provisioning warning is expected on this unprovisioned simulator; no physical device test.</sub>
</p>

<p align="center">
  <img src="docs/images/openwrt-luci-alpha1-controlled.png" width="760" alt="Actual OpenWrt LuCI Tsubasa configuration dashboard, stopped and blank before synthetic test settings">
  <br><sub><strong>OpenWrt LuCI alpha.1.</strong> Actual authenticated browser UI in an isolated OpenWrt 24.10.1 x86 VM, default stopped and unconfigured. A separate live SOCKS transfer and service lifecycle test passed. No physical ARM64 or Nikki test.</sub>
</p>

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
| Global plus user-selected app bypass | Current signed Android 12L/35 emulator tests verified |
| LAN-only or CN/LAN app + IP split (Android 13+) | Experimental; current CN/LAN verified; LAN-only previously passed alpha.4 |
| App-aware internal routing | Experimental; unknown and protected owners proxy |
| Selected-line RTT, directional raw path loss and FEC session counters | Alpha.5 published; clean native samples verified |
| Public signed ARM64 APK and exact corresponding source | Published alpha.5; SHA-256 verified |

The current Android preview is `0.1.0-alpha.5` (Tsubasa only). The ARM64 app uses pinned verified upstream native inputs; the independent native source rebuild remains a separate verification item. Global mode is the fresh-install default and is recommended. Android 10–12 support Global and explicit per-app bypass; the optional LAN-only and CN/LAN precise-routing modes require Android 13 or newer. The precise CN/LAN split uses public APNIC IP allocations and Android socket ownership, not authoritative geolocation or domain rules. Protected apps (including ChatGPT), system UIDs, unknown package owners and DNS remain tunneled. It requests Android package visibility solely to resolve local socket ownership; no app inventory is uploaded. Global remains recommended for new installations. An explicitly selected alpha.3 preset migrates on upgrade. Local-only app selection excludes shared UIDs and the VPN app itself; an explicit user choice bypasses the whole VPN for that app. There is no kill switch or always-on guarantee. Optional UDP streams are experimental. Tsubasa transport RTT is not end-to-end application latency. Alpha.5 displays each path’s raw upstream/downstream loss estimate (before FEC), the minimum observed tunnel RTT, and FEC recovered/delivered session counts. Missing estimates show —; these are rolling native observations, not application-level residual packet loss. The controlled nonzero induced-loss/FEC combination was not established in the current test; see the [release notes](https://github.com/marcopeng-sys/tsubasa-client/releases/tag/v0.1.0-alpha.5) for the verified scope. No app telemetry service is included.

## Help build it

If you are experimenting with Tsubasa on a high-loss or unstable connection, your observations are especially useful.

- **Star or watch** the repository if this is a project you want to follow.
- **Fork** it if you want to explore the Android integration or propose improvements.
- **Open an [issue](https://github.com/marcopeng-sys/tsubasa-client/issues)** with Android version, app version, transport, Wi-Fi/mobile network, behavior and sanitized logs. Never include PSKs, subscription URLs, private addresses or credentials.
- **Contribute:** reproducible device tests, latency/packet-loss reporting, efficient background operation, routing policy and accessible UI improvements are welcome. Please keep changes small and include a test case.

## License and acknowledgements

This is an independent, **noncommercial, source-available** hobby project, not an official upstream client and not an audited security product. It is not OSI-open-source. Tsubasa and Yamabiko use the PolyForm Noncommercial 1.0.0 license; their original LICENSE and Required Notices are retained. The standalone source and binary intentionally omit sing-box, HEV and their related runtime paths. The actual linked native dependency license texts and required notices are retained, and exact source/bootstrap pins are documented. Combined-engine builds are a separate project and remain under licensing review. See [LICENSE](LICENSE), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [BUILD.md](BUILD.md).

Thanks to [AFK-in-RL](https://github.com/AFK-in-RL) for Tsubasa and Yamabiko, and the maintainers of the other components. No affiliation or endorsement is implied.

---

**中文简介：** 一个面向高丢包、非稳定网络的非官方多平台 Tsubasa 客户端实验项目。支持自主 VPS、配置导入及多个线路配置。安卓已发布 Alpha.5 预览版，默认 Global，支持自选应用直连，Android 13+ 可选 LAN/CN 分流，新增四路径上下行原始丢包统计及 FEC 已恢复/已交付计数（并非应用最终丢包率），欢迎提供脱敏的实际测试反馈、提交问题或 Fork。新增 Windows x64 Alpha.1 独立预览版，支持原生单窗口、托盘、配置导入和核心实时统计；目前仅 Tsubasa / Global，不支持安卓的分流能力。新增 OpenWrt Alpha.1 独立 IPK（ARM64 目标、x86 虚拟机测试），提供本地 SOCKS5，不接管防火墙或 DNS，不内置账号；实际 ARM64 及 Nikki 联动尚待测试。新增可选 LuCI Alpha.1 网页管理伴侣 IPK，支持配置、只写 PSK、启动及停止；已通过 x86 虚拟机真实网页和 SOCKS 传输验证。新增 iOS 16+ ARM64 未签名开发者预览，已完成双 target 编译及模拟器界面展示，真机签名与 VPN 尚未验证，不承诺 App Store。仅限合法授权的网络与非商业用途。
