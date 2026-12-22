<img src="icon.svg" alt="" width="96" height="96">

# Android Translation Layer for Tizen

Run unchanged Android TV apps on Samsung TVs with Tizen. You do not need Android on the TV or a Samsung partner account. You do not root the TV: `tizenforge setup` gets temporary root access in memory over Developer Mode, on supported firmware.

This is the TizenForge fork of the [Android Translation Layer](https://gitlab.com/android_translation_layer/android_translation_layer) (ATL), with changes since 2026. ATL runs Android apps on a Linux desktop with GTK. This fork has no GTK code. It uses the Java framework and the native graphics code of Android 12, and it replaces the system services of Android with small classes for the TV. ART comes from [art_standalone](https://github.com/TizenForge/art-standalone), and the Android libraries load through [bionic_translation](https://github.com/TizenForge/bionic-translation).

> Most of the TizenForge changes in this fork were written with AI tools.

## Status

- The apps target Tizen 6.5 to 10. The test TV is a Samsung S90C with Tizen 7.
- SmartTube, NewPipe, Jellyfin, VLC, Kodi, RetroArch, Moonlight and Wholphin start, play their media with the decoders of the TV, and take the keys of the remote.
- Text fields use the Samsung keyboard of the TV.
- On the x86 desktop build, each of the 54 JUnit modules gives the result of the Android 12 emulator or a written reason. Of 9456 tests in six CTS modules of Android 12, 9242 pass and 196 have a written reason for a different result.

## Getting started

You need a Linux PC (`x86_64`) with [Nix](https://nixos.org/download/) and flakes. The build runs some ARM programs, so the PC also needs QEMU user emulation for `arm` in `binfmt_misc`. On Debian and Ubuntu, the package `qemu-user-static` sets it up.

Build the runtime for the TV and for the x86 desktop build:

```sh
nix build
nix build .#desktop
```

[Builds](docs/architecture.md#builds) lists the other packages, for example `.#debug`, and the apps `nix run .#pack` and `nix run .#sign`.

Run the tests on the PC. They need no screen, no TV and no emulator, because the repository has the emulator results:

```sh
tests/run
tests/run input
tests/desktop/run.sh app.apk /var/tmp/out 30
```

## Run an app on the TV

For daily use, each Android app is a Tizen app of its own. Install the Android runtime with `tizenforge setup`, then install each APK with `tizenforge install app.apk`. TizenForge System makes the Tizen app on the TV, and Nix is not necessary. The [setup guide](https://tizenforge.github.io/setup.html) shows the steps. A site flake can also make the package of each app with `lib.wrap` of this flake.

For development, run an APK without a session with [tizenforge](https://github.com/TizenForge/tizenforge) alone: `tizenforge run app.apk --build --atl path:<checkout of ATL>`. To run an app with a session of `devtools/tv/sessions`, you need `tizenforge` on `PATH` and a folder with the APKs:

```sh
export ATLTV_APKS=<folder with smarttube.apk>
devtools/tv/run.sh app smarttube /var/tmp/smarttube
```

[Runs on the TV](docs/testing.md#runs-on-the-tv) describes which steps each tool does, the [site](docs/testing.md#site) and the signing certificates.

## Wrap an APK

`lib.wrapApk { apk = /abs/path/app.apk; }` makes the wrapper TPK of one APK file. It reads the package name and the label from the APK, and it adds the default ART options. tizenforge uses it. [Wrap an APK](docs/architecture.md#wrap-an-apk) gives the build command, the output and all arguments.

## Support a new app

Pin the APK in `tests/apps/apks.nix` and run `tests/run app-api`. The check lists the Android members of API level 31 or older that the app uses and ATL lacks. Then run the app on the TV, read the Android 12 source of each missing member and add it. [Support a new app](docs/new-app.md) gives the steps and the repository for each kind of fix.

## Documents

- [Architecture](docs/architecture.md): the layout of the repository, how ATL runs an app on the TV, the framework, the builds, the packages, the compile on the TV and the Tizen versions.
- [Support a new app](docs/new-app.md): how to find what an app needs, and where each fix goes.
- [Testing](docs/testing.md): the tests on the PC, the runs and checks on the TV, the tools and the rules for a change.
- [Performance](docs/performance.md): the measurements on the TV, with their dates and commits.
- [Limits](docs/limits.md): what ATL does not do, the recorded decisions and the Tizen versions before 6.5.
- [Open work](docs/todo.md): the open items and the decisions of the owner.
- [DRM](docs/drm.md): how `MediaDrm` plays Widevine streams, with the test results.
- [Projectivy Launcher](docs/projectivy.md): the launcher as the Home app, with the result of each option.

## License

The code of the Android Translation Layer has the license [GPL-3.0](LICENSE.txt). The files of Android have the Apache License 2.0.

TizenForge is an independent project. Samsung, Google and The Linux Foundation do not make, approve or support it. Samsung is a trademark of Samsung Electronics Co., Ltd. Tizen is a trademark of The Linux Foundation. Android and Google Play are trademarks of Google LLC. Other names are trademarks of their owners. Widevine is a trademark of Google LLC. Prime Video is a trademark of Amazon.com, Inc.

The Android robot in the project icon is reproduced or modified from work created and shared by Google and used according to the terms described in the [Creative Commons 3.0 Attribution License](https://creativecommons.org/licenses/by/3.0/).
