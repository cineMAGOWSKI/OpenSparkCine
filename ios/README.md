# OpenSparkCine for iPad and iPhone

There is no TestFlight build: you compile and sign it with your own Apple ID. This repository holds no
accounts, certificates or keys.

`OpenSparkCine/` is the app. `OpenCine/` holds the OpenCine targets it needs, unchanged.

## On a Mac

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
