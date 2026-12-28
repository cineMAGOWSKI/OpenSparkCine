#!/bin/bash
# Builds an iOS app of this folder in WSL. Usage: bash build.sh SparkProbe [xtool dev arguments]
set -euo pipefail
export PATH=/opt/swift/usr/bin:$PATH
app=${1:?app folder name}
shift
src=$(cd "$(dirname "$0")" && pwd)
# Sources are mirrored to the Linux filesystem: building on /mnt/c is very slow.
work=$HOME/ios
mkdir -p "$work/$app" "$work/OpenCine"
for d in OpenCine "$app"; do
    find "$work/$d" -mindepth 1 -maxdepth 1 ! -name .build ! -name xtool -exec rm -rf {} +
    cp -r "$src/$d/." "$work/$d/"
done
cd "$work/$app"
if [ $# -eq 0 ]; then set -- build; fi
bash "$src/xtool.sh" dev "$@"
