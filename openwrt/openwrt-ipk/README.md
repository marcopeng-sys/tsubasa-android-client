# OpenWrt IPK — 0.1.0-alpha.2
Package ID `tsubasa-openwrt-client`, opkg Version `310.34-4` (upstream core 310.34). Target: OpenWrt/ImmortalWrt 24.10 on `aarch64_cortex-a53`. The separate x86_64 IPK is for independent VM validation, not ARM devices. Isolated OpenWrt x86 VM and actual authenticated browser regression passed; physical ARM64 compatibility and Nikki chaining are not implied by separate private experiments. No claim of speed superiority or compatibility with all firmware.

## Installation (administrator only)
Check `ubus call system board`, `opkg print-architecture`, overlay space, and that local port 1089 is free. Download the matching IPK and verify SHA256 using `sha256sum -c SHA256SUMS` (or directly compare the listed digest for a single file). Install `opkg install ./tsubasa-openwrt-client_310.34-4_aarch64_cortex-a53.ipk`. Dependencies: libc, procd, uci; the core is a pinned static ELF. Default disabled, blank server/inner/DNS, no auto-start. Do not run another Tsubasa package on the same port.

## Settings
The standalone CLI remains UCI-based. The optional alpha.2 LuCI companion provides local YAML import with review and explicit save. Edit the UCI file `/etc/config/tsubasa-openwrt-client`; sample defaults are present in the package. For a server profile you already lawfully control, map these fields:

| authorized profile field | UCI setting |
|---|---|
| server (IPv4 literal, no hostname in this build) | server |
| port (UDP) | port |
| inner (assigned IPv4 CIDR, per-device) | inner |
| dns (assigned IPv4 DNS) | dns |
| udp-streams (boolean; default false) | udp_streams (0/1) |
| password (64 hexadecimal characters) | separate PSK file, not UCI |

The above mapping is only manual: standard proxy subscription formats do not universally specify Tsubasa and may not contain these fields. Configure the assigned values, not fictitious examples. Provision the authorized PSK in `/etc/tsubasa-openwrt-client/psk` as root-owned mode 0600; transfer securely, never paste the value into a shell command or source, or include it in logs. The package creates a protected root configuration directory. Enable the UCI `enabled` field only when ready and use `/etc/init.d/tsubasa-openwrt-client start`. To enable at boot, explicitly use `/etc/init.d/tsubasa-openwrt-client enable`. Stop and disable through the same init script; `opkg remove tsubasa-openwrt-client` stops/removes package, intentionally preserves the operator-owned PSK. Runtime config is volatile and cleaned on stop. Before upgrading, switch any dependent proxy selector to a proven alternative and stop Tsubasa. Back up UCI/settings and retain your own PSK privately; do not force dependencies. The pre-remove script stops the service during upgrade. Review settings, verify local connection, and start manually before selecting it again.

### SOCKS5
Loopback only at 127.0.0.1:1089 by default; dedicated non-root user and protected config, a service-owned mode-0600 Unix socket only, and no remote control listener. The optional LuCI companion reads only the fixed /status endpoint and sanitizes its numeric fields; not end-to-end application latency. TCP streams on; UDP streams experimental opt-in, not guaranteed QUIC or arbitrary UDP. This client blocks IPv6 within its own proxy; it does not change global IPv6 or firewall settings. Test TCP egress using a SOCKS-aware client on the same host. No broader direct network service is enabled.

### Nikki/Mihomo (optional, untested)
Possible separate test profile fragment:
```yaml
proxies:
  - name: Tsubasa-local
    type: socks5
    server: 127.0.0.1
    port: 1089
    udp: false
```
Nikki remains responsible for CN/LAN routing rules and DNS. Its interception must not recurse the outer UDP transport through itself; route the authorized Tsubasa endpoint DIRECT and avoid intercepting local SOCKS. No automatic configuration changes. Upstream [Yamabiko README](https://github.com/AFK-in-RL/yamabiko/blob/v310.34/README.md) cautions chaining behind another proxy client is not tested/guaranteed. Do not claim other built-in protocols here.

## Optional manual Nikki/Mihomo use: safe sequence
This candidate does not add or change firewall, DNS, NAT or policy routes. It does not include a Nikki service manager or alter another client's configuration. Verify your own router configuration, backup, and fallback selector before manually adding the local SOCKS5 entry to an existing eligible group. Do not replace the original YAML or select the node until its loopback TCP connection is confirmed. Keep existing DIRECT rules unchanged. If unsure, use only independent SOCKS mode. To revert, select the original working node before stopping Tsubasa, then remove the temporary entry from your separate copy if desired. The node does not provide transparent UDP or game/voice guarantees. Public guidance and test scope must not be confused with a private integration.
## Rebuild
Use the official pinned [v310.34 release](https://github.com/AFK-in-RL/yamabiko/releases/tag/v310.34) archives for arm64/amd64, no native source rebuild required. Download the official pinned release filenames, verify pinned SHA-256 in `build_ipk.py`, and run `python3 openwrt-ipk/build_ipk.py aarch64_cortex-a53 input/arm64.tar.gz dist`. For x86_64 substitute architecture/archive. Build produces deterministic gzip-tar IPKs; source and payload checks compare static ELF architecture, installed paths, exact upstream binary and license notices. For reproducible x86 VM acceptance, see CI and test scripts; actual [review CI results](https://github.com/marcopeng-sys/tsubasa-client/actions/runs/51819877258) are available. Never use synthetic smoke values as production credentials.

## License
This independent packaging is supplied for permitted noncommercial use under PolyForm Noncommercial 1.0.0. Upstream Yamabiko is source-available under its own PolyForm Noncommercial license; exact license and Required Notice plus third-party notices are bundled. No upstream affiliation, warranty, or commercial-use license implied.
