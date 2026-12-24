# Tsubasa-only standalone: third-party notice inventory

The candidate uses the Android Yamabiko gomobile binding and SnakeYAML. No sing-box CLI, HEV bridge, mixed-engine lifetime guard, or their source/build artifacts are included. The original two upstream PolyForm Required Notices are preserved in `LICENSE`, `NOTICE` and `licenses/`. Noncommercial personal/academic use only under the actual terms; this is source-available, not an OSI-open-source license.

## Actual native dependency closure
The ARM64 `libgojni.so` Go binary's embedded build metadata identifies these actual dependencies (not merely the whole go.mod graph). License/PATENTS files were read at the exact public refs and preserved in `licenses/`; `native-lock/yamabiko.go.mod` and `native-lock/yamabiko.go.sum` pin the module graph. The original source itself is available from the exact pinned upstream refs.

| Module | Exact source input | License and notices |
| --- | --- | --- |
| [Yamabiko](https://github.com/AFK-in-RL/yamabiko/tree/90e58af184911a80f76281f2c586c2ca544f3592) | v310.34, commit 90e58af184911a80f76281f2c586c2ca544f3592 | PolyForm Noncommercial 1.0.0; Required Notice |
| [Tsubasa](https://github.com/AFK-in-RL/tsubasa/tree/v1.310.34) | v1.310.34 | PolyForm Noncommercial 1.0.0; Required Notice |
| [Google btree](https://github.com/google/btree/tree/v1.1.3) | v1.1.3 | Apache-2.0 |
| [SagerNet gVisor](https://github.com/SagerNet/gvisor/tree/v0.0.0-20250811.0-sing-box-mod.1) | v0.0.0-20250811.0-sing-box-mod.1 | Apache-2.0 with additional included third-party terms (full upstream LICENSE) |
| [Go](https://github.com/golang/go/tree/go1.27.3) | go1.27.3 | BSD-style + PATENTS |
| [x/crypto](https://github.com/golang/crypto/tree/v0.61.0) | v0.61.0 | BSD-style + PATENTS |
| [x/mobile](https://github.com/golang/mobile/tree/8278c22f72ca) | v0.0.0-20261210021432-8278c22f72ca | BSD-style + PATENTS |
| [x/net](https://github.com/golang/net/tree/v0.65.0) | v0.65.0 | BSD-style + PATENTS |
| [x/sys](https://github.com/golang/sys/tree/v0.51.0) | v0.51.0 | BSD-style + PATENTS |
| [x/time](https://github.com/golang/time/tree/v0.16.0) | v0.16.0 | BSD-style + PATENTS |
| [SnakeYAML](https://github.com/snakeyaml/snakeyaml) | 2.7 | Apache-2.0; exact version license in app assets and NOTICE |
| [APNIC allocation data](https://www.apnic.net/manage-ip/manage-resources/address-status/by-rir/) | public factual CIDR snapshot 2026-12-24, 5,497 prefixes | Attribution retained; allocation country is not current geolocation |

No standalone NOTICE file was returned for btree or gVisor at the exact public refs; their full LICENSE texts, including any additional terms, are retained. The gVisor module-version suffix does not make it the GPL sing-box executable. This engineering inventory confirms the standalone candidate has no bundled GPL proxy core; it is not a personalized legal opinion about every dependency.

## Distribution controls

- Preserve actual LICENSE/NOTICE/PATENTS texts in the APK and matching source tree.
- Publish actual native source pins, module lock, verified cached AAR SHA256 and exact build instructions so users can fetch corresponding source from upstream. The independent source rebuild can be repeated with the pinned recipe. Do not claim byte-identical reproducibility without a fresh run.
- The first standalone binary must use a dedicated public signer, verified APK signature and explicit owner approval of release. No existing personal signing material or server endpoints are part of this project.
- Verify the actual APK contains only the intended native library and no mixed-engine code. Public binary release is an alpha, not a privacy/no-leak or security-audit claim.

The standalone alpha.3 binding includes the original PolyForm-licensed direct-stack and path-probe extensions in native-patches. They use the same pinned Yamabiko/netstack and Go dependencies; no sing-box or HEV executable is linked or bundled.
