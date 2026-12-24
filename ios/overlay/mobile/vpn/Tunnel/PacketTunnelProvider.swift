// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Adapted from pinned upstream mobile/vpn/Tunnel/PacketTunnelProvider.swift.
// P1 draft; no iOS compile/device proof.
import Foundation
import NetworkExtension
import Yamabiko
import Darwin

final class PacketTunnelProvider: NEPacketTunnelProvider {
    // Provider state is serialized. The core's packet callback may run on a
    // different thread; Adapter takes a short lock around its weak flow.
    private let state = DispatchQueue(label: "tsubasa.provider.state")
    private let adapter = Adapter()
    private var session: SessionEnvelope?
    private var token: UUID?
    private var reading = false
    private var watch: DispatchSourceTimer?
    private struct Counter { var sent: UInt64; var received: UInt64; var sentAt: TimeInterval?; var receivedAt: TimeInterval? }
    private var counters: [Int: Counter] = [:]

    override func startTunnel(options: [String: NSObject]?, completionHandler: @escaping (Error?) -> Void) {
        state.async {
            guard self.token == nil,
                let proto = self.protocolConfiguration as? NETunnelProviderProtocol,
                let ref = proto.providerConfiguration,
                let generation = ref[Shared.generationKey] as? String,
                let profileID = ref[Shared.profileKey] as? String,
                UUID(uuidString: generation) != nil, UUID(uuidString: profileID) != nil
            else { completionHandler(self.problem("Invalid VPN profile reference")); return }
            let envelope: SessionEnvelope
            do { envelope = try Vault.session(generation) }
            catch { completionHandler(self.problem("Private session unavailable")); return }
            guard envelope.generation == generation, envelope.profileID == profileID,
                  envelope.validPrime() else {
                completionHandler(self.problem("Invalid private session")); return
            }
            let current = UUID()
            self.token = current; self.session = envelope
            MobileSetMemoryLimit(Shared.memoryLimitMB)
            // Fail closed if keys were not primed. Do not allow expensive
            // password derivation inside the memory-limited VPN extension.
            var error: NSError?
            guard MobilePrimeKeys(envelope.primedKeys, &error), error == nil else {
                self.cleanup()
                completionHandler(self.problem("Key preparation rejected")); return
            }
            self.adapter.set(self.packetFlow)
            error = nil
            let config = MobileStartTunnel(envelope.peer.config(), "", self.adapter, &error)
            guard error == nil, let wanted = Wanted(json: config), wanted.validGlobal else {
                self.cleanup()
                completionHandler(self.problem("Tunnel start or global adapter settings failed")); return
            }
            self.apply(wanted) { err in
                self.state.async {
                    guard self.token == current else {
                        completionHandler(self.problem("Tunnel start cancelled")); return
                    }
                    guard err == nil else {
                        self.cleanup(); completionHandler(self.problem("System VPN configuration failed")); return
                    }
                    self.reading = true
                    self.read(current)
                    self.watchCore(current)
                    completionHandler(nil)
                }
            }
        }
    }
    override func stopTunnel(with reason: NEProviderStopReason, completionHandler: @escaping () -> Void) {
        state.async { self.cleanup(); completionHandler() }
    }

    private func cleanup() {
        let generation = session?.generation
        token = nil; reading = false
        watch?.cancel(); watch = nil
        adapter.set(nil)
        MobileStopTunnel()
        _ = MobileLogs() // discard native in-memory log; never expose it
        counters.removeAll()
        session = nil
        if let generation { try? Vault.removeSession(generation) }
    }
    private func problem(_ safe: String) -> NSError {
        NSError(domain: "TsubasaVPN", code: 1, userInfo: [NSLocalizedDescriptionKey: safe])
    }

