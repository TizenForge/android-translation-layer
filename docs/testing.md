# Testing

## tests/run

`tests/run` is the one test command. It runs on the PC, without a screen, a TV or an emulator. `JOBS=<n>` sets the number of checks that run at the same time, and the default is 10:

```sh
tests/run                  # all checks
tests/run input            # the JUnit module "input"
tests/run 'app-*'          # the start of each real app
tests/run --list           # the names
```

Nix runs the checks in parallel. A check runs again only when a file that it uses changes. The script prints the end of the log of each check that fails. `nix flake check` runs the same checks. Set `TMPDIR` to a folder on a disk for a full run, because the runs fill the inodes of a small tmpfs.

The emulator with Android 12 is the reference. It ran each test APK once, and the repository has its results. The checks run the same APK in the desktop build, that is ATL on x86, and compare the results.

| check | content |
|---|---|
| `app-<app>` | a real app starts, draws its first picture and does not crash, see [Real apps](#real-apps) |
| `app-api` | the Android members that the real apps name and ATL lacks are the ones of `tests/apps/gaps.txt` |
| `junit-<module>` | one JUnit module of `tests/junit` |
| `cts-<module>` | one module of the Android 12 CTS: `animation`, `graphics`, `text`, `util`, `view` and `widget` |
| `desktop-service-start` | an app without an activity stays open while its new service starts one, and it ends after the last activity |
| `desktop-shutdown` | an app ends while a thread blocks in a socket read, and `DestroyJavaVM` takes at most 500 ms |
| `api-level` | the framework has no member newer than API level 31 |
| `aosp-list` | the class list of `src/aosp-exceptions.txt`, see [Exceptions](architecture.md#exceptions) |
| `device-fonts` | each system font of ATL has a file on Tizen 5.0 and 7, from the lists of font files in `tests/device-fonts` |
| `uep` | the ARM builds of ART and the bionic linker run through qemu. They map code from the file, and they copy it when a simulated UEP of Tizen 4 and 5 refuses the file |
| `ffmpeg` | the demuxer and the software audio player of the TV backend run through qemu with the [private FFmpeg](architecture.md#ffmpeg). Generated clips give the tracks, the packets and the sound of the desktop build. Libraries with other versions stand in for the FFmpeg of the TV |
| `wrapper-compare` | the packages of `apk-wrapper` against `nix/tv/wrap.nix` and `tizenforge-sign` |
| `host-test`, `host-tests`, `host-debug`, `host-clippy`, `host-format` | the tests on x86, the tests on ARM through qemu, a debug build, clippy and rustfmt of `src/host`. `host-tests` also decodes FLAC, ALAC and Vorbis with the private FFmpeg |

Each folder of `tests/` has the files of one kind of check, and `tests/default.nix` makes the checks. Only `tests/projectivy` is a separate tool, see [Projectivy Launcher](#projectivy-launcher).

To look at one app or APK, run the desktop build alone with `tests/desktop/run.sh <apk> <out dir> [seconds]`. The comment at its top lists the variables. `KEYBOARD=1` gives it a fake host keyboard that only logs. `ATLTV_NO_CODEC=av1` simulates a TV without an AV1 decoder. `DESKTOP=<dir>` sets the desktop build, and the default is `nix build .#desktop`.

## Real apps

`tests/apps/apks.nix` pins the APKs. `start.py` starts one in the desktop build and stops it after its first picture. The check fails if the app crashes, ends or draws nothing. The desktop build runs no 32-bit ARM code, so the apps with only such libraries (SmartTube and Wholphin) have no start check.

`app-api` reads the code of all pinned APKs, also of these two. It finds a missing class, method or field before an app reaches it. `gaps.txt` has each missing member with the reason. A new missing member fails the check. Add it to ATL, or add it to the file with a reason. To test an app that crashes on the TV, add its APK to `apks.nix` first.

## JUnit modules

Each folder of `tests/junit/` has JUnit 3 classes in `src/`. A module is for one area of the framework, and a test name tells the behaviour. `expected.txt` has the result of each test in the emulator. `tests/junit/record.sh <module>` records it again. `exceptions.txt` has the tests that give a different result in the desktop build, with the reason. `host-calls.txt` has a regular expression and then the lines of the desktop build log that it must find, in their order. The `window` module uses it for the calls of the host that holds off the screen saver. `API=<level> tests/junit/record.sh <module>` records the emulator of another API level in `expected-<level>.txt`. The desktop build compares with Android 12 only. For each test with another result at that level, the compare prints a `VERSION` line with the three results.

The modules `launcher` and `installer` need a TV, so the desktop build simulates it. `ATLTV_APPS` names a file with the Tizen apps of the TV, and a change of the file is an install or a removal. `ATLTV_INSTALLER` names the program that does the work of the System service. The tool `apk-install` of `apk-wrapper` applies the same rules with the development certificates of `tizenforge/loader`. `ATLTV_INSTALLED` is the folder of its packages. A file `refuse` in this folder makes the program refuse each job, as a user does.

`tests/desktop/runner` has the classes of ATL for the test runner of Android 12. `nix/runtime/framework.nix` builds them with the runner of Android into `test_runner.jar`, which the desktop build and the TV runs put on the class path.

## CTS

Each folder of `tests/cts/` is for one module of the Android 12 CTS. `emulator.txt` has the result of each test in the emulator. `exceptions.txt` has the tests that give a different result in the desktop build, with the reason. A test without a reason must give the emulator result. `PARTS` in `tests/cts/run.py` names the slow classes that run in several processes at the same time. The desktop build runs a class or a part with a difference a second time without other processes, so a slow host gives no false failure. The desktop build does not run a class that `exceptions.txt` names as `<class>#*`, because its result is known. The largest classes start first. `nix build .#cts` gives the APKs.

The last line of a CTS run counts the tests. "Tests" counts the tests that run in the desktop build, and "pass" counts the tests that pass without an entry in `exceptions.txt`. "With a reason" counts the entries of `exceptions.txt` that apply, also for tests that run only in the emulator and for tests that passed this time. So the last line does not change with the load of the host. When such tests exist, the lines before it name the tests that passed only in the second run and the listed tests that passed. The last line also counts the classes that did not run. "Differ" counts the other tests with another result than the emulator, and it must be 0. A test that fails or is skipped in both is only in "tests". `tests/cts/run.py emulator <module>` records the emulator.

## Emulator

`nix build .#emulator` builds `atltv-emu`. Run `atltv-emu create` once. `record.sh` stops a running emulator and starts a new one for each recording, because an emulator that runs for many hours can lose media events. `tests/cts/run.py emulator` uses the running emulator, so start a new one with `atltv-emu start` before it. Both scripts hold the lock `$XDG_RUNTIME_DIR/atltv-emu.lock`, so one recording does not stop the emulator of the other. `record.sh` builds the emulator of another API level with `lib.nix.emulatorFor`. For another API level, run `atltv-emu-<api> create` once. That emulator uses port 5584 and the lock `atltv-emu-<api>.lock`. The emulator of API 31 uses port 5580. The tests do not need the emulator when `expected.txt` or `emulator.txt` exists.

The emulator updates its WebView from the network. On 2026-12-16 it had WebView 159 instead of 91, and four tests of the JUnit module `webview` failed there. `atltv-emu adb shell pm uninstall-system-updates com.google.android.webview` gives back WebView 91. `atltv-emu adb shell pm disable-user com.android.vending` turns off the Play Store, which does the updates. A new emulator image must get both commands, or a recording must check the WebView version.

## Projectivy Launcher

`tests/projectivy/run.py` walks the settings of Projectivy Launcher with the remote keys. For each row it opens the row, changes it, reads the preferences of the app and restores it. Then it starts the app again with all changes of the page and compares each row and each preference. `rows.tsv` has the page, the name, the kind and the preference of each row. `EXPECT=1` writes this file again after a run without a failure. `apps.tsv` has the Tizen apps of the simulated TV. It takes more than 15 minutes, so `tests/run` does not run it. Run `tests/projectivy/run.py <Projectivy APK> <out dir> [page]...` after a change of the settings views, with the page that changed.

The test opens the rows of the kind `keep` but does not change them, because a change ends the walk of the page or needs a license. [projectivy.md](projectivy.md) has the result of these rows and of the rows that need a TV.

A run needs about 1 GB in the out folder. When the disk is full, the log of the desktop build stops, and the test reports "the desktop build does not answer".

## Functions of another TV

`devtools/tv/functions.py` finds the libraries and functions of the TV that ATL uses and that another firmware does not have. It takes the ATL package, the system files of a TV that runs ATL and the unpacked root of the other firmware:

```sh
devtools/tv/functions.py io.github.tizenforge.atl.tpk /path/to/tizen-7 /path/to/tizen-5
```

`functions.txt` has each known absent name with its effect. A new absent name gives the exit status 1. Add another way to ATL, or add the name to the file with its effect. The tool compares names, not signatures or behaviour. The firmware is not public, so `tests/run` does not run the tool.

### Firmware of another TV

`tests/firmware/run` starts ART on the libraries of an unpacked firmware in qemu. It needs a build of ATL and the root of the firmware. The loader starts ART, runs Java code of ICU and of the security provider, and loads the native code of ATL:

```sh
tests/firmware/run "$(nix build .#default --no-link --print-out-paths)" /path/to/rootfs
```

`tests/firmware/run` of the platform repository calls the functions of the same firmware that give the codecs, the Home app and other values. On 2026-12-25, both passed with the firmware of eleven TVs with Tizen 3.0 to 10.0, see the table in [Tizen versions](architecture.md#tizen-versions). `kernel.py` refuses each system call that Linux 4.1 does not have, because the oldest TVs have this kernel. For Tizen 3.0 the script removes the flag `BIND_NOW` from a copy of the loader, see [Tizen 3 and 2](limits.md#tizen-3-and-2). qemu has no decoder, no compositor, no UEP and no TV services, so a pass proves only that the libraries fit.

### Emulators of old versions

These emulators were tried on 2026-12-24. None of them runs the ARM build of ATL with a picture, so they are only a reference for single functions.

| emulator | result |
| --- | --- |
| Tizen Studio images: TV profile 4.0 (x86_0.0.126), mobile profile 5.0 (0.0.131), 5.5 (0.0.172) and 6.0 (0.0.187) | they start with the QEMU of Tizen Studio. A .NET package installs and starts. The public player plays pushed H.264 for 8 s in each one, and the web engine shows a page. They have no `libesplusplayer.so`, no `player_set_display_webapp`, no TV functions and no UEP. They are x86 and run no ARM code |
| ARM images of the Tizen project: 4.0, 5.0 and 6.0 for the Raspberry Pi, 5.5 for the ODROID | the libraries load in the user mode of QEMU. 5.5 starts slowly in a full QEMU, up to a console without a compositor |
| Samsung TV images 4.0.1, 5.0.1, 5.5.0 and 6.0 | not tried. The download needs the acceptance of terms, which only the owner can give |

The images of the first two rows come from `https://download.tizen.org`. The archive of the TV extension at `https://developer.samsung.com/smarttv/develop/tools/tv-extension/archive.html` has the images of the last row.

### Test an older TV

These steps are for a person with a TV with Tizen 4.0 to 6.0 or 6.5. They need no root. ATL did not run on such a TV yet, so each result helps. The PC needs [tizenforge](https://github.com/TizenForge/tizenforge#getting-started), and it must be in the same network as the TV. Use a build of tizenforge from 2026-12-25 or later. An older one makes wrappers that write no log to the USB drive, and its check fails on .NET 2.

1. Turn on [Developer Mode](https://github.com/TizenForge/tizenforge/blob/main/docs/setup.md#before-you-start) with the address of the PC, and restart the TV.
2. Run `tizenforge check` and save the text. It shows the Tizen version, and it shows if the TV starts a program of TizenForge.
3. Plug a USB drive into the TV. Make the folder `tizenforge-logs` in the top folder of the drive on the PC first.
4. Install the test build with `tizenforge install io.github.tizenforge.atl.tpk`. If the TV refuses the certificate, make your own certificate for this TV in the Certificate Manager of Tizen Studio, put its files in a folder, and set [`TV_SIGN_DIR`](https://github.com/TizenForge/tizenforge/blob/main/docs/run.md#certificates).
5. Install an app with `tizenforge install app.apk`. Use a wrapper from the same day as the test build. The first app can be NewPipe or SmartTube.
6. Start the app from the app list of the TV. Wait 60 s, also when the screen stays black.
7. Play a video in H.264 and then a video in HEVC or VP9. Check the picture and the sound. Pause, seek, and change the sound track.
8. Press Home, start the app again, and check that the video continues.
9. Turn off the app, plug the USB drive into the PC, and read `tizenforge-logs/<package>.log`.
10. Report the output of `tizenforge check`, the log and the result of each step. The log can have URLs and names of the network, so read it before you publish it.

The log and the check answer these questions:

| text | question |
| --- | --- |
| `app_main: Tizen <version>`, with the model, the memory and the free space | is the TV one of the unknown versions? |
| `media: prepared` and `media: started` | does the player get a decoder of the TV? |
| `media: the software decoders of ...` | does the private FFmpeg load? |
| `code copied` or `code mapped` in `tizenforge check` | does UEP refuse the files of an app? |
| no `<package>.log` on the drive | the loader did not start. Report the output of `tizenforge check` |

[Tizen before 6.5](limits.md#tizen-before-65) has the list of all points that only such a run can prove.

## Runs on the TV

No test of `tests/run` needs the TV. The tools in `devtools/tv` start an app on the TV to find a fault that the desktop build does not show. They need [tizenforge](https://github.com/TizenForge/tizenforge). `run.sh` takes `tizenforge` from `PATH`. When `PATH` has no `tizenforge`, it builds the field `tizenforge` of the [site](#site). The tizenforge must have the command `tizenforge log`.

### tizenforge and run.sh

tizenforge does the steps that are the same for each app. `run.sh` does only the steps that are specific to ATL development.

For an APK without a session, use tizenforge alone:

```sh
tizenforge run --root app.apk --build --atl path:<checkout of ATL> --seconds 20
```

`tizenforge run --root` builds the ATL runtime and the wrapper of `lib.wrapApk`, installs each when it changed, starts the app, waits, takes a screenshot, stops the app and prints `art.log`, the app log and `host.log`. The ID of this wrapper comes from the package name of the APK, so it does not replace the wrapper of the site. [Run and install apps](https://github.com/TizenForge/tizenforge/blob/main/docs/run.md) of tizenforge describes it.

`run.sh` uses these tizenforge commands:

| tizenforge command | what `run.sh` does with it |
|---|---|
| `tizenforge lock` | holds the TV for all steps on the TV |
| `tizenforge install` | installs the signed ATL package and the wrapper |
| `tizenforge push`, `tizenforge exec` | copies the session and the files to the data folder, and starts the app |
| `tizenforge log <package>` | reads `art.log` and the log of the host after the run |
| `tizenforge pull` | copies the captures and the profiles of ART |

These steps stay in `run.sh`, because `tizenforge run --root` cannot do them:

- It builds the wrapper with `lib.wrap`. The ID is the name of the `apk` field of the session, so the run replaces the wrapper of the site and keeps its app data. `DEBUG=1` and `PROFILE=<file>` change this build.
- It compares the `build-id` of the ATL package with the TV. `tizenforge install` signs the packages with the certificates in `TV_SIGN_DIR`.
- It copies `session.json`, the files and `app_files` to the data folder, and it deletes `reset`, between the install and the start.
- It records the uptime of the start in `launch.uptime` and waits until the app ends. The session sets the run time, and the host sends the keys of the session and writes the captures.
- It pulls the profiles, checks them for `profile`, compares the JUnit results and the probe results, and prints the start times.

To see the log while `run.sh` runs, run `tizenforge log <package ID> --follow` in another terminal. A follow takes the TV lock only for each read.

### Commands of run.sh

| command | what it does |
|---|---|
| `app <app> <out dir> [files]` | runs the APK `<app>` of the site with `devtools/tv/sessions/<app>.json`. `SESSION=<file>` runs another session |
| `apk <apk> <session.json> <out dir> [files]` | runs an APK. It builds the ATL package and the wrapper of the APK, installs each when it changed, pushes the session and the files to the data folder of the wrapper, starts the app and waits for its end. The run replaces a wrapper of the same name that the site installed, and it leaves the app data of the wrapper |
| `profile <app> <out dir> <profile dir>` | runs the debug wrapper of an app with its session and the profile options of ART, checks that the profile matches the APK and copies it to `<profile dir>/<app>.prof`. The profile of `framework.jar` stays in `<out dir>/framework.prof` |
| `junit <module> <out dir> [seconds]` | runs a JUnit module of `tests/junit` and compares the result with the emulator, see [JUnit modules on the TV](#junit-modules-on-the-tv) |
| `probe <out dir> [files]` | plays short clips on the TV, see [Probe of the player](#probe-of-the-player). |
| `times <out dir>` | prints the start times of a run. `app` and `apk` print them at the end |
| `emu <session.json> <apk or -> <out dir>` | drives the steps of a session in the Android TV emulator and saves a screen for each step with a capture name. `-` keeps the installed app |
| `compare <session.json> <tv dir> <emu dir> <out dir>` | puts the captures of a TV run and of `emu` side by side and prints the difference of each pair. `sessions/smarttube-compare.json` has capture names. Run it with `SESSION=` on the TV and with `emu` |

The out folder of a run has `art.log` (ART, the app and the backend), `host.log` (the host, `<package>.log` on the TV) and the pictures. `run.sh` reads both logs with `tizenforge log`. `MUTE=1` plays no sound, and a file `mute` in the data folder does the same. `DEBUG=1` runs the debug wrapper, without compiled code and with CheckJNI. `PROFILE=<file>` compiles the wrapper with `speed-profile` and this profile.

The ATL package has the file `build-id`. `run.sh` installs the package only when the TV has another `build-id`, so an install of the same build by another tool also counts. When the odex files of a wrapper are for another ATL package, `host.log` has the line "the odex files are for ATL package ...", see [Odex files and the compile on the TV](architecture.md#odex-files-and-the-compile-on-the-tv). An install of only the ATL package with a changed framework turns off the compiled code of all wrappers on the TV, so each cold start is 2 to 10 s slower. Install the wrappers of the same build again after such a test.

Only one job can use the TV at a time. After its builds, `run.sh` runs itself again under `tizenforge lock`, so no other process uses the TV between its steps. Each tizenforge command in the lock uses the lock of its parent. To hold the TV for a sequence of commands, run it with `tizenforge lock -- <command>`. A `run.sh` in that command then does its builds while it holds the TV.

Some sessions need a file or a state:

| session | needs |
|---|---|
| `jellyfin*` except `jellyfin-signin` | a run of `jellyfin-signin.json` with an empty data folder first. `jellyfin-signin` first deletes the saved server in `files/authentication_store.json`, and it waits 5 s after the password text before Return |
| `jellyfin`, `jellyfin-seek` | the argument `sessions/org.jellyfin.androidtv_preferences.xml` |
| `smarttube*` | a sign-in in the data folder of the SmartTube wrapper. An update of the wrapper keeps it |

### Site

`run.sh` needs no site. `run.sh app <app>` takes `<app>.apk` from the folder in `ATLTV_APKS`. The variable `ATLTV_<name>` gives the value or the secret `<name>` of a session. `tizenforge install` signs the wrappers with the certificates in `TV_SIGN_DIR`, or with the public development certificates without it.

A site flake can give the same values instead. Set `ATLTV_SITE` to the reference of that flake. Its output `lib.androidSite` has these fields:

| field | content |
|---|---|
| `tizenforge` | the `tizenforge` package that reaches the TV. `run.sh` uses it only when `PATH` has no `tizenforge` |
| `apks.<app>` | the APK of each app |
| `values.<name>` | the text for `${name}` in a session. The variable `ATLTV_<name>` replaces it |
| `secrets.file` | a SOPS file |
| `secrets.names.<name>` | the key of a secret in that file. The variable `ATLTV_<name>` replaces it |

The sessions use the values `proxy_host`, `proxy_port` and `jellyfin_server`, and the secrets `jellyfin_user` and `jellyfin_password`.

### Session file

`devtools/tv/session.py` makes the `session.json` of the host from a file in `devtools/tv/sessions/`. Paths are relative to the data folder. `run.sh` sets `${data}` to the data folder of the wrapper and `${app_dir}` to its `res/app` folder. The host adds the keys of this file to the `session.json` of the wrapper, and it deletes the file when it reads it, so the next start from the Apps row uses the session of the wrapper only.

| field | content |
|---|---|
| `apk` | the APK, default `app.apk` |
| `seconds` | the run time. 0 runs until the app ends. The default is the end of the steps and 3 s |
| `options` | the ART options, after the options of the wrapper. `-Datltv.*` options are for ATL |
| `start_ms` | the time of the first step |
| `steps` | `[key, wait ms]`, `[key, wait ms, capture name]` or `[key, wait ms, capture name or null, hold ms]`. The key is a name of `KEYS` in `session.py`, `"tv:<key>"` or `"emu:<key>"` for one device, `null` for no key, `{"text": "..."}` or `{"secret": "name"}`. `session.py` changes the steps to the key events of the host. A capture comes 300 ms before the next step. The hold time is 80 ms by default |
| `steps_from` | `"playback"` counts the times of `steps` from the start of the playback |
| `package` | the package of the APK, for `emu` |
| `touches` | `[ms, "tap", x, y]` events, or `"down"` and `"up"` |
| `dump` | the numbers of the frames to save as `frame-<number>.ppm`. Also, the file `dump` in the data folder saves the next frame as `frame.ppm`, and the host then deletes `dump` |
| `reset` | paths in `app-data` that `run.sh` deletes before the start |
| `app_files` | files that `run.sh` copies to `app-data` before the start |
| `profile` | a file in `app-data` for the profile of ART, which `run.sh` pulls after the run. It needs `-Xjitsaveprofilinginfo` |
| `framework_profile` | a file in `app-data` for the profile of `framework.jar`, which `run.sh` pulls after the run. The host then runs `framework.jar` without its odex file, because ART does not profile code that is compiled with `speed`. It needs `-Xjitsaveprofilinginfo` |
| `compile` | `false` runs an APK with stale odex files with the JIT only. The run then uses and changes no files that the TV compiled. `profile`, `framework_profile` and `class_path` also stop the compile on the TV |
| `odex_stamp` | `"none"` makes ART run the APK with the JIT, as for a wrapper that the TV installed |
| `class_path` | more JAR files for the framework, for example the test runner |
| `atl_dir`, `art_root`, `app_data`, `app_lib`, `framework`, `bionic_dirs` | other paths than the default layout |

These ART options change a run:

| option | effect |
|---|---|
| `-Datltv.activity=<class>` | starts this activity |
| `-Datltv.uri=<uri>` | gives the start intent this address |
| `-Datltv.intent=<text>` | starts the activity of this intent, a text of `Intent.toUri`, as another app does |
| `-Datltv.extras=<key>=<value>;…` | gives the start intent these extras |
| `-Datltv.capture=<ms>,…` | saves the screen at these times |
| `-Datltv.mute=true` | plays no sound |
| `-Datltv.ewk_hide=<function>,…` | hides WebView functions of the TV, to test the code for a Tizen version that does not have them. `network_service` sets the time limit of `shouldInterceptRequest` for the engines before Chromium 76 |
| `-Datltv.trace=<start ms>,<length ms>` | samples all Java threads every 1 ms into `trace.bin` of the data folder |
| `-Datltv.capture_from=playback` | counts the capture times from the start of the playback |
| `-Datltv.instrument=<class>` | starts this instrumentation, also as `<package>/<class>` |
| `-Datltv.native_log=<level>` | sets the level of the native log |
| `-Datltv.locale=<tag>` | sets the locale of the app |
| `-Datltv.webview_prewarm=true` | starts the web engine before the first `WebView` |
| `-Datltv.ewk_args=<switches>` | gives these Chromium switches to the web engine |
| `-Datltv.usb_root=<dir>` | moves the folder of the USB drives, for tests |

## Checks on the TV

These checks need a person in front of the TV: the player, the web engine, the keyboard and the sound of Tizen. No script repeats them on the TV.

### After each release

This check takes about two minutes.

1. Start SmartTube and play a video. The picture and the sound start together.
2. Press Right three times, then wait. The picture and the sound continue at the same place.
3. Press Home, then start SmartTube again. The sound stops at Home. The video page comes back.
4. Start Jellyfin. Its home screen shows the pictures.

If a step fails, run `devtools/tv/logs.py <out dir>` on the PC, see [Tools](#tools). `Fatal signal`, `FATAL EXCEPTION` and `media: player error` name most faults.

### After a change of one area

Do only the rows of the area that changed.

| area | check | result |
|---|---|---|
| player | change the quality of a SmartTube video from 1080p to 360p and back | the picture has no green blocks, and the playback continues within 2 s |
| player | pause a Jellyfin video before its first picture, seek and play | the picture starts at the new position |
| player | play a Jellyfin video at speed 1.5 | the voice stays with the lips |
| player | play a video at 50 fps with the TV output at 50 Hz | the log gives a refresh rate of 50 |
| sound | play an MP3 file in Jellyfin | the sound plays, and the log has no `media: player error` |
| sound | select a USB audio device in the TV settings | the sound moves to the device |
| keyboard | type in the search of SmartTube, then press Back | the Samsung keyboard opens and closes, and the app stays open |
| web engine | open the sign-in page of SmartTube, press Down, then Back | the page fills the screen and scrolls, and the app stays usable |
| window | leave a video for 5 minutes, then the browse screen for 3 minutes | the screen saver starts only on the browse screen |
| memory | press Home in SmartTube, wait 13 s and read `/proc/<PID>/gpu_memory` as root | the value is below 10 MB, and the thumbnails are there after the return |
| language | set the TV to German and start SmartTube | the texts, dates and numbers are German |
| installer | install, update and remove an app in F-Droid | the Home screen shows the app and then removes it, and the update keeps the data |
| launcher | restart the TV | the default Home app opens without a key |

### JUnit modules on the TV

`devtools/tv/run.sh junit <module> <out dir>` runs one JUnit module on the TV. Use it for `audio`, `media`, `codec`, `webview` and `webdata` after a change of their Tizen code, because the desktop build has no Tizen player and no web engine. These tests differ from the emulator on the S90C:

| module | test | reason |
|---|---|---|
| `audio` | `SoundPoolTest#testStreamIsFreeAtTheEndOfTheSound` | The sound player of Tizen has no rate. |
| `media` | `testVideoDecodersHaveNoPerformancePoints` | The hardware decoder reports its performance points. The software decoder of the emulator has none. |
| `media` | `testAudioFileHasNoVideoValues`, `testResourceAndProviderSources` | The metadata extractor of Tizen gives 1000 ms. Android adds the 23 ms of the AAC encoder delay. |
| `media` | `testOptionSelectsTheFrame` | The metadata extractor of Tizen gives the sync frame before the time, not the closest one. |
| `media` | `testVideoDecodersHaveSizeAndRateLimits` | The TV decodes HEVC with 3840x2160 at 120 fps. |
| `media` | `testVideoDecoderStopsWhenTheAppHoldsTheOutputs` | An output of the TV player holds no picture. The bytes in the player set the limit, and the clip is too small for it. |
| `codec` | `CodecListTest#testATvWithoutACodecKeepsTheOthers` | Only the desktop build can simulate a missing decoder. |
| `os` | does not run | The test app has a native library for x86 only. |

### Probe of the player

`devtools/tv/run.sh probe <out dir>` makes short clips of sound formats, HDR and 25 frames each second. It plays them on the TV and writes the results to `art.log`. Use it after a change of the player, the codecs or the FFmpeg headers. It passes with these results:

- Each `media.player` line has two tracks, a seek at 1000 to 1100 ms and the end of the clip. The clips have AAC, AAC 5.1, VP9 with AAC, DTS, TrueHD, FLAC, ALAC, Vorbis, Opus, AC-3 and E-AC-3 sound, and HEVC with AAC and E-AC-3. The `vp9-aac` clip ends after about 2000 ms.
- Each `media.codecs` line has all packets, all outputs and the end. The clips are AAC with 5.1 channels, VP9 1080p60 with AAC, DTS, TrueHD, HDR10 in VP9 and AV1, and the VP9 clip again with an HDR10+ message.
- Each `media.change` line has the change, all outputs and a sound that stops at about 4000 ms. The test changes the codec of the sound during the video, as ExoPlayer does.
- The `media.paused aac` line has the result of `media.player aac`. Its seek and its start come during a pause.
- Each `media.after` line and the `media.after_leave` line have the result of `media.player aac`. DTS and TrueHD sound goes to the TV as PCM with 5.1 channels. A player of such sound that closes before its start must not stop the next AAC video. `media.codecs` never starts the player, and `media.leave` closes it while it prepares.
- `display.pal_mode` is 50, and `display.pal_video` gives 100 outputs.
- `tts.init` is 0, and `tts.events` is `[start, done]`. The value -1 comes when the app `org.tizen.tts-engine-neural` is disabled on the TV.
- The log has `media: video colors` and no `media: no ... decoder`.
- `dmesg` on the TV shows `__dp_crtc_set_output_res framerate:5000` during the clip with 25 frames each second.

### Results of the player

On 2026-12-25 the S90C (Tizen 7.0) ran the probe and these apps with the GStreamer player of `tizenforge`. A script read the logs, and no person judged the picture and the sound. `checks` of `tizenforge` records the sound output of the TV, and it heard each format, also after a change of the codec, with the speed 2 and with half of the volume.

- All 13 `media.player` clips have two tracks, a seek at 1003 to 1020 ms and the end.
- All `media.codecs` lines have all packets, all outputs and the end, also HDR10 in VP9 and AV1, and HDR10+.
- All four `media.change` lines have the change, and the sound stops at 4160 to 4213 ms.

| App | Version | Stream | Result |
| --- | --- | --- | --- |
| SmartTube | 32.97 | VP9 3840x2160 at 60 fps, Opus | the start takes 0.36 s. A pause and four seeks work. The sound changes from Opus to E-AC-3, AAC 5.1, AC-3 and AAC 5.1, and a recording of the sound output has each part |
| TizenTube Cobalt | 2.0.3 | VP9 480p, AV1 720p | plays, also after a close and a new start of the player |
| VLC | 3.7.2 | H.264 | a pause, seeks and other speeds work |
| VLC | 3.7.1 | H.264 1920x1080 with 16 reference frames, two HLS streams | plays to the end, and a pause works. The start with an address as from another app works |
| OTT Navigator | 1.7.0.2.4 | an HLS channel of a playlist, H.264 1920x1080, AAC, subtitles | plays without a dropped frame |
| SuperTuxKart | 1.5 | OpenGL ES, OpenSL ES | the menu runs at 60 fps with sound |
| Jellyfin | 0.20.2 | H.264, AAC | a start in the middle, a pause and three seeks of 0.12 to 0.7 s work |
| NewPipe | 0.29.3 | H.264 1280x720 at 60 fps, AAC | a pause and three seeks work, 95 s without a stop |
| Kodi | 21.3 | H.264 1920x1080, AAC, a local file | two seeks work. An HLS stream plays with a pause and three seeks |
| Just Player | 0.217 | H.264 1920x1080 at 60 fps, AAC | plays without a dropped frame |
| Xtra | 2.61.1 | H.264 at 60 fps, a live Twitch stream | plays without a dropped frame |
| mpv | 2026-09-17 | H.264 1920x1080 at 30 fps | plays through OpenGL with the software decoder of the app |

SmartTube also went to Home for 20 s in a pause. The player closed in 97 ms, and after the return it continued 0.6 s behind the position of the pause.

Jellyfin also started a video while NewPipe played in the background. Jellyfin got the audio decoder and its sound had no gap. NewPipe paused, its player closed in 83 ms, and NewPipe then played the next video.

The probe also passed after a restart of the TV, with DTS and TrueHD in 5.1 channels. A sound test must run after a restart, because the sound driver keeps the state of an earlier player.

The same SmartTube video, VP9 3840x2160 at 60 fps, played with ESPlayer of the TV and with this player:

| | ESPlayer | GStreamer player |
| --- | --- | --- |
| Start | 278 ms | 249 to 325 ms |
| CPU of the app, 100 % is one core | 215 % | 190 to 219 % |
| CPU of the TV | 418 % | 371 to 396 % |
| Memory of the app (PSS) | 316 MB | 332 to 373 MB |
| Dropped frames | 0 | 0 |

## Tools

The Python tools read untrusted APKs, so run them with `python3 -I`. The scripts that make sources for the build are in `nix/tools`.

- `devtools/gap.py` lists what ATL lacks. `gap.py apk` lists the framework members that an APK uses. `gap.py members` lists the members of API level 31 that a set of APKs uses and ATL lacks, and the check `app-api` runs it. `gap.py newer` lists the members newer than level 31, and the check `api-level` runs it. `gap.py glibc` lists the glibc symbols that the TV does not have.
- `devtools/aosp-list.py` makes the list of the check `aosp-list`.
- `devtools/stubs.py <libtranslation_layer_main.so>` lists the silent JNI stubs of the backend, without the classes that `RegisterNatives` binds. Run it again after a change of the natives.
- `devtools/fdroid.py` prints the `lib.fdroid` arguments of an F-Droid app, see [Builds](architecture.md#builds).
- `devtools/framework-profile.sh` merges the framework profiles of `run.sh profile` into `nix/runtime/framework-profile.txt`.
- To get an ART method trace, add `-Xmethod-trace` and `-Xmethod-trace-file:${data}/trace.bin` to the `options` of a TV session, then pull the file with tizenforge. The desktop build writes no trace, because it calls `DestroyJavaVM` only with `DESTROY_LIMIT_MS`.
- `art.log` shows why an app does not react. `AtlWatchdog: main thread busy for 200 ms` has the Java stack of the main thread at that time, and the same work gives more stacks after 400 ms, 800 ms and so on. `main thread: busy for N ms` gives the full time at the end. `slow frame` gives the parts of one frame. `lifecycle: raise the window` and `wayland: resume` in the log of the app ID give the time of a switch.
- `devtools/tv/logs.py <out dir>` copies the logs of all Android apps and the crash reports from the TV. It prints the events of all apps in one list with their local time, then the number of faults of each app. Use it after normal use of the TV, when a person reports a fault. No test session is necessary. `--since 20:30` and `--app smarttube` limit the list. The script changes no app data.
- The log of the app ID, `art.log` and their five earlier files `.1` to `.5` stay in the data folder of each app. A start and a file of 4 MiB begin a new file. With less than 200 MiB of free space, a file of 1 MiB begins a new file and only `.1` and `.2` stay. `aul: request` gives the kind of each request, and the app and the process ID of its sender. The TV does not give them for each request, and the log then has `unknown`. `input: key` gives each key of the remote. For a digit, a letter or a sign, the log has only `input: a text key`, so it has no typed text and no PIN.
- To get the stacks of all threads in the log, send `SIGQUIT` to the process of the app on the desktop. On the TV, .NET takes this signal.

## Rules for a change

1. Read the Android 12 source of the class first. `nix build .#aosp` gives the sources. Do not write the behaviour from memory.
2. Record the emulator result, then make the change and run its check with `tests/run <module>`.
3. Commit the change and its test together.
4. Run `tests/run` before a push to `tizen`.
5. If the desktop build cannot show the behaviour, add a row to [Checks on the TV](#checks-on-the-tv). Put open work in [todo.md](todo.md).
