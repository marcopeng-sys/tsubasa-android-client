// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Future host-only compile test on macOS; no Keychain use, no VPN.
import Foundation

@main struct SharedContractSmoke {
    static func main() {
        let peer = PeerFields(name: "Example <script>", server: "vpn.example.invalid",
            port: 15300, password: "synthetic \"quote\" \\slash 12345678",
            inner: "10.77.0.2/30", dns: "10.77.0.1", udpStreams: false)
        let config = peer.config()
        precondition(config.contains("password = \"synthetic \\\"quote\\\" \\\\slash 12345678\""))
        precondition(config.contains("exits = [\"main=vpn.example.invalid:15300\"]"))
        precondition(config.contains("domestic = \"none\""))
        precondition(!config.contains("socks-listen"))
        let key = Data(repeating: 0x01, count: 32).base64EncodedString()
        let good = String(data: try! JSONEncoder().encode([peer.password:key]), encoding: .utf8)!
        let record = SessionEnvelope(generation: UUID().uuidString, profileID: UUID().uuidString,
            peer: peer, primedKeys: good)
        precondition(record.validPrime())
        for bad in ["{}", "{\"wrong-password\":\""+key+"\"}", "{\"wrong\":\"MDE=\"}"] {
            precondition(!SessionEnvelope(generation: record.generation, profileID: record.profileID,
                peer: peer, primedKeys: bad).validPrime())
        }
        print("SHARED_CONTRACT_SMOKE_PASS")
    }
}