    private func apply(_ wanted: Wanted, done: @escaping (Error?) -> Void) {
        let servers = wanted.outside.map { String($0.dropLast(3)) }
        // Global destination mode only. The pinned core requests host /32
        // exclusions for its outer endpoints. No domestic/LAN list permitted.
        guard let remote = servers.first else { done(problem("Outer IPv4 server unavailable")); return }
        let settings = NEPacketTunnelNetworkSettings(tunnelRemoteAddress: remote)
        let v4 = NEIPv4Settings(addresses: [wanted.address], subnetMasks: [mask(wanted.prefix)])
        v4.includedRoutes = [NEIPv4Route.default()]
        v4.excludedRoutes = servers.map { NEIPv4Route(destinationAddress: $0, subnetMask: "255.255.255.255") }
        settings.ipv4Settings = v4
        // Explicitly use the upstream block-IPv6 adapter behavior. This is a
        // design, not proof of leak prevention on every physical network.
        let v6 = NEIPv6Settings(addresses: ["fd79:616d:6162::2"], networkPrefixLengths: [NSNumber(value: 64)])
        v6.includedRoutes = [NEIPv6Route.default()]
        settings.ipv6Settings = v6
        let dns = NEDNSSettings(servers: wanted.dns); dns.matchDomains = [""]
        settings.dnsSettings = dns
        settings.mtu = NSNumber(value: wanted.mtu)
        // Do not fall back to broader exclusions if settings are rejected.
        setTunnelNetworkSettings(settings, completionHandler: done)
    }
    private func mask(_ prefix: Int) -> String {
        let bits: UInt32 = prefix == 32 ? ~0 : ~UInt32(0) << UInt32(32 - prefix)
        return "\(bits >> 24).\((bits >> 16) & 255).\((bits >> 8) & 255).\(bits & 255)"
    }
    private func read(_ current: UUID) {
        packetFlow.readPackets { [weak self] packets, _ in
            guard let self else { return }
            self.state.async {
                guard self.reading, self.token == current else { return }
                // One outstanding read; the Go input channel has its own bound.
                for p in packets { MobileInputPacket(p) }
                self.read(current)
            }
        }
    }
    private func watchCore(_ current: UUID) {
        let timer = DispatchSource.makeTimerSource(queue: state)
        timer.schedule(deadline: .now() + 2, repeating: 2)
        timer.setEventHandler { [weak self] in
            guard let self, self.token == current, self.reading, !MobileTunnelRunning() else { return }
            self.cleanup()
            self.cancelTunnelWithError(self.problem("Native tunnel ended"))
        }
        timer.resume(); watch = timer
    }

