#!/usr/bin/env bash
set -euo pipefail
w=$(cd "$(dirname "$0")/.." && pwd)
a="$w/source/arena02/android"
lab=$HOME/work/brainring-virtual-lab-20261128/apk-lab/native-ui
jdk=$HOME/projects/hardware/obd-dashboard/.android-build/jdk/sysroot/usr/lib/jvm/java-21-openjdk-arm64/bin
api=$HOME/work/brainring-ota-priority-test7-20261127/android-37.jar
base=${BR_RESOURCE_APK:-$HOME/work/brainring-smooth-498/source/arena02/android/build/base.apk}
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
mkdir -p "$t/com/android/tools"
cp "$lab/classes/robolectric.properties" "$t/"
printf 'android_resource_apk=%s\nandroid_merged_manifest=%s/AndroidManifest.xml\nandroid_merged_resources=%s/res\nandroid_custom_package=com.quizbuzzer.kolyademo\n' "$base" "$a" "$a" > "$t/com/android/tools/test_config.properties"
"$jdk/javac" -source 8 -target 8 -encoding UTF-8 -cp "$api" -d "$t" "$a"/src/com/quizbuzzer/kolyademo/*.java
cp="$t:$api:$(printf '%s:' "$lab"/deps/*.jar)"
"$jdk/javac" -encoding UTF-8 -cp "$cp" -d "$t" "$a/test-ui/SessionActivityLifecycleTest.java" "$a/test-ui/ActivitySmokeTest.java" "$a/test-ui/ControllerDomainTest.java" "$a/test-ui/FullAuditRegressionTest.java" "$a/test-ui/ReworkSessionTest.java" "$a/test-ui/AuditBoundaryTest.java" "$a/test-ui/TeamRosterStateTest.java" "$a/test-ui/TeamRemovalAndSystemBars398Test.java" "$a/test-ui/ApkUpdateLifecycleTest.java" "$a/test-ui/OtaFault475Test.java" "$a/test-ui/Recovery473Test.java" "$a/test-ui/ManagedUpdateUiTest.java" "$a/test-ui/SoftwareUpdateUiTest.java" "$a/test-ui/CheckpointRecovery497Test.java" "$a/test-ui/AppUpdateCatalogTest.java" "$a/test-ui/UpdateCoordinatorTest.java" "$a/test-ui/OtaCommandJournalTest.java" "$a/test-ui/WifiScreenTest.java"
cd "$a"
if [ "$#" -eq 0 ]; then set -- com.quizbuzzer.kolyademo.SessionActivityLifecycleTest; fi
timeout 180 "$jdk/java" -Xmx1600m -Djava.awt.headless=true -Drobolectric.enabledSdks=35 -Drobolectric.offline=true -Drobolectric.dependency.dir="$lab/runtime" --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED -cp "$cp" org.junit.runner.JUnitCore "$@"
