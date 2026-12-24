#!/usr/bin/env bash
# SOURCE BUILD TEMPLATE; intentionally no upload/signing. Run only with permitted dependencies.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
: "${ANDROID_HOME:?Set ANDROID_HOME}" "${GO27:?Set GO27 to Go 1.27.3 executable}" "${GO26:?Set GO26 to Go 1.26.0 executable}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/28.2.13676358}"
export GOTOOLCHAIN=local
test "$("$GO27" version | awk '{print $3}')" = go1.27.3
test "$("$GO26" version | awk '{print $3}')" = go1.26.0
test "$(basename "$ANDROID_NDK_HOME")" = 28.2.13676358
test -f "$ANDROID_NDK_HOME/source.properties"
test "$("$GO27" env GOSUMDB)" != off
test "$("$GO26" env GOSUMDB)" != off
mkdir -p .build/upstream .build/bin .build/evidence android/app/libs android/app/src/main/jniLibs/{arm64-v8a,x86_64}
base="$root/.build/upstream"
fetch_pin() {
  local d="$1" url="$2" commit="$3"
  if [ ! -d "$d/.git" ]; then
    git init "$d"
    git -C "$d" remote add origin "$url"
    git -C "$d" fetch --depth 1 origin "$commit"
    git -C "$d" checkout --detach FETCH_HEAD
  fi
  test "$(git -C "$d" rev-parse HEAD)" = "$commit"
}
# Verified exact upstream Git source commitment. The patched Go module lock is from the explicit gomobile pin.
fetch_pin "$base/yamabiko" https://github.com/AFK-in-RL/yamabiko.git 90e58af184911a80f76281f2c586c2ca544f3592
(
  cd "$base/yamabiko"
  git diff --quiet -- . ':!go.mod' ':!go.sum'
  cp "$root/native-lock/yamabiko.go.mod" go.mod
  cp "$root/native-lock/yamabiko.go.sum" go.sum
  "$GO27" mod download
  "$GO27" mod verify
  export PATH="$(dirname "$GO27"):$root/.build/bin:$PATH" GOBIN="$root/.build/bin"
  "$GO27" install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261210021432-8278c22f72ca
  "$GO27" install golang.org/x/mobile/cmd/gobind@v0.0.0-20261210021432-8278c22f72ca
  "$GO27" list -m all > "$root/.build/evidence/yamabiko-modules.txt"
  "$root/.build/bin/gomobile" init
  "$root/.build/bin/gomobile" bind -target=android/arm64,android/amd64 -androidapi=26 -o "$root/android/app/libs/yamabiko.aar" ./mobile
  cmp go.mod "$root/native-lock/yamabiko.go.mod"
  cmp go.sum "$root/native-lock/yamabiko.go.sum"
)
fetch_pin "$base/sing-box" https://github.com/SagerNet/sing-box.git dd41fd809165ededc39f55d8017713cc7a223b30
(
  cd "$base/sing-box"
  git diff --quiet
  "$GO26" mod download
  "$GO26" mod verify
  ndk="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
  for spec in 'arm64:aarch64-linux-android:arm64-v8a' 'amd64:x86_64-linux-android:x86_64'; do
    IFS=: read -r arch triple abi <<< "$spec"
    export GOOS=android GOARCH="$arch" CGO_ENABLED=1 CC="$ndk/${triple}26-clang"
    tags=with_quic,with_utls,http2legacy,badlinkname,tfogo_checklinkname0
    ldf='-X runtime.godebugDefault=multipathtcp=0,tlssha1=1 -checklinkname=0 -X github.com/sagernet/sing-box/constant.Version=1.14.11 -s -w -buildid= -linkmode=external -extldflags=-Wl,-z,max-page-size=16384,-z,common-page-size=16384'
    "$GO26" build -mod=readonly -trimpath -buildvcs=false -tags "$tags" -ldflags "$ldf" -buildmode=pie -o "$root/android/app/src/main/jniLibs/$abi/libsingbox_exec.so" ./cmd/sing-box
    "$GO26" version -m "$root/android/app/src/main/jniLibs/$abi/libsingbox_exec.so" > "$root/.build/evidence/sing-box-$abi-build-info.txt"
    "$CC" -O2 -fPIE -pie -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 "$root/android/multicore/exec_parent_guard.c" -o "$root/android/app/src/main/jniLibs/$abi/libengine_guard.so"
  done
)
curl --fail --location --retry 1 --max-time 120 https://github.com/heiher/hev-socks5-tunnel/releases/download/2.21.0/hev-socks5-tunnel.aar -o android/app/libs/hev-socks5-tunnel.aar
echo '1bbdf035cf1185bcff63a3c8396b4949cff8cf385023d3f4d16dff786902ad34  android/app/libs/hev-socks5-tunnel.aar' | sha256sum -c -
curl --fail --location --retry 1 --max-time 90 https://repo.maven.apache.org/maven2/org/yaml/snakeyaml/2.7/snakeyaml-2.7.jar -o android/app/libs/snakeyaml-2.7.jar
echo '2e194eba45a67dee19a4e272f4a04b18de8054e9f598b094382f6dae0b0e4b5e  android/app/libs/snakeyaml-2.7.jar' | sha256sum -c -
mkdir -p android/app/src/main/assets/licenses/generated
cp LICENSE NOTICE THIRD_PARTY_NOTICES.md licenses/*.txt android/app/src/main/assets/licenses/generated/
sha256sum android/app/libs/* android/app/src/main/jniLibs/*/*.so > .build/evidence/native.sha256
echo 'Native sources and verified public artifacts prepared; not permission to distribute.'
