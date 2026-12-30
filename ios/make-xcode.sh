#!/bin/bash
# Creates ios/OpenSparkCine.xcodeproj on a Mac. Needs Xcode and XcodeGen (brew install xcodegen).
set -euo pipefail
cd "$(dirname "$0")"
icons=Assets.xcassets/AppIcon.appiconset
mkdir -p "$icons"
# An app icon must not have an alpha channel; the round trip through JPEG drops it.
sips -s format jpeg -s formatOptions 100 OpenSparkCine/Resources/Icon.png --out "$icons/icon.jpg" >/dev/null
sips -s format png -z 1024 1024 "$icons/icon.jpg" --out "$icons/icon.png" >/dev/null
rm "$icons/icon.jpg"
cat > "$icons/Contents.json" <<'JSON'
{
  "images" : [ { "filename" : "icon.png", "idiom" : "universal", "platform" : "ios", "size" : "1024x1024" } ],
  "info" : { "author" : "xcode", "version" : 1 }
}
JSON
xcodegen generate
