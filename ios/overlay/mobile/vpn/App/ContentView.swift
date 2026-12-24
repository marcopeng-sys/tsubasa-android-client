// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import Foundation
import SwiftUI
import UniformTypeIdentifiers
import NetworkExtension

struct ContentView: View {
    @EnvironmentObject private var model: TunnelModel
    @State private var importing = false
    @State private var pendingDelete: SavedPeer?
    @State private var deleting = false
    @State private var confirmSwitch = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(model.statusLabel).font(.headline)
                        Text("Global · IPv4 profile").font(.subheadline).foregroundStyle(.secondary)
                        if let selected = model.selected {
                            Text("Selected: " + selected.fields.name).font(.subheadline)
                        }
                        if model.busy { ProgressView() }
                    }
                    if model.connected {
                        Button("Disconnect", role: .destructive) { model.disconnect() }.disabled(model.busy)
                        if let p = model.selected, model.activeGuardID != p.id {
                            Button("Switch to selected profile") { confirmSwitch = true }.disabled(model.busy)
                        }
                    } else if model.inSession {
                        Button("Disconnect", role: .destructive) { model.disconnect() }.disabled(model.busy)
                    } else {
                        Button("Connect") { Task { await model.connect() } }
                            .disabled(model.busy || model.selected == nil)
                    }
                    if let problem = model.problem { Text(problem).font(.footnote).foregroundStyle(.red) }
                } header: { Text("Connection") }
                if let live = model.live, model.connected {
                    Section("Native service status") {
                        LabeledContent("Paths", value: pathText(live))
                        LabeledContent("Tunnel RTT (min observed)", value: live.minRTTms.map { "\($0) ms" } ?? "Unavailable")
                        LabeledContent("Outbound wire loss (max)", value: loss(live.wireOutLossMax))
                        LabeledContent("Inbound wire loss (max)", value: loss(live.wireInLossMax))
                        LabeledContent("Sent", value: bytes(live.bytesUp))
                        LabeledContent("Received", value: bytes(live.bytesDown))
                        Text("Native wire-loss estimates are not post-FEC residual loss. Missing or stale samples stay unavailable.").font(.caption).foregroundStyle(.secondary)
                    }
                }
                Section {
                    Button("Import YAML file") { importing = true }.disabled(model.busy)
                    if let summary = model.importSummary { Text(summary).font(.footnote) }
                    if model.profiles.isEmpty { Text("No saved profiles").foregroundStyle(.secondary) }
                    ForEach(model.profiles) { peer in
                        HStack {
                            Button {
                                model.selectedID = peer.id
                            } label: {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(peer.fields.name)
                                    Text(model.activeGuardID == peer.id ? "Active VPN configuration" :
                                        model.selectedID == peer.id ? "Selected" : "Saved")
                                        .font(.caption).foregroundStyle(.secondary)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                            }
                            .buttonStyle(.borderless).disabled(model.busy)
                            Button(role: .destructive) {
                                pendingDelete = peer; deleting = true
                            } label: { Image(systemName: "trash") }
                                .buttonStyle(.borderless)
                                .disabled(model.busy || model.activeGuardID == peer.id)
                                .accessibilityLabel("Delete " + peer.fields.name)
                        }
                    }
                } header: { Text("Saved profiles") }
                  footer: { Text("Import only a locally held authorized Tsubasa profile. Each concurrent device needs its own assigned inner IP. No secrets are shown or uploaded.") }
                Section("About") {
                    Text("Private iOS draft · Global only")
                    Text("Free, noncommercial, source-available. No bundled server or account. No telemetry. No App Store commitment.")
                        .font(.footnote).foregroundStyle(.secondary)
                    Text("No kill-switch or per-app routing claim. Actual routing, sleep and network changes require physical-device verification.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Tsubasa")
            .fileImporter(isPresented: $importing,
                allowedContentTypes: [UTType(filenameExtension: "yaml") ?? .plainText,
                                      UTType(filenameExtension: "yml") ?? .plainText, .plainText],
                allowsMultipleSelection: false) { result in
                switch result {
                case .success(let urls):
                    if let url = urls.first { Task { await model.importFile(url) } }
                case .failure: model.problem = "File selection failed."
                }
            }
            .alert("Delete saved profile?", isPresented: $deleting, presenting: pendingDelete) { p in
                Button("Delete", role: .destructive) { model.delete(p.id) }
                Button("Cancel", role: .cancel) {}
            } message: { p in
                Text("Delete " + p.fields.name + " from this device? Your server and original YAML are unchanged.")
            }
            .confirmationDialog("Stop the current VPN and connect the selected profile?", isPresented: $confirmSwitch, titleVisibility: .visible) {
                Button("Switch") { Task { await model.switchToSelected() } }
                Button("Cancel", role: .cancel) {}
            }
        }
    }
    private func pathText(_ s: LiveStatus) -> String {
        guard let active = s.activePaths, let total = s.totalPaths else { return "Unavailable" }
        return "\(active)/\(total) active"
    }
    private func loss(_ x: Double?) -> String {
        guard let x else { return "Unavailable" }
        if x > 0 && x < 0.001 { return "<0.1%" }
        return String(format: "%.1f%%", x * 100)
    }
    private func bytes(_ n: UInt64?) -> String {
        guard let n, n <= UInt64(Int64.max) else { return "Unavailable" }
        return ByteCountFormatter.string(fromByteCount: Int64(n), countStyle: .binary)
    }
}

