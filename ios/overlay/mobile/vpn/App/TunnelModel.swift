// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import Foundation
import Combine
import NetworkExtension
import Yamabiko

/// The app owns only profile management and the OS VPN manager. Actual active
/// identity and metrics come from the extension, never from the editable selection.
@MainActor
final class TunnelModel: ObservableObject {
    @Published private(set) var profiles: [SavedPeer] = []
    @Published var selectedID: String?
    @Published private(set) var status: NEVPNStatus = .invalid
    @Published private(set) var busy = false
    @Published private(set) var switching = false
    @Published private(set) var live: LiveStatus?
    @Published var problem: String?
    @Published private(set) var importSummary: String?
    private var manager: NETunnelProviderManager?
    private var observer: NSObjectProtocol?
    private var poll: Task<Void, Never>?

    var selected: SavedPeer? { profiles.first { $0.id == selectedID } }
    var connected: Bool { status == .connected }
    var inSession: Bool {
        status == .connected || status == .connecting || status == .reasserting || status == .disconnecting
    }
    var activeGuardID: String? {
        guard inSession else { return nil }
        if let live { return live.profileID }
        return (manager?.protocolConfiguration as? NETunnelProviderProtocol)?.providerConfiguration?[Shared.profileKey] as? String
    }
    var statusLabel: String {
        if switching { return "Switching profile" }
        switch status {
        case .connected: return live.map { "Connected · " + $0.name } ?? "VPN active · waiting for service status"
        case .connecting: return "Connecting"
        case .reasserting: return "Reconnecting"
        case .disconnecting: return "Disconnecting"
        default: return "Disconnected"
        }
    }
    func load() async {
        do {
            profiles = try Vault.listProfiles()
            if selected == nil { selectedID = profiles.first?.id }
        } catch { problem = "Encrypted profile store unavailable. A correctly provisioned device is required." }
        do {
            let all = try await NETunnelProviderManager.loadAllFromPreferences()
            // Never select an unrelated manager merely because it is first.
            manager = all.first {
                ($0.protocolConfiguration as? NETunnelProviderProtocol)?.providerBundleIdentifier == Shared.providerBundle
            }
            if let manager { follow(manager) }
        } catch { problem = "Unable to read this application's VPN configuration." }
    }
    private func follow(_ item: NETunnelProviderManager) {
        if let observer { NotificationCenter.default.removeObserver(observer) }
        observer = NotificationCenter.default.addObserver(forName: .NEVPNStatusDidChange,
            object: item.connection, queue: .main) { [weak self] _ in
                Task { @MainActor in self?.statusChanged() }
            }
        statusChanged()
    }
    private func statusChanged() {
        guard let manager else { return }
        status = manager.connection.status
        poll?.cancel()
        poll = nil
        if status == .connected {
            poll = Task { [weak self] in
                while !Task.isCancelled {
                    await self?.refresh()
                    try? await Task.sleep(nanoseconds: 2_500_000_000)
                }
            }
        } else { live = nil }
    }
    func importFile(_ url: URL) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        problem = nil
        importSummary = nil
        let batch = await Task.detached(priority: .userInitiated) { () -> ImportedBatch? in
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            do {
                let handle = try FileHandle(forReadingFrom: url)
                defer { try? handle.close() }
                var data = Data()
                while data.count <= 512 * 1024 {
                    let want = min(8192, 512 * 1024 + 1 - data.count)
                    guard want > 0, let chunk = try handle.read(upToCount: want), !chunk.isEmpty else { break }
                    data.append(chunk)
                }
                guard data.count > 0, data.count <= 512 * 1024,
                      let text = String(data: data, encoding: .utf8) else { return nil }
                var error: NSError?
                let json = MobileImportProfileYAML(text, &error)
                guard error == nil, let body = json.data(using: .utf8) else { return nil }
                return try JSONDecoder().decode(ImportedBatch.self, from: body)
            } catch { return nil }
        }.value
        guard let batch else { problem = "Invalid, unreadable, oversized or unsupported YAML."; return }
        var added: [SavedPeer] = []
        var skipped = batch.skipped.count
        func addressKey(_ p: PeerFields) -> String {
            p.server.lowercased() + ":" + String(p.port) + "|" + String(p.inner.split(separator: "/").first ?? "")
        }
        var names = Set(profiles.map { $0.fields.name.lowercased() })
        var addresses = Set(profiles.map { addressKey($0.fields) })
        do {
            for item in batch.accepted {
                if profiles.count + added.count >= 250 || names.contains(item.name.lowercased()) ||
                    addresses.contains(addressKey(item)) { skipped += 1; continue }
                let record = SavedPeer(id: UUID().uuidString, fields: item)
                try Vault.saveProfile(record)
                added.append(record)
                names.insert(item.name.lowercased())
                addresses.insert(addressKey(item))
            }
            profiles = try Vault.listProfiles()
            if selected == nil { selectedID = profiles.first?.id }
            importSummary = "Saved \(added.count) · Skipped \(skipped)" + (batch.ignoredSections ? " · other sections ignored" : "")
        } catch {
            for item in added { try? Vault.removeProfile(item.id) }
            // Reload what is actually saved; no false success after partial rollback.
            profiles = (try? Vault.listProfiles()) ?? profiles
            problem = "Encrypted profile import failed. Review saved profiles before retrying."
        }
    }
    func delete(_ id: String) {
        guard !busy, activeGuardID != id else { problem = "Disconnect before deleting the active profile."; return }
        do {
            try Vault.removeProfile(id)
            profiles = try Vault.listProfiles()
            if selectedID == id { selectedID = profiles.first?.id }
        } catch { problem = "Could not delete the saved profile." }
    }
    func connect() async {
        guard !busy, !inSession, let peer = selected else { return }
        busy = true
        defer { busy = false }
        problem = nil
        await start(peer)
    }
    func switchToSelected() async {
        guard !busy, connected, let peer = selected, peer.id != activeGuardID,
              let item = manager else { return }
        busy = true
        switching = true
        defer { busy = false; switching = false }
        problem = nil
        item.connection.stopVPNTunnel()
        let deadline = Date().addingTimeInterval(30)
        while Date() < deadline && !Task.isCancelled {
            let current = item.connection.status
            if current == .disconnected || current == .invalid {
                statusChanged()
                await start(peer)
                return
            }
            try? await Task.sleep(nanoseconds: 250_000_000)
        }
        problem = "Previous VPN did not stop cleanly or switch was cancelled. Retry manually."
    }
    private func start(_ profile: SavedPeer) async {
        let config = profile.fields.config()
        // Derive only the selected peer in the foreground app process.
        // Never log the TOML, original password or derived secret map.
        let prime = await Task.detached(priority: .userInitiated) { () -> String? in
            var error: NSError?
            let keys = MobileDeriveKeys(config, &error)
            return error == nil && !keys.isEmpty ? keys : nil
        }.value
        guard let prime, !Task.isCancelled else { problem = "Key preparation failed or was cancelled."; return }
        let generation = UUID().uuidString
        let envelope = SessionEnvelope(generation: generation, profileID: profile.id,
            peer: profile.fields, primedKeys: prime)
        guard envelope.validPrime() else { problem = "Prepared key does not match the selected peer."; return }
        do {
            let item = manager ?? NETunnelProviderManager()
            // Remove only the previously referenced inactive session.
            if item.connection.status == .disconnected || item.connection.status == .invalid,
               let old = (item.protocolConfiguration as? NETunnelProviderProtocol)?.providerConfiguration?[Shared.generationKey] as? String { try? Vault.removeSession(old) }
            try Vault.saveSession(envelope)
            let proto = NETunnelProviderProtocol()
            proto.providerBundleIdentifier = Shared.providerBundle
            proto.serverAddress = "Tsubasa (user-owned exit)"
            // The OS preference contains opaque references only.
            proto.providerConfiguration = [Shared.generationKey: generation, Shared.profileKey: profile.id]
            item.protocolConfiguration = proto
            item.localizedDescription = "Tsubasa"
            item.isEnabled = true
            item.isOnDemandEnabled = false
            try await item.saveToPreferences()
            try await item.loadFromPreferences()
            self.manager = item
            follow(item)
            try item.connection.startVPNTunnel()
            // Refresh actual OS state after start request. Keep the UI busy for
            // a bounded transition window if the system has not reported it yet.
            for _ in 0..<12 {
                statusChanged()
                if item.connection.status != .disconnected && item.connection.status != .invalid { break }
                if Task.isCancelled { break }
                try? await Task.sleep(nanoseconds: 250_000_000)
            }
        } catch {
            try? Vault.removeSession(generation)
            problem = "VPN start failed. Check legitimate signing, permissions and the selected server settings."
            statusChanged()
        }
    }
    func disconnect() {
        guard !busy else { return }
        manager?.connection.stopVPNTunnel()
    }

    private final class Reply: @unchecked Sendable {
        private let lock = NSLock()
        private var continuation: CheckedContinuation<Data?, Never>?
        init(_ c: CheckedContinuation<Data?, Never>) { continuation = c }
        func finish(_ data: Data?) {
            lock.lock(); let c = continuation; continuation = nil; lock.unlock()
            c?.resume(returning: data)
        }
    }
    private func query(_ session: NETunnelProviderSession) async -> Data? {
        await withCheckedContinuation { c in
            let reply = Reply(c)
            DispatchQueue.global().asyncAfter(deadline: .now() + 4) { reply.finish(nil) }
            do { try session.sendProviderMessage(Shared.statusRequest) { reply.finish($0) } }
            catch { reply.finish(nil) }
        }
    }
    private func refresh() async {
        guard let item = manager, let session = item.connection as? NETunnelProviderSession,
              item.connection.status == .connected,
              let generation = (item.protocolConfiguration as? NETunnelProviderProtocol)?.providerConfiguration?[Shared.generationKey] as? String else { live = nil; return }
        let raw = await query(session)
        guard !Task.isCancelled else { return }
        guard let data = raw, item.connection.status == .connected,
              let report = try? JSONDecoder().decode(LiveStatus.self, from: data),
              report.generation == generation else { live = nil; return }
        live = report
    }
}

