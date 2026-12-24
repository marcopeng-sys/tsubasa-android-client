# Third-party components and release obligations

This is a SOURCE-ONLY staging tree, not a license clearance for an APK. No third-party object code is tracked.

| Component | Pin | License / action |
| --- | --- | --- |
| Yamabiko | v310.34 / 90e58af184911a80f76281f2c586c2ca544f3592 | PolyForm Noncommercial 1.0.0, Required Notice retained |
| Tsubasa | v1.310.34 | PolyForm Noncommercial 1.0.0, Required Notice retained |
| sing-box CLI | dd41fd809165ededc39f55d8017713cc7a223b30 (1.14.11) | GPL-3.0-or-later, separate executable; complete corresponding source and actual build recipe required before object-code distribution |
| HEV SOCKS5 tunnel | 2.21.0 / 74a76b9eca60f34b72f333f8664d353a0c9adf20 | MIT; preserve license and audit embedded lwIP, libyaml and task-system submodule notices |
| SnakeYAML | 2.7 | Apache-2.0; include license and actual artifact notices |
| Go/gomobile | Go 1.27.3 and Go 1.26.0; x/mobile v0.0.0-20261210021432-8278c22f72ca | Go and golang.org/x BSD-style license; enumerate actual linked modules and preserve appropriate license texts |
| APNIC CIDR snapshot | 2026-12-24, 5,497 ranges | factual public allocation mapping; cite APNIC; not authoritative current address geography |

Exact pinned primary LICENSE/NOTICE texts are in `licenses/` and SnakeYAML in the app assets. GPL-3 full text is included. Attribution links: [Yamabiko](https://github.com/AFK-in-RL/yamabiko), [Tsubasa](https://github.com/AFK-in-RL/tsubasa), [sing-box](https://github.com/SagerNet/sing-box), [HEV](https://github.com/heiher/hev-socks5-tunnel), [SnakeYAML](https://github.com/snakeyaml/snakeyaml), [APNIC data and methodology](https://www.apnic.net/manage-ip/manage-resources/address-status/by-rir/), [registry exchange format](https://www.apnic.net/about-apnic/corporate-documents/documents/resource-guidelines/rir-statistics-exchange-format/).

## Release gate (must not be bypassed)
1. Obtain/preserve correct distribution rights and the noncommercial restriction. PolyForm's source availability does not turn other combined components into PolyForm works; GPL must remain unrestricted under its terms. Confirm whether the separate on-device CLI with local SOCKS IPC is mere aggregation or a combined work. If uncertain, ship separate independently acquired components where feasible or obtain compatible licensing from relevant holders. No combined APK is cleared merely because a process boundary exists.
2. For every distributed binary, produce immutable corresponding source for the exact build, including all required scripts, dependencies and any modifications, distributed according to its license. A URL to latest upstream is not enough. Pin/retain the specific source, build recipe and redistributable source companion at release time; no credentials.
3. Collect all transitive third-party notices and verify APK asset inclusion for the actual output. Do not assume this list is complete. Check HEV's embedded submodules, Go modules, native build flags/dependencies, Java JAR notices and Android licensing requirements.
4. Authorize a separate public signing identity and validate the exact resulting APK. No existing private signer is used here.
5. Re-run emulator/physical device regression and security/privacy review, including routing limitations. No release upload/public artifact until this gate is satisfied.
