#!/usr/bin/env bash
# Developer preview unsigned build recipe. No automatic CI trigger.
# Based on the successful pinned production ARM64 compile. Use your own legitimate Mac.
set -euo pipefail
[[ "$(uname -s)" == Darwin ]] || { echo "BLOCKED: macOS/Xcode required"; exit 2; }
[[ "${1:-}" == "--approved-unsigned-build" && $# == 2 ]] || { echo "Usage: $0 --approved-unsigned-build NEW_DIRECTORY"; exit 2; }
draft="$(cd "$(dirname "$0")" && pwd)"
work="$2"
[[ ! -e "$work" ]] || { echo "Refuse an existing work directory"; exit 2; }
for tool in git go xcodebuild xcodegen swiftc shasum; do command -v "$tool" >/dev/null; done
go version | grep -E '^go version go1\.27\.3 darwin/(arm64|amd64)$'
mkdir -p "$work"
cd "$work"; work="$(pwd)"
mkdir evidence tools
xcodebuild -version | tee evidence/xcode-version.txt
xcodegen --version | tee evidence/xcodegen-version.txt
swiftc --version | tee evidence/swift-version.txt
go version | tee evidence/go-version.txt
git clone --no-checkout https://github.com/AFK-in-RL/yamabiko.git upstream
cd upstream
git checkout --detach 90e58af184911a80f76281f2c586c2ca544f3592
test "$(git rev-parse HEAD)" = "90e58af184911a80f76281f2c586c2ca544f3592"
printf '%s\n' '76d2e85de960713df60df5ed7be79b152727264d2a63bd70a816f196febb258c  go.mod' 'bfb069215646cf868be2701ccff575315b1c3012123411de66fd24c8fb04c8f6  go.sum' | shasum -a 256 -c -
cp -R "$draft/overlay/." .
# Add the newly pinned parser dependency in this disposable source tree;
# require public module sum verification. Existing upstream go.mod is not replaced.
export GOSUMDB=sum.golang.org GOPRIVATE="" GONOSUMDB="" GOPROXY=https://proxy.golang.org,direct
go mod edit -require=gopkg.in/yaml.v3@v3.0.1
# Explicit versioned zip download populates the previously absent content checksum.
# Published reference: https://github.com/golang/example/blob/master/go.sum
# Compare actual Go sumdb-verified result to both independently published h1 digests.
go mod download -json gopkg.in/yaml.v3@v3.0.1 > "$work/evidence/yaml-v3-download.json"
python3 - "$work/evidence/yaml-v3-download.json" <<'PY'
import json,sys
a=json.load(open(sys.argv[1]))
assert a["Path"]=="gopkg.in/yaml.v3" and a["Version"]=="v3.0.1"
assert a["Sum"]=="h1:fxVm/GzAzEWqLHuvctI91KS9hhNmmWOoWu0XTYJS7CA="
assert a["GoModSum"]=="h1:K4uyk7z7BCEPqu6E+C64Yfv1cQ7kz7rIZviUmN+EgEM="
print("YAML_V3_CONTENT_AND_MOD_SUMDB_VERIFIED")
PY
grep -Fx 'gopkg.in/yaml.v3 v3.0.1 h1:fxVm/GzAzEWqLHuvctI91KS9hhNmmWOoWu0XTYJS7CA=' go.sum
grep -Fx 'gopkg.in/yaml.v3 v3.0.1/go.mod h1:K4uyk7z7BCEPqu6E+C64Yfv1cQ7kz7rIZviUmN+EgEM=' go.sum
cp go.mod "$work/evidence/yaml-resolved.go.mod"
cp go.sum "$work/evidence/yaml-resolved.go.sum"
go mod download
go mod verify
test "$(go list -m -f '{{.Version}}' gopkg.in/yaml.v3)" = v3.0.1
test "$(go list -m -f '{{.Version}}' github.com/AFK-in-RL/tsubasa)" = v1.310.34
go test ./mobile -run '^TestImportProfileYAML' -count=1 -v | tee "$work/evidence/go-import-tests.txt"
# Pure Swift contract smoke on host: no Keychain read, no device or tunnel.
swiftc -framework Security mobile/vpn/Shared/Shared.swift "$draft/tests/SharedContractSmoke.swift" -o "$work/tools/profile-contract-smoke"
"$work/tools/profile-contract-smoke" | tee "$work/evidence/swift-contract-test.txt"
# Pin x/mobile to the Android binding revision. Record resulting module lock.
mobile='v0.0.0-20261210021432-8278c22f72ca'
export GOBIN="$work/tools"
export PATH="$GOBIN:$PATH"
go install "golang.org/x/mobile/cmd/gomobile@$mobile"
go install "golang.org/x/mobile/cmd/gobind@$mobile"
go get "golang.org/x/mobile/bind@$mobile"
go mod download
go mod verify
test "$(go list -m -f '{{.Version}}' gopkg.in/yaml.v3)" = v3.0.1
test "$(go list -m -f '{{.Version}}' github.com/AFK-in-RL/tsubasa)" = v1.310.34
cmp go.mod "$draft/locks/go.mod"
cmp go.sum "$draft/locks/go.sum"
go list -m all > "$work/evidence/dependency-modules.txt"
cp go.mod go.sum "$work/evidence/"
# Actual Go/mobile ABI names and Swift compatibility are PENDING until this gate.
gomobile init
gomobile bind -target=ios -iosversion=15.0 -o "$work/Yamabiko.xcframework" ./mobile
mkdir -p mobile/vpn/Frameworks
cp -R "$work/Yamabiko.xcframework" mobile/vpn/Frameworks/
cd mobile/vpn
xcodegen generate
xcodebuild -project TsubasaIOS.xcodeproj -scheme TsubasaIOS -configuration Release \
 -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath "$work/build" \
 CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build \
 2>&1 | tee "$work/evidence/unsigned-build.log"
APP="$work/build/Build/Products/Release-iphoneos/TsubasaIOS.app"
test -f "$APP/TsubasaIOS"
test -f "$APP/PlugIns/TsubasaTunnel.appex/TsubasaTunnel"
file "$APP/TsubasaIOS" "$APP/PlugIns/TsubasaTunnel.appex/TsubasaTunnel" | tee "$work/evidence/macho.txt"
python3 - "$APP" <<'PY'
import pathlib,plistlib,sys,hashlib
a=pathlib.Path(sys.argv[1]);t=a/"PlugIns/TsubasaTunnel.appex"
def read(p): return plistlib.loads((p/"Info.plist").read_bytes())
app,tun=read(a),read(t)
assert tun["CFBundleIdentifier"] == app["CFBundleIdentifier"] + ".tunnel"
assert tun["NSExtension"]["NSExtensionPointIdentifier"]=="com.apple.networkextension.packet-tunnel"
for p,i in [(a,app),(t,tun)]:
 b=p/i["CFBundleExecutable"];print(p.name,b.stat().st_size,hashlib.sha256(b.read_bytes()).hexdigest())
assert not list(a.rglob("embedded.mobileprovision"))
print("UNSIGNED_APP_AND_EXTENSION_STATIC_GATE_PASS")
PY
# Explicitly no codesign, provisioning, IPA sideload, phone access or release.
echo "UNSIGNED_P1_COMPILE_PASS only; no installation or VPN claim"
