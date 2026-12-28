#!/bin/bash
# Runs xtool with the local anisette fix. Usage: bash xtool.sh auth login
export PATH=/opt/swift/usr/bin:$PATH
python3 -I "$(dirname "$0")/anisette_proxy.py" &
proxy=$!
python3 -I "$(dirname "$0")/usbmux_relay.py" &
relay=$!
trap 'kill $proxy $relay 2>/dev/null' EXIT
# The iPad stays on Windows ("Apple Devices" must be installed there).
export USBMUXD_SOCKET_ADDRESS=127.0.0.1:27015
sleep 1
XTL_OMNISETTE_URL=http://127.0.0.1:6969 xtool "$@"
