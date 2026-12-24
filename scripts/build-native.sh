#!/usr/bin/env bash
# SOURCE BUILD TEMPLATE; intentionally no upload/signing. Run only with permitted dependencies.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/28.2.13676358}"
export GOTOOLCHAIN=local
export GOFLAGS=-trimpath
test "$("$GO27" version | awk '{print $3}')" = go1.27.3
test "$(basename "$ANDROID_NDK_HOME")" = 28.2.13676358
test -f "$ANDROID_NDK_HOME/source.properties"
test "$("$GO27" env GOSUMDB)" != off
mkdir -p .build/upstream .build/bin .build/evidence android/app/libs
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
  cp "$root/native-patches/direct.go" mobile/precise_direct.go
  git apply "$root/native-patches/path-probe.patch"
  cp "$root/native-patches/pathprobe_test.go" internal/yamabiko/pathprobe_test.go
  "$(dirname "$GO27")/gofmt" -w mobile/precise_direct.go mobile/tunnel.go internal/yamabiko/pathprobe.go internal/yamabiko/tunnel.go
  "$GO27" mod download
  "$GO27" mod verify
  export PATH="$(dirname "$GO27"):$root/.build/bin:$PATH" GOBIN="$root/.build/bin"
  "$GO27" install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261210021432-8278c22f72ca
  "$GO27" install golang.org/x/mobile/cmd/gobind@v0.0.0-20261210021432-8278c22f72ca
  "$GO27" list -m all > "$root/.build/evidence/yamabiko-modules.txt"
  "$root/.build/bin/gomobile" init
  "$root/.build/bin/gomobile" bind -trimpath -target=android/arm64,android/amd64 -androidapi=26 -o "$root/android/app/libs/yamabiko.aar" ./mobile
  cmp go.mod "$root/native-lock/yamabiko.go.mod"
  cmp go.sum "$root/native-lock/yamabiko.go.sum"
)
curl --fail --location --retry 1 --max-time 90 https://repo.maven.apache.org/maven2/org/yaml/snakeyaml/2.7/snakeyaml-2.7.jar -o android/app/libs/snakeyaml-2.7.jar
echo '2e194eba45a67dee19a4e272f4a04b18de8054e9f598b094382f6dae0b0e4b5e  android/app/libs/snakeyaml-2.7.jar' | sha256sum -c -
mkdir -p android/app/src/main/assets/licenses/generated
cp LICENSE NOTICE THIRD_PARTY_NOTICES.md licenses/*.txt android/app/src/main/assets/licenses/generated/
sha256sum android/app/libs/* > .build/evidence/native.sha256
echo 'Native sources and verified public artifacts prepared; source build complete.'
