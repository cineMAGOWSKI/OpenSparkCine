<div align="center">

<img src="icon.png" alt="OpenSparkCine app icon" width="112" height="112">

# OpenSparkCine

**A free, open source field monitor and remote for the Pixboom Spark.**<br>
Live view, exposure assists, camera control and playback over the camera's own Wi-Fi.

[![Download](https://img.shields.io/badge/DOWNLOAD-latest_release-2ea44f?style=for-the-badge)](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest)
[![Documentation](https://img.shields.io/badge/DOCS-read-555555?style=for-the-badge)](https://cinemagowski.github.io/OpenSparkCine/)
[![License](https://img.shields.io/badge/LICENSE-Apache_2.0-1f6feb?style=for-the-badge)](LICENSE)

<img alt="OpenSparkCine live monitor" src="docs/screens/monitor.jpg" width="900">

</div>

## Pseudo log: see into the shadows

The Spark sends its preview without a log option or LUT. Pseudo log lifts the shadows, lowers the
contrast and rolls off the highlights, so dark parts of the frame can be judged. It changes only what
you see on the monitor, never the recording, and you can set highlights, shadows and black lift.

![The same frame without and with pseudo log](docs/screens/pseudo-log.jpg)

## Media library with thumbnails

The camera serves no thumbnails, so the app makes its own. Press **Make thumbnails** and the camera
plays each clip for a moment while the app keeps a picture of it: about **one second per clip**
(103 clips took 86 seconds on a Spark). The pictures stay on your device, so each clip is done once.
Clips you play yourself get theirs on the way.

A stopped run carries on where it ended and picks up new clips. Under **Settings, App** you can have
thumbnails made automatically while Media is open, see how much room they take and clear them.

![Media library while thumbnails are being made](docs/screens/media.jpg)

## Exposure, focus and framing

| | |
| :---: | :---: |
| ![False color](docs/screens/false-color.jpg) | ![Peaking, guides, grid and histogram](docs/screens/assists.jpg) |
| **False color** with a movable IRE legend | **Peaking**, 2.39:1 guides, grid and histogram |

- **Exposure:** false color, zebras, histogram, pseudo log
- **Focus and framing:** peaking, grid, aspect guides, crosshair, anamorphic desqueeze, mirror
- **Camera:** record (also Pre-record and Buffer), resolution, frame rate, shutter, iris, ISO, white balance, Auto WB
- **Takes:** a STBY/REC timer counting real time, frames or the length of the file
- **Connection:** the app says when Wi-Fi is off, on the wrong network or the camera is busy

## Updates

The app looks on GitHub for a newer release. On Windows, Mac and Android it downloads the file and you
unpack or install it; on iPad and iPhone it only tells you. Both can be turned off under
**Settings, App**. The camera's Wi-Fi has no internet, so this happens when the device also has another
connection.

## Download

Everything is on the [releases page](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest).
The Mac files and the Xcode project are not there yet; the iPad and iPhone IPA is.

| Device | File | Notes |
| --- | --- | --- |
| **Android** 10+ | `.apk` | Signed with a debug key, so the phone asks before installing. |
| **Windows** | `windows-x64.zip` | Unpack and run `OpenSparkCine.exe`. |
| **Mac** | `macos-apple-silicon.dmg`, `macos-intel.dmg` | Not notarized and not yet tried on a Mac. Allow it under System Settings, Privacy & Security. |
| **iPad, iPhone** (iOS 17+), with a Mac | `ios-xcode-project.zip` | Open in Xcode and press Run, [steps here](ios/README.md). Early state. |
| **iPad, iPhone**, without a Mac | `ios-unsigned.ipa` | Install with Sideloadly or AltStore, [steps here](ios/README.md). |

Then join the camera's Wi-Fi (`pixboom-spark` by default). The camera accepts one controlling device
at a time, so close the browser remote.

> [!WARNING]
> Unofficial: built on Pixboom's web remote client and documentation, and tested with firmware **1.3.9** only.
> Check on the camera body that recording starts and stops until you trust the link.

## Build from source

```powershell
.\gradlew.bat :desktop:run              # Windows or macOS, JDK 22 or newer
.\gradlew.bat :android:assembleRelease  # needs the Android SDK: tools\install-android-sdk.ps1
.\gradlew.bat :pixboom:test
```

For iPad and iPhone see [ios/README.md](ios/README.md).

| Path | What is there |
| --- | --- |
| `pixboom/` | The Spark's web remote protocol and camera session |
| `ui/` | Screens shared by Windows, macOS and Android |
| `desktop/`, `android/` | App start and preview rendering |
| `ios/` | SwiftUI app for iPad and iPhone |
| `opencine-*/` | OpenCine core, media and monitor UI (commit `61b04db`) |

## Credits and license

Created by **cineMAGOWSKI**. Built on [OpenCine](https://github.com/erik-sutton95/OpenCine) by **Erik Sutton**
and contributors, with preview assists modelled on [OpenPocketCine](https://github.com/erik-sutton95/OpenPocketCine).
See [NOTICE](NOTICE) and [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). [Apache 2.0](LICENSE).

Screenshots are the app fed by a stand-in camera (`tools/demo-camera.mjs`) with frames from the
author's footage. Not affiliated with or endorsed by Pixboom; names are used for identification only.
