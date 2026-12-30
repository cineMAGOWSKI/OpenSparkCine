---
title: Setup and build
description: Connect to the camera and build the Windows and Android apps.
---

## Connect

Join the camera's Wi-Fi network; the camera is at `192.168.1.1`. It accepts one controlling
device at a time, so close the browser remote and other apps.

On Android, **Scan Wi-Fi screen** reads the network name and password from the camera's Wi-Fi
screen and keeps the phone on that network.

## Windows

Requires JDK 22 or newer.

```powershell
.\gradlew.bat :desktop:run
```

## Android

Requires the Android SDK and Android 10 or newer on the phone.

```powershell
.\gradlew.bat :android:assembleRelease
adb install -r android\build\outputs\apk\release\android-release.apk
```

## Tests

```powershell
.\gradlew.bat :pixboom:test
```
