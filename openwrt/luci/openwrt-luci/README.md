# Tsubasa OpenWrt Client — LuCI companion (alpha.1 candidate)
A separate architecture-independent `luci-app-tsubasa-client` IPK for OpenWrt/ImmortalWrt 24.10 with LuCI installed and the independent `tsubasa-openwrt-client_310.34-3` base IPK. Existing standalone CLI/UCI behavior is not modified. The new LuCI Services menu uses the router's native authenticated admin interface. Installing or removing this companion can restart rpcd to register its scoped RPC object, so refresh/re-login to LuCI after installation. No base service auto-start, no firewall/NAT/DNS/TUN/Nikki changes.

## Controls
- Save settings writes only the eight designated base UCI keys, no service restart. Blank disabled configuration allowed; enabling requires valid IPv4 endpoint, inner CIDR and DNS.
- Save new PSK is write-only (64 hexadecimal characters). Existing credential never returned. The key is validated in a scoped RPC, atomically stored in the base root-owned 0600 file. Use HTTPS LuCI on a trusted management network; no credential in source, URL, browser storage or logs.
- Start explicitly starts only enabled, valid configured client; Stop explicitly stops it. Apply reloads an existing running client with saved settings, or stops if disabled; if stopped it does not start it. Boot autorun is separate administrator choice.
- Status reports the base procd process and local loopback SOCKS listener only. Remote health/RTT/path metrics not exposed by existing base (control disabled), so shown as unavailable.
- No direct YAML import, no wider route manager, no automatic Nikki integration. Manually map fields using base README. Network and firewall configs not modified.

## Security boundaries
Custom ACL `luci-app-tsubasa-client` grants only listed methods on `tsubasa.client`; read methods expose eight explicit UCI values and nonsecret aggregate status. Write methods can edit only fixed base settings, replace fixed PSK, and manage fixed init script. No generic file access, shell command, UCI or network grants. This is an alpha, not independently security audited. Use the normal router's authentication and HTTPS; if your LuCI is exposed to untrusted networks, secure it independently.

Build with `python3 openwrt-luci/build_ipk.py dist`; no native compiler. Noncommercial source-available under PolyForm Noncommercial 1.0.0. Not an official upstream client. Physical ARM64 router testing pending; isolated x86 VM evidence is separate.
