#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .build/host/classes
root=android/app/src/main/java/io/github/marcopengsys/tsubasaclient
javac --release 17 -d .build/host/classes "$root/Toml.java" smoke/TomlTest.java "$root/RoutePlan.java" smoke/RoutePlanTest.java
java -cp .build/host/classes io.github.marcopengsys.tsubasaclient.TomlTest
java -cp .build/host/classes io.github.marcopengsys.tsubasaclient.RoutePlanTest android/app/src/main/assets/cn-ipv4-apnic-20261224.txt
# Host-only org.json artifact; never bundled. Verify upstream digest.
curl --fail --location --retry 1 --max-time 90 https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o .build/host/json-20240303.jar
echo '0ebb88e8fb5122b7506d5cf1d69f1ccdb790d22a  .build/host/json-20240303.jar' | sha1sum -c -
printf '%s\n' 'package io.github.marcopengsys.tsubasaclient; final class BuildConfig { static final boolean MULTICORE_TEST=false; }' > .build/host/BuildConfig.java
cp=android/app/libs/snakeyaml-2.7.jar:.build/host/json-20240303.jar
javac --release 17 -cp "$cp" -d .build/host/classes .build/host/BuildConfig.java "$root/Profile.java" "$root/YamlImport.java" "$root/SubscriptionInput.java" smoke/YamlImportTest.java
java -cp ".build/host/classes:$cp" io.github.marcopengsys.tsubasaclient.YamlImportTest
