# Tsubasa profile YAML · Quick start

This is a standalone **offline** HTML formatter for the Tsubasa node profile schema. It does not provision a VPS, allocate a peer, create a working credential, test connectivity, or connect to any server. Downloaded YAML is plaintext; protect it like a password file.

## 1. Obtain authorized parameters

For each independent device, ask your own Tsubasa exit administrator for:

| Field | Value |
|---|---|
| `name` | Your unique display label (1–80 compatible BMP characters) |
| `type` | `tsubasa` |
| `server` | Reachable IPv4 or ASCII DNS hostname, not URL/IP:port |
| `port` | UDP port 1–65535, matching the exit listener |
| `password` | Exact peer password issued by your authorized server. Common Android/Windows parsers accept 16–256 UTF-16 units, excluding controls, line separators, and surrogates. This is the client format constraint, not a universal upstream key-generation rule. |
| `inner` | Authorized peer IPv4/prefix, using the proper tunnel network, e.g. `10.77.0.2/30` (example only) |
| `dns` | IPv4 resolver actually reachable through the exit; tunnel gateway is not automatically a DNS server |
| `udp-streams` | `false` by default; enable only if supported and needed |

In the pinned upstream Tsubasa v1.310.34 configuration, `deploy/exit.toml.example` describes the server's `listen` and `tun-addr`, gateway, streams, FEC and obfuscation. `deploy/peers.toml.example` documents one password and allowed IP(s) for each independent client. Confirm actual authorized peer values, matching prefix and reachable DNS with your server administrator. Do not invent addresses or reuse the same assigned inner IPv4 on the same server concurrently. A hostname alias may represent the same server; offline validation cannot detect that.

Official references (read online separately if desired):
- https://github.com/AFK-in-RL/yamabiko/blob/90e58af184911a80f76281f2c586c2ca544f3592/README.md
- https://github.com/AFK-in-RL/tsubasa/blob/3a8e12a849bc0fed77b96d8869ab92fcabb1a43f/deploy/exit.toml.example
- https://github.com/AFK-in-RL/tsubasa/blob/3a8e12a849bc0fed77b96d8869ab92fcabb1a43f/deploy/peers.toml.example

## 2. Generate and import
1. Open `tsubasa-profile-builder.html` from a local file, preferably in a private browser window. No account, web server, external assets, or network is required.
2. Add one row for each authorized peer. Passwords are hidden in the form and redacted in the preview. Do not share your screen while revealing values.
3. Resolve validation errors. Reserved examples/placeholders will not connect.
4. Click **Download private YAML** and explicitly confirm. The exported file contains actual passwords locally in plaintext; do not upload it to chat, a public repository or shared storage.
5. Android: tap **Import YAML file**, review and save compatible nodes, then select one from **Imported profiles**. Windows P5: use local YAML import and choose your saved node. The actual connection requires a working authorized server; a successful import alone is not connectivity validation.
6. Once imported, safely remove temporary plaintext files if you no longer need them.

The current private OpenWrt IPK P1-R2 is **not** a direct YAML importer. It uses UCI and a root-only mode-0600 PSK file, with only one IPv4 server and 64-hex-character PSK, and runs loopback proxy mode. Do not feed `type: tsubasa` to generic Nikki/Mihomo: this is a Tsubasa-specific profile type. No IPK YAML import support is claimed.

## 3. Ask your own AI (optional)
Use placeholders for private endpoints/passwords in cloud AI. The templates below ask only for formatting, not server access. Replace private placeholders locally and validate with the offline builder before using any configuration.

### Copyable English prompt

```text
Please format my authorized Tsubasa peer information as one UTF-8 YAML file with only this schema:
proxies:
  - name: "My device"
    type: tsubasa
    server: "SERVER_HOST_PLACEHOLDER"
    port: 15300
    password: "REPLACE-WITH-OWN-PSK"
    inner: "ASSIGNED_IPV4/PREFIX"
    dns: "AUTHORIZED_DNS_IPV4"
    udp-streams: false
I will supply a separate authorized peer's name, server hostname/IPv4, UDP port, assigned inner IPv4/prefix, DNS IPv4, and UDP-streams choice for each device. Use placeholders for any private values I do not disclose, especially passwords. Do not invent settings, addresses, credentials, or imply this provisions a server. Do not connect to a server or request secrets. Do not reuse an inner IPv4 on the same server for simultaneous peers. Safely quote all strings so punctuation is preserved. No remote providers, aliases, extra keys, or other protocols. If fields are missing, incompatible, or malformed, list the issues instead of guessing. Output the exact YAML only when complete; I will validate locally and verify assignments with my authorized server administrator, then replace placeholders privately.
```

### 可复制中文提示词

```text
请根据我已获得合法授权的 Tsubasa peer 参数，整理为一份 UTF-8 YAML，仅使用如下结构：
proxies:
  - name: "我的设备"
    type: tsubasa
    server: "SERVER_HOST_PLACEHOLDER"
    port: 15300
    password: "REPLACE-WITH-OWN-PSK"
    inner: "ASSIGNED_IPV4/PREFIX"
    dns: "AUTHORIZED_DNS_IPV4"
    udp-streams: false
我将分别提供每台设备的名称、服务端 IPv4 或 DNS 主机名、UDP 端口、已分配的 inner IPv4/CIDR、DNS IPv4、UDP streams 选项。不公开的私有值（尤其是密码）请保留占位符；不要编造地址、配置或密码，不宣称已开通服务。不要连接服务器或要求提供真实密钥。同一服务同时在线的设备必须使用不同的已授权 inner 地址。请对字符串安全加引号，原样保留标点，不增加别名、远程 provider、额外字段或其他协议。如有缺项、格式错误或不兼容，请先列出问题而非猜测。确认字段完整后只输出 YAML；我会在本地工具校验，并核对服务端实际授权参数后再私下替换占位符。
```

## 中文快速说明
本工具只在本地把已经获授权的服务器参数整理成 YAML，不负责 VPS 开通、账号创建、地址分配或连通性验证。每个同时在线的设备应使用不同的已授权 peer 地址。文件含明文密码，勿公开、勿上传，使用完成后按需清理。当前 Android 与 Windows P5 的解析器已使用合成样本验证文件格式，真实网络是否可用仍须自行核对服务器配置；当前 IPK 不直接导入此 YAML。

