#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
command -v xcodegen >/dev/null || brew install xcodegen
xcodegen generate
grep -A14 "@protocol ShipanKitPlatform <" ../shared/build/bin/iosSimulatorArm64/debugFramework/ShipanKit.framework/Headers/ShipanKit.h || true
mkdir -p output
xcodebuild -project Shipan.xcodeproj -scheme Shipan -configuration Debug \
  -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath build ARCHS=arm64 ONLY_ACTIVE_ARCH=YES CODE_SIGNING_ALLOWED=NO \
  SHIPAN_PREBUILT=YES FRAMEWORK_SEARCH_PATHS="$PWD/../shared/build/bin/iosSimulatorArm64/debugFramework" build
app=build/Build/Products/Debug-iphonesimulator/Shipan.app
test -x "$app/Shipan"
ditto -c -k --keepParent "$app" output/Shipan-simulator.zip
device=$(xcrun simctl list devices available -j | python3 -c '
import json,sys
phones=[d for os,devices in json.load(sys.stdin)["devices"].items() if "iOS" in os
        for d in devices if d["name"].startswith("iPhone")]
print(next((d for d in phones if d["name"]=="iPhone 16 Pro"),phones[-1])["udid"])')
xcrun simctl bootstatus "$device" -b
xcrun simctl install "$device" "$app"
for page in first 0 1 2 3 4; do
    launch=$(SIMCTL_CHILD_SHIPAN_PREVIEW="$page" xcrun simctl launch --terminate-running-process "$device" cn.shipan.app)
    echo "$launch"
    sleep 6
    kill -0 "${launch##* }"
    xcrun simctl io "$device" screenshot "output/$page.png"
done
