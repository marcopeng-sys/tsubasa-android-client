# OpenWrt / ImmortalWrt alpha.2

Independent noncommercial Tsubasa client, powered by the exact official Yamabiko 310.34 core. Base IPK 310.34-4 for aarch64_cortex-a53 and x86_64, plus optional LuCI 0.1.1-1 (all). Install the matching base first. LuCI depends on official curl with UnixSockets and yq; verify available overlay storage.

## Changes
- Authenticated, native per-path RTT, directional raw packet loss and packet counters. Missing samples are unavailable; measurements are transport statistics, not application speed.
- Local YAML file/paste preview and explicit load/save. Write-only PSK; default disabled and no automatic connection.
- Explicit Start/Apply/Stop; standalone loopback SOCKS5 only, independent of Nikki/Mihomo.
- Optional manual integration reference preserves existing routing; no automatic firewall, NAT, DNS or TUN takeover.

## Verification
Pinned upstream binaries, deterministic double build, package allowlists, secret/ACL audits, JS validation tests, actual isolated OpenWrt 24.10.1 x86 VM and authenticated browser tests including signed feed installation, real TCP fixture transfer, four-path native telemetry, owner-only Unix socket, stop/cleanup, unchanged system routes and companion removal preserving base/credential. See [successful review CI](https://github.com/marcopeng-sys/tsubasa-client/actions/runs/51819877258). Release CI repeats all tests and exact package digests. x86 is a test target; physical ARM64 compatibility and automated Nikki chaining are not established; UDP streams remain experimental.

Screenshot uses an isolated synthetic fixture and no production credentials; no real network performance claim.

Free for permitted noncommercial use under PolyForm Noncommercial 1.0.0; independent, unofficial, early alpha. Bring your own authorized server. See source archive and SHA256SUMS.
