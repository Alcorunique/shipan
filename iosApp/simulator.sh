#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
app=build/Build/Products/Debug-iphonesimulator/Shipan.app
if [[ "${1:-all}" != "smoke" ]]; then
command -v xcodegen >/dev/null || brew install xcodegen
xcodegen generate
mkdir -p output
xcodebuild -project Shipan.xcodeproj -scheme Shipan -configuration Debug \
  -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath build ARCHS=arm64 ONLY_ACTIVE_ARCH=YES CODE_SIGNING_ALLOWED=NO \
  SHIPAN_PREBUILT=YES FRAMEWORK_SEARCH_PATHS="$PWD/../shared/build/bin/iosSimulatorArm64/debugFramework" build
test -x "$app/Shipan"
test "$(plutil -extract CADisableMinimumFrameDurationOnPhone raw "$app/Info.plist")" = true
ditto -c -k --keepParent "$app" output/Shipan-simulator.zip
if [[ "${1:-all}" == "build" ]]; then exit 0; fi
fi
device=$(xcrun simctl list devices available -j | python3 -c '
import json,sys
phones=[d for os,devices in json.load(sys.stdin)["devices"].items() if "iOS" in os
        for d in devices if d["name"].startswith("iPhone")]
print(next((d for d in reversed(phones) if d["name"]=="iPhone 16 Pro"),phones[-1])["udid"])')
echo "Booting $device"
xcrun simctl boot "$device" || xcrun simctl list devices booted | grep -F "$device"
xcrun simctl bootstatus "$device"
xcrun simctl install "$device" "$app"
for page in first 0 1 2 3 4; do
    echo "Launching screen $page"
    SIMCTL_CHILD_SHIPAN_PREVIEW="$page" xcrun simctl launch --stderr="$PWD/build/$page.stderr" --terminate-running-process "$device" cn.shipan.app > build/launch.txt
    launch=$(cat build/launch.txt)
    echo "$launch"
    sleep 10
    if ! kill -0 "${launch##* }"; then
        tail -100 "build/$page.stderr" || true
        exit 1
    fi
    xcrun simctl io "$device" screenshot "output/$page.png"
    kill -0 "${launch##* }"
done
