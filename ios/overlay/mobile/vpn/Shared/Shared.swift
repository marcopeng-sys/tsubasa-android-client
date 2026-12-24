// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// P1 private draft. Shared local profile and session contract; not yet built on iOS.
import Foundation
import Security

struct PeerFields: Codable, Equatable {
    let name: String
    let server: String
    let port: Int
    let password: String
    let inner: String
    let dns: String
    let udpStreams: Bool

    // Only called with the bounded Go importer's validated fields. The password
    // is deliberately not trimmed; escape TOML's basic-string syntax exactly.
    private func q(_ s: String) -> String {
        "\"" + s.replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: "\"", with: "\\\"") + "\""
    }
    func config() -> String {
        """
        password = \(q(password))
        exits = [\(q("main=" + server + ":" + String(port)))]
        active = "main"
        tun-addr = \(q(inner))
        dns = [\(q(dns))]
        transport = "udp"
        paths = 4
        [fec]
        enabled = true
        [obfs]
        enabled = true
        [route]
        domestic = "none"
        split = "system"
        ipv6 = "block"
        [names]
        enabled = false
        [apps]
        enabled = false
        [streams]
        tcp = true
        udp = \(udpStreams ? "true" : "false")
        """
    }
}
struct ImportedBatch: Codable {
    let accepted: [PeerFields]
    let skipped: [String]
    let ignoredSections: Bool
}
struct SavedPeer: Codable, Identifiable, Equatable {
    let id: String
    let fields: PeerFields
}
struct SessionEnvelope: Codable {
    let generation: String
    let profileID: String
    let peer: PeerFields
    // Upstream DeriveKeys JSON contains original passwords as map keys.
    // Store this as a secret, never in VPN preferences or diagnostics.
    let primedKeys: String
    var name: String { peer.name }
    func validPrime() -> Bool {
        guard !peer.password.isEmpty,
              let data = primedKeys.data(using: .utf8), data.count <= 8192,
              let map = try? JSONDecoder().decode([String:String].self, from: data),
              map.count == 1, let value = map[peer.password],
              let key = Data(base64Encoded: value), key.count == 32 else { return false }
        return true
    }
}
struct LiveStatus: Codable {
    let generation: String
    let profileID: String
    let name: String
    let activePaths: Int?
    let totalPaths: Int?
    let minRTTms: Int?
    let wireOutLossMax: Double?
    let wireInLossMax: Double?
    let bytesUp: UInt64?
    let bytesDown: UInt64?
}

enum Shared {
    static let generationKey = "profileGeneration"
    static let profileKey = "profileID"
    static let memoryLimitMB = 36 // upstream experiment, not a proven device limit
    static let statusRequest = Data("status-v1".utf8)
    static var providerBundle: String { (Bundle.main.bundleIdentifier ?? "") + ".tunnel" }
}

enum VaultError: Error {
    case missingEntitlement, status(OSStatus), malformed
}
/// Local-only encrypted OS storage. Both app and extension must be legitimately
/// signed with their shared Keychain group. This never falls back to plaintext.
enum Vault {
    private static let profileService = "io.github.marcopengsys.tsubasa.ios.profile"
    private static let sessionService = "io.github.marcopengsys.tsubasa.ios.session"
    private static func group() throws -> String {
        guard let g = Bundle.main.object(forInfoDictionaryKey: "TsubasaKeychainGroup") as? String,
              !g.isEmpty, !g.contains("$("), g.hasSuffix(".shared") else {
            throw VaultError.missingEntitlement
        }
        return g
    }
    private static func query(_ service: String, _ account: String? = nil) throws -> [String: Any] {
        var q: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccessGroup as String: try group(),
            kSecAttrSynchronizable as String: false
        ]
        if let account { q[kSecAttrAccount as String] = account }
        return q
    }
    private static func add<T: Encodable>(_ value: T, service: String, account: String) throws {
        var q = try query(service, account)
        q[kSecValueData as String] = try JSONEncoder().encode(value)
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let rc = SecItemAdd(q as CFDictionary, nil)
        guard rc == errSecSuccess else { throw VaultError.status(rc) }
    }
    private static func read<T: Decodable>(_ type: T.Type, service: String, account: String) throws -> T {
        var q = try query(service, account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let rc = SecItemCopyMatching(q as CFDictionary, &result)
        guard rc == errSecSuccess else { throw VaultError.status(rc) }
        guard let data = result as? Data else { throw VaultError.malformed }
        return try JSONDecoder().decode(type, from: data)
    }
    private static func remove(_ service: String, _ account: String) throws {
        let rc = SecItemDelete(try query(service, account) as CFDictionary)
        guard rc == errSecSuccess || rc == errSecItemNotFound else { throw VaultError.status(rc) }
    }
    static func saveProfile(_ profile: SavedPeer) throws {
        try add(profile, service: profileService, account: profile.id)
    }
    static func removeProfile(_ id: String) throws { try remove(profileService, id) }
    static func listProfiles() throws -> [SavedPeer] {
        var q = try query(profileService)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitAll
        var result: CFTypeRef?
        let rc = SecItemCopyMatching(q as CFDictionary, &result)
        if rc == errSecItemNotFound { return [] }
        guard rc == errSecSuccess else { throw VaultError.status(rc) }
        guard let data = result as? [Data], data.count <= 250 else { throw VaultError.malformed }
        return try data.map { try JSONDecoder().decode(SavedPeer.self, from: $0) }
            .sorted { $0.fields.name.localizedCaseInsensitiveCompare($1.fields.name) == .orderedAscending }
    }
    static func saveSession(_ session: SessionEnvelope) throws {
        try add(session, service: sessionService, account: session.generation)
    }
    static func session(_ generation: String) throws -> SessionEnvelope {
        try read(SessionEnvelope.self, service: sessionService, account: generation)
    }
    static func removeSession(_ generation: String) throws { try remove(sessionService, generation) }
}

