# Release draft — Windows client 0.1.0-alpha.1

Tsubasa now has an independent, native Windows x64 client alongside the Android project.

- Compact single-window dashboard with adjustable size and remembered dimensions.
- Local Tsubasa YAML import, encrypted local profile storage, one-click Connect/Disconnect.
- Live upstream-core statistics: RTT, per-path directions and raw loss, FEC repair/delivery counters, application traffic and sampled rates.
- Windows notification-area integration; minimize without disrupting the current core, restore, disconnect or exit from the tray.
- Portable ZIP; no Flutter GUI, account, server, subscription, credentials or auto-connect.

**Requirements:** Windows 10 (1809+) or Windows 11 x64, .NET Framework 4.7+ and system curl with UnixSockets. Fully extract the archive, launch `Tsubasa-Windows.exe`, and import a configuration for a Tsubasa server you are authorized to use. Wintun may require administrator approval.

**Alpha limitations:** Tsubasa protocol only; Global IPv4 with local routes retained, core IPv6 blocking, no kill switch. Controlled Windows testing is not a claim of universal ISP, UAC/driver, shell or production network compatibility. The wrapper is not Authenticode-signed; original signed Wintun and upstream Yamabiko binaries are kept unchanged.

**License:** PolyForm Noncommercial 1.0.0; preserve all supplied notices. Personal/noncommercial use. This is an independent front end, not an official Yamabiko or Wintun release.
