<div align="center">

<img src="icon.png" alt="OpenSparkCine app icon" width="96" height="96">

# OpenSparkCine

**The open field monitor for the Pixboom Spark.**<br>
Exposure assists, camera control and playback over the camera's own Wi-Fi.<br>
Free and open source.

[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE) [![Download APK](https://img.shields.io/badge/Download_APK-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest)

[Docs](https://cinemagowski.github.io/OpenSparkCine/) · [Releases](https://github.com/cineMAGOWSKI/OpenSparkCine/releases)

<img alt="OpenSparkCine live monitor" src="docs/screens/monitor.jpg" width="820">

</div>

## Supported camera

| Camera | Live view | Camera control | Playback | Tested firmware |
| --- | :---: | :---: | :---: | --- |
| **Pixboom Spark** | ✅ | ✅ | ✅ | 1.3.9 |

> [!WARNING]
> Camera control is reverse-engineered and can be incomplete. Check that recording starts and
> stops on the camera body until you trust the link.

## Features

- **Catch exposure before the take.** False color with a movable legend, zebras, peaking, histogram and a pseudo log view.
- **Frame once.** Grid, aspect guides, crosshair, anamorphic desqueeze and mirror.
- **Run the camera.** Record (also Pre-record and Buffer), resolution, frame rate, shutter, iris, ISO, white balance and Auto WB.
- **Know your take.** STBY/REC chip counting real time, frames, or the length of the file.
- **Review on set.** Browse and play the clips on the camera.

Assists change only what you see, never the recording.

## See it in action

<table>
  <tr>
    <td width="50%" valign="top"><img alt="False color" src="docs/screens/false-color.jpg"><br><strong>False color.</strong> With its IRE legend.</td>
    <td width="50%" valign="top"><img alt="Peaking, guides, grid and histogram" src="docs/screens/assists.jpg"><br><strong>Focus and framing.</strong> Peaking, 2.39:1 guides, grid and histogram.</td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img alt="Media library" src="docs/screens/media.jpg"><br><strong>Media library.</strong> Clips on the camera.</td>
    <td width="50%" valign="top"><img alt="Clean monitor" src="docs/screens/spoon.jpg"><br><strong>Monitor.</strong> Live view with the camera values.</td>
  </tr>
</table>

Screenshots are the Windows build fed by a stand-in camera (`tools/demo-camera.mjs`) with frames from PXBC footage.

## Install

| Platform | How | Notes |
| --- | --- | --- |
| **Android** | [APK from Releases](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest) | Android 10 or newer. Signed with a debug key. |
| **Windows** | [ZIP from Releases](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest) | Unpack and run. Or build from source with JDK 22 or newer. |
| **macOS** | [DMG from Releases](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest) | Apple silicon and Intel. Not notarized and not yet tried on a Mac. |
| **iPad and iPhone** | [IPA from Releases](https://github.com/cineMAGOWSKI/OpenSparkCine/releases/latest) | iOS 17 or newer, signed with your own Apple ID. Early state. See [ios/README.md](ios/README.md). |

Join the camera's Wi-Fi first. It accepts one controlling device at a time, so close the browser remote.

## Build from source

```powershell
.\gradlew.bat :desktop:run
.\gradlew.bat :android:assembleRelease
.\gradlew.bat :pixboom:test
```

The Android build needs the Android SDK (`tools\install-android-sdk.ps1`).

## Architecture

| Layer | Path | Purpose |
| --- | --- | --- |
| Camera protocol | `pixboom/` | Pixboom web remote protocol and camera session |
| Screens | `ui/` | Shared by Windows and Android |
| Shells | `desktop/`, `android/` | App start and preview rendering |
| OpenCine modules | `opencine-*/` | OpenCine core, media and monitor UI (commit `61b04db`) |
| iOS app | `ios/` | SwiftUI app on OpenCine's MonitorUI |

This repository is a fork of OpenCine; OpenCine's own sources stay in its history.

## Credits

Created by **cineMAGOWSKI**. Built on [OpenCine](https://github.com/erik-sutton95/OpenCine) by **Erik Sutton**;
this page follows the layout of [OpenPocketCine](https://github.com/erik-sutton95/OpenPocketCine), and the preview
assists follow its behaviour. Contributors of both projects are listed in [NOTICE](NOTICE).

## License

[Apache 2.0](LICENSE). Third-party licenses are listed in [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

Not affiliated with or endorsed by Pixboom. Names are used for identification only.
