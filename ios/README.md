# OpenSparkCine for iPad and iPhone

There is no App Store or TestFlight build: the app is signed with **your own** Apple ID. This repository
holds no accounts, certificates or keys.

## With a Mac: Apple's own Xcode, nothing to type

The official way, with a free Apple ID.

1. Install **Xcode** from the Mac App Store.
2. Download `OpenSparkCine-…-ios-xcode-project.zip` from the [latest release](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest) and double-click it.
3. Double-click `OpenSparkCine.xcodeproj`.
4. Click the project, open **Signing & Capabilities** and pick your Apple ID as the Team.
5. Connect the iPad or iPhone, choose it at the top of the window and press **▶**.

The first time, the device asks you to turn on Developer Mode (Settings, Privacy & Security) and to
trust your ID (Settings, General, VPN & Device Management). These are Apple's standard steps for apps
you sign yourself; nothing on the device is modified.

## Without a Mac: the ready IPA

1. Download `OpenSparkCine-…-ios-unsigned.ipa` from the [latest release](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest).
2. On a Windows PC install [Sideloadly](https://sideloadly.io) (or [AltStore](https://altstore.io)).
3. Connect the device by cable, drop the IPA on the window and sign in with your Apple ID.
4. Allow it on the device as above.

These are third-party tools, not Apple's, and they receive your Apple ID sign-in.

With a free Apple ID, either way, the app stops opening after **7 days** and has to be installed again;
a paid Apple developer account lasts a year.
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
