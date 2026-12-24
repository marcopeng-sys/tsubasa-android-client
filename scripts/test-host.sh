#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .build/host/classes
root=android/app/src/main/java/io/github/marcopengsys/tsubasaclient
javac --release 17 -d .build/host/classes "$root/Toml.java" smoke/TomlTest.java "$root/RoutePlan.java" smoke/RoutePlanTest.java
javac --release 17 -cp .build/host/classes -d .build/host/classes "$root/PrecisePolicy.java" smoke/PrecisePolicyTest.java
javac --release 17 -cp .build/host/classes -d .build/host/classes smoke/RegionalPresetTest.java
java -cp .build/host/classes io.github.marcopengsys.tsubasaclient.RegionalPresetTest
java -cp .build/host/classes io.github.marcopengsys.tsubasaclient.PrecisePolicyTest
java -cp .build/host/classes io.github.marcopengsys.tsubasaclient.TomlTest
java -cp .build/host/classes io.github.marcopengsys.tsubasaclient.RoutePlanTest android/app/src/main/assets/cn-ipv4-apnic-20261224.txt
# Host-only org.json artifact; never bundled. Verify upstream digest.
curl --fail --location --retry 1 --max-time 90 https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o .build/host/json-20240303.jar
echo '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  .build/host/json-20240303.jar' | sha256sum -c -
cp=android/app/libs/snakeyaml-2.7.jar:.build/host/json-20240303.jar
javac --release 17 -cp "$cp" -d .build/host/classes "$root/Profile.java" "$root/YamlImport.java" "$root/SubscriptionInput.java" smoke/YamlImportTest.java
java -cp ".build/host/classes:$cp" io.github.marcopengsys.tsubasaclient.YamlImportTest

javac --release 17 -cp ".build/host/json-20240303.jar" -d .build/host/classes "$root/HealthSnapshot.java" smoke/HealthSnapshotTest.java
java -cp ".build/host/classes:.build/host/json-20240303.jar" io.github.marcopengsys.tsubasaclient.HealthSnapshotTest