    // Local bounded provider message only. No generic control endpoint,
    // arbitrary commands, logs, addresses or credentials cross this boundary.
    override func handleAppMessage(_ messageData: Data, completionHandler: ((Data?) -> Void)?) {
        guard messageData == Shared.statusRequest else { completionHandler?(nil); return }
        state.async {
            guard self.reading, MobileTunnelRunning(), let session = self.session else {
                completionHandler?(nil); return
            }
            completionHandler?(self.report(session))
        }
    }
    private func count(_ x: Any?) -> UInt64? {
        guard let n = x as? NSNumber, n.doubleValue.isFinite, n.doubleValue >= 0 else { return nil }
        return n.uint64Value
    }
    private func loss(_ x: Any?) -> Double? {
        guard let n = x as? NSNumber, n.doubleValue.isFinite, (0...1).contains(n.doubleValue) else { return nil }
        return n.doubleValue
    }
    private func report(_ session: SessionEnvelope) -> Data? {
        let response = MobileTunnelControl("GET", "/status", "")
        guard let raw = response.data(using: .utf8), raw.count <= 512 * 1024,
              let wrapper = try? JSONSerialization.jsonObject(with: raw) as? [String: Any],
              (wrapper["status"] as? NSNumber)?.intValue == 200,
              let body = wrapper["body"] as? String,
              let bodyData = body.data(using: .utf8),
              let info = try? JSONSerialization.jsonObject(with: bodyData) as? [String: Any]
        else { return nil }
        let stats = info["stats"] as? [String: Any] ?? [:]
        let paths = info["paths"] as? [[String: Any]]
        let now = ProcessInfo.processInfo.systemUptime
        var active: Int? = nil
        var rtts: [Int] = [], out: [Double] = [], inbound: [Double] = []
        if let paths, paths.count <= 64 {
            active = paths.filter { ($0["active"] as? Bool) == true && ($0["dead"] as? Bool) != true }.count
            var next: [Int: Counter] = [:]
            for p in paths {
                guard let id = (p["id"] as? NSNumber)?.intValue,
                      let sent = count(p["sent"]), let recv = count(p["received"]) else { continue }
                let old = counters[id]
                var c = Counter(sent: sent, received: recv, sentAt: nil, receivedAt: nil)
                if let old {
                    if sent > old.sent { c.sentAt = now }
                    else if sent == old.sent { c.sentAt = old.sentAt }
                    if recv > old.received { c.receivedAt = now }
                    else if recv == old.received { c.receivedAt = old.receivedAt }
                }
                next[id] = c
                if (p["dead"] as? Bool) == true { continue }
                if (p["active"] as? Bool) == true {
                    if let n = (p["rtt_ms"] as? NSNumber)?.intValue, n > 0 { rtts.append(n) }
                    if let t = c.sentAt, now >= t, now - t <= 30, let l = loss(p["loss"]) { out.append(l) }
                }
                if (p["active_in"] as? Bool) == true, let t = c.receivedAt,
                   now >= t, now - t <= 30, let l = loss(p["loss_in"]) { inbound.append(l) }
            }
            counters = next
        } else { counters.removeAll() }
        // Only real fields, not fabricated zero or inferred post-FEC loss.
        let snapshot = LiveStatus(generation: session.generation, profileID: session.profileID, name: session.name,
            activePaths: active, totalPaths: active == nil ? nil : paths?.count, minRTTms: rtts.min(),
            wireOutLossMax: out.max(), wireInLossMax: inbound.max(),
            bytesUp: count(stats["bytes_up"]), bytesDown: count(stats["bytes_down"]))
        return try? JSONEncoder().encode(snapshot)
    }
}
private struct Wanted: Decodable {
    let address: String
    let prefix: Int
    let mtu: Int
    let dns: [String]
    let outside: [String]
    let ipv6: Bool
    let address6: String?
    let prefix6: Int?
    init?(json: String) {
        guard let raw = json.data(using: .utf8), raw.count <= 65536,
              let w = try? JSONDecoder().decode(Wanted.self, from: raw) else { return nil }
        self = w
    }
    private func ipv4(_ value: String) -> Bool {
        var addr = in_addr()
        return value.withCString { inet_pton(AF_INET, $0, &addr) == 1 }
    }
    var validGlobal: Bool {
        ipv4(address) && (1...32).contains(prefix) && mtu > 0 && mtu < 65536 &&
        !dns.isEmpty && dns.allSatisfy(ipv4) && !outside.isEmpty &&
        outside.allSatisfy { $0.hasSuffix("/32") && ipv4(String($0.dropLast(3))) } &&
        ipv6 && address6 == nil && prefix6 == nil
    }
}
private final class Adapter: NSObject, MobilePacketFlowProtocol {
    private let lock = NSLock()
    private weak var flow: NEPacketTunnelFlow?
    func set(_ next: NEPacketTunnelFlow?) {
        lock.lock(); flow = next; lock.unlock()
    }
    func writePacket(_ packet: Data?) {
        guard let packet, !packet.isEmpty else { return }
        lock.lock(); let current = flow; lock.unlock()
        guard let current else { return }
        let copy = packet.withUnsafeBytes { Data(bytes: $0.baseAddress!, count: $0.count) }
        let version = copy[copy.startIndex] >> 4
        guard version == 4 || version == 6 else { return }
        _ = current.writePackets([copy], withProtocols: [NSNumber(value: version == 6 ? AF_INET6 : AF_INET)])
    }
}

