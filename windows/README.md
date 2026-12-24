# Tsubasa Windows Client

Independent native Windows front end for the Tsubasa protocol, powered by the upstream Yamabiko command-line core. Not an official upstream application or endorsement.

**Windows x64 portable alpha 0.1.0-alpha.1** · .NET Framework 4.7+ · Windows 10 (1809+) / 11 with system curl supporting UnixSockets.

## Get started

1. Download and fully extract the Windows x64 ZIP to a private folder. Run `Tsubasa-Windows.exe`; keep the other files beside it.
2. Import your own local Tsubasa YAML using **Import YAML**. A placeholder file `sample-profile.yaml.example` documents the supported format. No server, subscription, account, or credential is included. This is not a general Clash/Mihomo importer: unsupported protocols/fields are skipped.
3. Select your own Windows node and click **Connect**. Administrator approval may be required for Wintun. The assigned inner IPv4 must be unique across simultaneously connected devices.
4. Dashboard reports actual core state, RTT, paths, traffic, rates and FEC counters. Minimize to the Windows notification area; double-click or choose **Open Tsubasa** to restore. Tray menu can Connect, Disconnect or Exit. X still exits normally.
5. Disconnect / close before launching another VPN core. No automatic connection or startup.

The app starts with an empty profile list. Saved profiles and window dimensions use DPAPI CurrentUser in `%LOCALAPPDATA%\TsubasaWindowsClient`. The core requires a short-lived plaintext runtime TOML in a restricted local directory; it is cleaned after confirmed graceful exit. Local administrators may access local process data. Do not share your profiles or runtime directory.

## Shared Android / Windows profile format

This is the same inline `proxies` schema as the project's Android example: `name`, `type: tsubasa`, `server`, `port`, `password`, `inner`, `dns`, optional `udp-streams` (default false). It is a project-specific Tsubasa schema, not a standard Clash proxy type.

Copy `sample-profile.yaml.example` to a local `.yaml` file and fill in the configuration **from your own authorized server administrator**:

- `server`: IPv4 or DNS hostname only (no scheme, port, or IPv6 literal); `port`: integer 1–65535.
- `password`: matching server PSK, 16–256 characters; quote YAML strings. Do not invent a different password client-side unless the server is configured with it.
- `inner`: server-assigned unique IPv4/CIDR for the device (canonical dotted IPv4; prefix 1–32); `dns`: server-authorized IPv4 DNS resolver. Give each active Android/Windows device a separate assigned inner address. Never copy an active device's inner address to a second device.
- `udp-streams`: true only where the server and your use case support it; false is the default. Use a plain short profile name (1–80 characters for cross-platform compatibility, no control characters/emoji/formatting).
- Keep files <=512 KiB and at most 250 inline profiles. Duplicate keys, aliases/anchors, arbitrary YAML tags, remote providers, rules and unsupported fields are not imported. Windows accepts only local-file imports. Android's additional HTTPS import path is not part of this Windows release.

No profile generator or secret service is required; the YAML simply describes the values already configured on the server. Store the filled YAML locally and never commit or publicly share it.

## Scope and alpha limitations

- Tsubasa only. Global IPv4 routing, upstream on-link/local routes retained; core blocks IPv6. No kill switch, split-country rules, subscription download, automatic failover, or seven-protocol interoperability.
- One native WinForms window plus a notification-area icon; no official Flutter GUI. The separate background `yamabiko.exe` and `wintun.dll` are required. This is a portable ZIP, not a single-file standalone executable.
- Native core status is not an internet reachability test. Per-path RTT is shortest measured RTT, path raw loss is before repair, receiver source-datagram loss is an estimate, actual repaired/delivered are separate counters. Residual loss is not exported. Rx/Tx rates are differences of core-reported app-byte counters, not capacity or bandwidth guarantees.
- Alpha preview. Source-derived Windows runner tests are recorded separately from real networks. General Windows driver, UAC, public beta, hardware/ISP and multi-DPI compatibility remain to be validated. The project wrapper is not Authenticode-signed; Wintun retains its original verified publisher signature. Do not bypass Windows protection warnings blindly.
- Noncommercial use under the PolyForm Noncommercial License 1.0.0; retain upstream Required Notice and third-party licenses. Not OSI-licensed or approved for commercial distribution.

## Components

| Component | Role |
| --- | --- |
| Tsubasa-Windows.exe | This project's C# / WinForms UI |
| yamabiko.exe | Unmodified upstream Yamabiko v310.34 core |
| wintun.dll | Unmodified official Wintun 0.14.1 signed driver library |
| YamlDotNet.dll | YamlDotNet 18.1.2 (MIT) |
| LICENSE / NOTICE / THIRD-PARTY-LICENSES.txt / YamlDotNet-LICENSE.txt | License and attribution |

Upstream: [Yamabiko v310.34](https://github.com/AFK-in-RL/yamabiko/releases/tag/v310.34), [Tsubasa](https://github.com/AFK-in-RL/tsubasa), [Wintun](https://www.wintun.net), [YamlDotNet](https://github.com/aaubry/YamlDotNet). Native files are not recompiled or modified by this project.

## Rebuild the Windows front end

The corresponding source is provided separately. On Windows x64 with .NET Framework 4.7+ tools, obtain the official Yamabiko v310.34 Windows x64 release archive (`SHA256 f9ae5132679627e681c6afde6cd43c0f3c0a2dcbd8ccb10a2c00c5a978927dc1`) and extract `yamabiko.exe`, `wintun.dll`, the accompanying notices/docs. Obtain [YamlDotNet 18.1.2 from NuGet](https://www.nuget.org/packages/YamlDotNet/18.1.2) (`lib/net47/YamlDotNet.dll`; its MIT license is included in the source bundle). Put these files together in a developer dependency folder. All three binaries are digest-pinned by `build.ps1`; Wintun's original publisher signature is checked. Then run from the source folder:

```powershell
.\build.ps1 -VendorDir C:\path\to\verified-dependencies -OutDir C:\path\to\new-output
```

Build defaults to the release variant, with test-only entry points excluded. A distinct developer `-TestBuild` variant exists for synthetic regression testing only. Never run fixture tests using a real profile or production device.
