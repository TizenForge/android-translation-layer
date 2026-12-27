<img src="icon.svg" alt="" width="96" height="96">

# Android Translation Layer for Tizen

Run Android TV apps on Samsung TVs with Tizen. Install one APK from a Linux PC and control it with the TV remote. The first app installs a shared runtime. Samsung Home stays in place.

## Install an app

Use the [TizenForge CLI](https://github.com/TizenForge/tizenforge#getting-started) with Developer Mode enabled. You do not need Nix, root or a Samsung partner account. Replace `app.apk` with the path to your APK. The first install asks for the TV address and checks the TV.

```sh
tizenforge install app.apk
```

Select the app in the TV app list. Save the package ID from the install output. This check does not guarantee that the TV will accept the signing certificate or that the app will play protected media.

### Remove an app

Use `tizenforge uninstall org.smarttube.stable` for SmartTube Stable. For another app, substitute its package ID. Once all Android apps are gone, you can remove the shared runtime with `tizenforge uninstall atl`.

### What runs on the TV

This TizenForge fork of the [Android Translation Layer](https://gitlab.com/android_translation_layer/android_translation_layer) replaces the desktop GTK interface with TV integration. It uses the Android 12 Java framework and graphics code. [ART Standalone](https://github.com/TizenForge/art-standalone) runs the app code. [Bionic Translation](https://github.com/TizenForge/bionic-translation) loads native libraries. [APK Wrapper](https://github.com/TizenForge/apk-wrapper) builds each TV package.

## Status

- The target range is Tizen 3.0 to 10. Tizen 3.0 [needs root access to start a package](docs/limits.md#tizen-3-and-2). The main test TV is a Samsung S90C with Tizen 7.0. SmartTube and TizenTube Cobalt also ran on one rooted TV with Tizen 3.0. The other versions passed checks with their firmware files on a PC, and [no TV with them ran an app yet](docs/limits.md#tizen-before-65).
- SmartTube and Jellyfin played media with the TV decoders and responded to the remote. Text fields use the Samsung keyboard. Most tests did not include account sign-in.
- The runtime uses 32-bit ARM. Apps with only 64-bit code or a dependency on Google Play Services do not work. [Full setup](https://github.com/TizenForge/system) adds on-TV installation and Widevine support. Only Widevine needs the root helpers of System, but the setup itself needs root.
- On the x86 desktop build, each of the 54 JUnit modules gives the result of the Android 12 emulator or a written reason. Of 9456 tests in six CTS modules of Android 12, 9242 pass and 196 have a written reason for a different result.

## Getting started

These steps build the runtime itself. To use a packaged runtime, follow [Install an app](#install-an-app).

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

For normal use, [install the APK](#install-an-app) from your PC. Each app has its own icon and package ID.

For development, run an APK without a session with [tizenforge](https://github.com/TizenForge/tizenforge) alone: `tizenforge run --root app.apk --build --atl path:<checkout of ATL>`. To run an app with a session of `devtools/tv/sessions`, you need `tizenforge` on `PATH` and a folder with the APKs:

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

> Most of the TizenForge changes in this fork were written with AI tools.

## License

The code of the Android Translation Layer has the license [GPL-3.0](LICENSE.txt). The files of Android have the Apache License 2.0.

TizenForge is an independent project. Samsung, Google and The Linux Foundation do not make, approve or support it. Samsung is a trademark of Samsung Electronics Co., Ltd. Tizen is a trademark of The Linux Foundation. Android and Google Play are trademarks of Google LLC. Other names are trademarks of their owners. Widevine is a trademark of Google LLC. Prime Video is a trademark of Amazon.com, Inc.

The Android robot in the project icon is reproduced or modified from work created and shared by Google and used according to the terms described in the [Creative Commons 3.0 Attribution License](https://creativecommons.org/licenses/by/3.0/).
