# OpenSparkCine for iPad and iPhone

There is no App Store or TestFlight build: the app is signed with **your own** Apple ID. This repository
holds no accounts, certificates or keys.

## The easy way: install the ready IPA

No Mac and no compiling needed.

1. Download `OpenSparkCine-…-ios-unsigned.ipa` from the [latest release](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest).
2. On a Windows PC or a Mac install [Sideloadly](https://sideloadly.io) (or [AltStore](https://altstore.io)).
3. Connect the iPad or iPhone by cable, drop the IPA on the tool and sign in with your Apple ID.
4. On the device allow it: Settings, General, VPN & Device Management, trust your ID. Turn on Developer
   Mode under Privacy & Security if asked.

With a free Apple ID the app stops after **7 days** and has to be installed again; a paid developer
account lasts a year. These are third-party tools that receive your Apple ID sign-in, so use one you
are comfortable with.

## With Xcode on a Mac

```bash
brew install xcodegen
bash make-xcode.sh
open OpenSparkCine.xcodeproj
```

Choose your team under Signing & Capabilities, pick the device and press Run.

`OpenSparkCine/` is the app. `OpenCine/` holds the OpenCine targets it needs, unchanged.

## With xtool on a Mac

Install [xtool](https://xtool.sh), sign in with your Apple ID, then in `OpenSparkCine/`:

```bash
xtool dev
```

## On Windows, through WSL2

This is how it is developed. It needs Ubuntu in WSL2 with Swift and xtool, an iOS SDK set up in xtool,
Node.js and "Apple Devices" on Windows.

```bash
bash xtool.sh auth login
bash build.sh OpenSparkCine
```

`anisette_proxy.py` works around [xtool issue 538](https://github.com/xtool-org/xtool/issues/538). It passes
only device identity requests to the public server `mac-ani.jkcoxson.com`, never the Apple ID or password.

## State

Behind the Android app and still being tested on devices. Change `bundleID` in `OpenSparkCine/xtool.yml`
if Apple reports that the identifier is taken.
