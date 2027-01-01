# Architecture

## Target

- The fork follows Android 12, tag `android-12.0.0_r34`. Newer releases are a reference only.
- The Java framework is the Android 12 file for each class, with a written reason for each class that differs, see [Framework](#framework).
- The backend is the C++ code of Android 12 where the TV can run it. The own code has one file for each Java class, with the AOSP name.
- The tests are the CTS modules of Android 12 and the JUnit modules of this repository, see [testing.md](testing.md).
- No name starts with "Android", because the brand rules of Google allow "for Android" but not such a name.

## Layout

| folder | content |
|---|---|
| `src/aosp.txt`, `src/aosp-exceptions.txt` | the lists of the Android 12 files |
| `src/java` | the Java classes of ATL |
| `src/backend` | the backend in C++, in one folder for each area of Android |
| `src/host` | the host library `libatl_host.so`, the Rust crate `atl-host`, that each wrapper loads and the backend links |
| `nix` | the builds |
| `tests` | the checks, which `tests/run` runs, with one folder for each kind |
| `devtools` | the tools for analysis and for runs on the TV |
| `docs` | the documents |

## How it works

![The parts of ATL on the TV](architecture-stack.svg)

[architecture.svg](architecture.svg) compares this design with full Android on Linux and with the original ATL.

The app runs in the signed .NET process of a Tizen package. The .NET entry of `tizenforge/loader` loads the host library and calls `tizenforge_app_main`. The TV does not run unsigned ELF programs, and its `ld.so` does not load them. So the loader of `tizenforge/loader` loads ART, ATL, the backend and the native libraries of the app. It maps their code and constants from the files, so the apps share the memory of the common libraries. It finds symbols with the GNU hash. All TV code uses the softfp ABI of `armv7l-unknown-linux-gnueabi`, so a float argument between the parts needs no special handling.

- `src/host` is the host library `libatl_host.so`, the Rust crate `atl-host`. Its module `app` starts the app, and its other modules link the backend to the TV. In `app`:
  - `atl.rs` gives the backend its window, its EGL surface, the remote keys and the replayed input.
  - `keyboard.rs` connects the text input of the TV. It gives the keyboard the content type, the Return key label from the editor action, and the text around the cursor for the prediction. `AtlHostKeyboard` sends up to 256 characters on each side of the cursor. A password field gives no text.
  - `art.rs` starts ART, and `loader.rs` adds the search folders of the ELF loader of `loader` and loads the libraries.
  - `frames.rs` counts the frames, `devices.rs` finds the input devices, and `screen.rs` holds off the screen saver.
- The Rust crate of the repository [apk-wrapper](https://github.com/TizenForge/apk-wrapper) makes the wrapper of an APK on the TV, with the same files as `nix/tv/wrap.nix`. The flake input `apk-wrapper` gives its tools to `lib.wrap` and to the desktop build. The wrapper of the crate has no odex files. Its `shared/res/app/apk.json` has the version code and the signers for the rules of the next update, and the documentation of `Installed` describes the format. The manifest metadata `http://tizenforge.github.io/metadata/apk.package` has the package name of the APK.
- The Java framework runs in ART in the same process, see [Framework](#framework).
- `src/backend` is the C++ backend `libtranslation_layer_main.so`. It has the changes to the C++ code of Android 12 (hwui, minikin, the input library and the JNI code) and the own code for the window, the player and the WebView. Its folders follow the areas of Android. The top level has the startup, the frame loop and `host.h`, the link between the host and the backend.
- The backend links the host library by its soname. The ELF loader of `loader` finds the host that it loaded already, so the backend calls the Rust functions of `host.h` directly. The backend gives the functions that Rust calls in `struct atltv_backend` when it is loaded. The desktop build has `desktop.c` as the host and an x86 build of the library without `app`.

The C++ code loads no Tizen C API, vconf or PulseAudio itself. It loads only EGL, FFmpeg and the bionic linker, and it calls the host through the C functions of `src/backend/host.h`. The host links these Android parts to the TV:

| Android part | TV part |
|---|---|
| the codecs of `MediaCodec` and `AMediaCodec`, the audio clock of `AudioTrack` | `EsPlayer` of `tizenforge`, a GStreamer pipeline with the decoders of the TV |
| the PCM output of `AudioTrack` and OpenSL ES | `AudioPlayback` of `tizenforge` |
| `MediaMetadataRetriever` | `MetadataExtractor` of `tizenforge` |
| `WebView` | the Chromium engine of the TV (EWK) through `tizenforge-webview`, on its own EFL thread. The cookies stay in `app_webview/Cookies` in the data folder of the app |
| `SoundPool` | `SoundPool` of `tizenforge` |
| `AudioManager.playSoundEffect` | the menu sounds of `libfeedback.so.0`. They follow the Sound Feedback setting of the TV |
| `NsdManager` | the mDNS daemon of the TV through `libdns_sd.so` |
| `TextToSpeech`, `SpeechRecognizer` | `TtsClient` and `SttClient` of `tizenforge`. Their events come on the main loop of the host and reach Java through `speech_event` of `struct atltv_backend` |
| the display, the locale, `MediaCodecList` | the panel, the menu language and the video decoders of the TV |
| `Build`, `PackageManager.hasSystemFeature`, the OpenGL ES version of `ActivityManager` | the Tizen system information (`atltv_system_info`) |
| the signer of a Tizen package in `PackageManager` | the first `X509Certificate` of `author-signature.xml` of the package (`atltv_app_signer`) |
| `Process.killProcess` of the own process by a component of another process, as ProcessPhoenix does it | an alarm of the app manager (`atltv_restart`), because its automatic restart refuses an app without a platform privilege. All components run in one process, so the app ends and the app manager starts it again with the intent of the last activity |

On the S90C the default PulseAudio sink runs at 44100 Hz, and `AudioManager` gives this rate as the output rate. The desktop build uses a fake player that only counts the frames.

`AudioManager.getDevices` reads the device list of the Tizen sound manager through `multimedia::AudioManager` of the platform. `registerAudioDeviceCallback` reports the added and removed devices when the sound manager reports a connection change (`AudioManager::watch_devices`). The first output is the device of the Samsung Sound Output setting. ATL reads its `SOUND_TV_OUTPUT_*` route from the vconf key `file/private/sound/feature/SpeakerSelection`, which `sound_manager_get_speaker_selection` of `libcapi-media-sound-manager-tv.so` also reads. The public `sound_manager_get_current_media_playback_device_type` gives the TV speaker while the setting selects USB, so ATL uses it only when the key is not readable. On the S90C an app reads the key. With USB selected, the first output is `TYPE_USB_DEVICE` while idle and during playback. ATL watches the key with `Vconf::watch`. A change of the setting calls `onRoutingChanged` of the playing tracks with routing listeners, and the next device list has the new order.

The main loop of a hidden app sleeps for up to 10 s, and each event of the TV, the remote or a thread wakes it at once. The system fonts load on a second thread from `register_natives`, and GStreamer starts after the first app frame.

The host reads its start values from `res/app/session.json` of the wrapper and adds the keys of `session.json` in the data folder. It deletes the file in the data folder when it reads it, so a test run changes one start only. [Session file](testing.md#session-file) lists the fields.

## Framework

### Sources

The Java framework has two parts, and `nix/runtime/framework.nix` compiles them together.

- `src/aosp.txt` names the files that come from Android 12 (`android-12.0.0_r34`). `nix/deps/aosp-java.nix` takes them from the Android repositories. It also generates the AIDL interfaces, the constants of the proto files, the R classes and `framework-res.apk`. The repository has no copy of these files.
- `src/java` has the classes of ATL. They replace the parts of Android that need the system process, or that the TV does in another way.

To take one more file of Android, add its name to `src/aosp.txt` and delete the ATL class with the same name. To change a file of Android, copy it to `src/java`, delete its line in `src/aosp.txt` and add a line to `src/aosp-exceptions.txt`.

The Java tree and the backend tree follow the packages of Android. `AGENTS.md` has the rules for the place of a new class.

### Exceptions

Each class of `android.util`, `android.text`, `android.graphics`, `android.view` and `android.widget` is the Android 12 file, or it has a line in `src/aosp-exceptions.txt`. `changed` means that `src/java` has another version. `absent` means that ATL does not have the class. The check `aosp-list` fails for a class without a line and for a line without a use.

`PdfRenderer`, `PdfEditor` and `PdfDocument` are the Android files, but the runtime has no PDF library. They throw an exception when an app opens or creates a document.

### Classes of ATL in other packages

| classes | reason |
|---|---|
| `Activity`, `ActivityThread`, `Instrumentation`, `Service` | one process runs the app without an activity manager |
| `ContextImpl`, `PackageManager`, `PackageParser`, `Settings` | the app folder, one package and fixed settings replace the system services |
| `Binder`, `ServiceManager` | all binder calls stay in the process |
| `DisplayManager`, `InputManager`, `AudioManager` | small services in the process give the state of the TV |
| `MediaPlayer`, `MediaCodec`, `MediaExtractor`, `AudioTrack` | the player and the audio output of the TV |
| the natives of `MediaDrm` and `MediaCrypto` | the DRM service of TizenForge System (Root), see [drm.md](drm.md) |
| `WebView`, `WebViewFactory`, `AtlWebSettings`, `AtlCookieManager`, `AtlWebHistory` | the Chromium engine of the TV |
| `GLSurfaceView`, `ImageReader` | the app draws into the one window of the TV |
| `ImageWriter` | it is absent on purpose, and each call gives an exception |
| `Process`, `SystemClock`, `SystemProperties` | the TV process has no Android runtime services |
| `LauncherApps`, `RoleManager`, `AtlTizenApps` | a launcher sees the installed Tizen apps as Android apps and can become the Home app |
| `AtlServiceAccess`, `AtlAccessibilityServiceConnection`, `AtlNotificationListeners` | the app's own accessibility service and notification listener run in its process |
| `AtlPower`, `AtlPowerDialog` | the host turns off the TV, starts it again and gives the state of the screen |
| `AnimationHandler` | the endless animators pause 1 s after the window hides, as in Android 13 |
| `AtlWindowManagerService` | the animations of `overridePendingTransition` move the window layers. Without them, an activity change has no animation |
| `AtlTime` | `ACTION_TIME_TICK` each minute and `ACTION_TIME_CHANGED` when the TV sets its clock, from a kernel timer |
| `AtlTvInputManagerService`, `TvInputService` | the HDMI ports and the tuner of the TV are the TV inputs, and the TV viewer shows them |
| `DreamService` | the TV shows its own screen saver, so ATL has no dream manager |

The services of the window, the input method and the accessibility are classes that extend the `Default` class of the AIDL interface. An unknown call thus gives the default value and does not stop the app.

A launcher is an app with an activity for `CATEGORY_HOME`. `AtlTizenApps` gives it the Tizen apps that the host lists (`atltv_installed_apps` in `host.h`), with the package name of the Tizen app ID. A wrapper of ATL has its real Android package instead, with the name, the version, the icons and the signature of its APK in `shared/res/app`. The code of that APK does not run in the launcher. `AtlTizenApps` also gives the entries that change the Home app. The host asks the System service `io.github.tizenforge.system` for that change, so ATL needs a System package with the prefix `io.github.tizenforge`.

`AtlTvInputManagerService` gives the tuner and the HDMI ports to `TvInputManager`, with the device names of the source list. A tune of a `TvView`, or a `VIEW` intent for the channel of an input, selects the input in the TV viewer, which then covers the app. The TV does not give the picture of an input to another app, so a `TvView` stays empty. A port without a device cannot be selected.

Android tells an accessibility service when another window covers the launcher. Samsung apps do not run in ATL, so `AtlTvInputManagerService` sends this event for a selected input when the window of the app hides. The return to the app gives the service a Home key, because the user pressed a key of the TV. When the device of the shown input goes away, the launcher comes to the front without this key. An input app of Android closes in this case too.

`AtlPower` connects `PowerManager` to the host (`atltv_power`, `atltv_watch_display` and `atltv_user_activity` in `host.h`). `GLOBAL_ACTION_POWER_DIALOG` of an accessibility service opens `AtlPowerDialog`, a bar of the class `AtlBar` over the app, and `GLOBAL_ACTION_LOCK_SCREEN` turns off the screen. `isInteractive` follows the panel, and the app gets `ACTION_SCREEN_OFF` and `ACTION_SCREEN_ON`. The TV can end the app in standby. In this case the next start sends `ACTION_SCREEN_ON` after the first activity shows.

An accessibility service or a notification listener works only for the app that has it. The TV has no Android settings, so `AtlServiceAccess` shows the page where the user enables the service. The choice is in `Settings.Secure`, as on Android. A service sees the windows, keys and notifications of its own app, because each app is a separate Tizen process.

The input method is `AtlHostKeyboard`, an `InputMethodService` in the process of the app with no window of its own. It shows the Samsung keyboard of the TV through `wl_text_input` of the host (`atltv_set_keyboard` in `host.h`), and sends the text of the keyboard to the `InputConnection` of the field. The host gives the top of the keyboard panel, and `AtlWindowManagerService` makes it the IME insets of the app windows. A host without the keyboard functions gets LeanbackIME from `leanback-ime.apk`. Only the desktop build has `leanback-ime.apk`, because the TV host always gives the keyboard functions.

The screen saver is the screen saver of the TV. The TV has no setting that selects the dream of an app, so nothing starts a `DreamService`, as on Android when the user did not select it. An app that starts the activity `Somnambulator` of Android, as launchers do for the ambient mode, gets the screen saver of the TV at once. While the app holds `FLAG_KEEP_SCREEN_ON`, the host keeps the TV screen saver off with `tizenforge_window::screensaver::Hold`. A screen saver in the app, such as the one of Jellyfin, is a view of the app and works as on Android. It shows only when its timeout is shorter than the timeout of the TV screen saver.

### Native code

`nix/runtime/hwui.nix` builds hwui and minikin of Android 12, and `nix/runtime/skia.nix` builds its Skia. `nix/runtime/backend.nix` builds the JNI code, the input library, the looper and the resource library of Android with `core.patch` and the own code. `nix/tools/jnistubs.py` writes a weak stub for each native method without code. A stub writes its name to the log one time and gives 0, false or null. Where a missing native gives `UnsatisfiedLinkError`, a stub thus writes a log line. The backend has 304 real JNI functions. [Silent JNI stubs](todo.md#framework) lists the stubs that remain.

## Builds

`nix build .#<package>` builds each part:

| package | content |
|---|---|
| `default` | the Tizen package `io.github.tizenforge.atl`: the host library, ART, the framework, the backend, the fonts and the compiled boot image in `shared/res`. The unsigned TPK is `io.github.tizenforge.atl.tpk` in the output, and the attribute `buildId` is the content of `shared/res/build-id` |
| `debug` | the ATL package with a debug build of the host, and with the symbols of the native libraries and of the compiled Java code |
| `art`, `framework`, `backend` | one part of the runtime |
| `desktop` | the runtime for x86 and the parts of the desktop build |
| `cts` | the APKs of the Android 12 CTS |
| `emulator` | the Android TV emulator, `atltv-emu` |
| `aosp` | the Android 12 sources that the builds use |
| `profman` | the ART profile tool for `devtools/framework-profile.sh` |

`nix build .#debug` is a fast build, because it builds the host with the dev profile of cargo. The apps `nix run .#pack` and `nix run .#sign` come from the `nativeApp` of loader. `pack` packs the host of the dev shell into the ATL package, and `sign` signs a package.

`nix/default.nix` makes `lib.nix`, the set of all builds. Its files are in groups: `deps` (Android sources, SDK, compilers and libraries), `runtime` (framework, backend, ART files), `desktop`, `tv` (wrappers, emulator) and `tools` (the build scripts). `lib.nix` also has the builds with arguments for other flakes. `lib.nix.runtime { data = …; }` makes a runtime for a folder on the TV. The compiled files hold their absolute path on the TV, so each folder needs its own build.

Each script in `nix/tools` makes a build input that no package of nixpkgs or AOSP gives. A check on 2026-12-15 found all of them necessary. For example, one SmartTube run called four of the JNI stubs of `jnistubs.py`, such as `SurfaceControl.nativeSetTransformHint`. On the same day, each tool of `devtools` had a user: an agent command or a check.

`lib.wrap { name, package, apk, icon ? null, options ? [ ], version ? "1.0.0", privileges ? [ ], metadata ? { }, profile ? null, strictProfile ? false }` makes the wrapper of one APK. `package` is the Android package name, and the build fails when the APK has another name. The Tizen package ID is `package`, see [Wrap an APK](#wrap-an-apk). `lib.wrap` ignores an `id` argument. `icon` is the path of the icon in the APK. With `iconFromApk` and without `icon`, the wrapper has the icon that `apk-wrapper` reads from the APK. A launcher adds the Tizen privileges and the metadata that it needs in `privileges` and `metadata`. `profile` is an ART profile of the app. With `strictProfile`, a profile of another APK version fails the build. The attribute `debug` of a wrapper has no odex files and runs with CheckJNI, and `checks` adds a build with the `verify` filter. `lib.wrap` writes `package` into the same manifest metadata as `apk-wrapper`, so the System service and ATL know the Android name of each wrapper. The System service refuses an APK with the package name of another wrapper.

The build repacks the APK without `lib/` and with the dex files stored, so dex2oat writes no dex copy into the vdex file. All stored files are aligned to 4 bytes, as `zipalign` does, because an app can map them. For example, ICU refuses `icudtl.dat` at an odd address. The release wrapper compiles with `speed`, or with `speed-profile` when the app has a `profile`. ATL keeps no profiles of apps. A user makes a profile with `run.sh profile`, see [Commands of run.sh](testing.md#commands-of-runsh), and gives it to `lib.wrap`. A site flake can build with `strictProfile`.

`lib.fdroid { file, sha256, repo ? "https://f-droid.org/repo" }` fetches an F-Droid APK for the `apk` argument of `lib.wrap`. `python3 -I devtools/fdroid.py <package id>...` prints the arguments for the newest version that ATL can run: a `minSdkVersion` of 31 or less, and no native code or `armeabi-v7a`. The script checks the JAR signature of `entry.jar` with `openssl`, and the signing certificate against a pinned SHA-256. `--fingerprint` gives the SHA-256 for a repository other than f-droid.org. The script then checks the index against `entry.json`. The SHA-256 then pins the APK.

### Wrap an APK

`lib.wrapApk { apk, name ? null, package ? null, icon ? null, options ? [ ], ... }` makes the wrapper of an APK file for a caller that has only that file. tizenforge uses it. It returns the same derivation as `lib.wrap`, and it gives the other attributes of `lib.wrap`, for example `version` or `privileges`, to `lib.wrap` unchanged.

- Without `package` or `name`, a build runs `aapt2 dump badging` on the APK, and the evaluation imports the result (import from derivation). `package` is then the Android package name, and `name` is the app label. An APK without a label gets its package name.
- The Tizen package ID is the Android package name, for example `org.smarttube.stable`. `lib.wrap`, tizenforge and the System service give the same ID, so an update from any route replaces the installed wrapper. Tizen accepts a package ID of at most 127 characters, so a longer Android name fails. The check `wrapper-compare` builds one wrapper with `lib.wrap` and one with `apk-wrapper`, and compares them.
- `options` comes after the default ART options of an app without its own options: `-Xusejit:true`, `-Xnoimage-dex2oat`, `-Xmx256m` and `-Xuse-stderr-logger`. A later `-Xmx` sets another heap limit.
- Without `icon`, the wrapper has the icon that the System service takes from the APK. This is the TV banner (`android:banner`) of the application, or else the banner of the first activity for the Leanback launcher, or else the banner of the first activity with one. Without a banner, it is the icon. Of each image, it takes the PNG or WebP file with the highest density. The tool `apk-icon` of `apk-wrapper` reads it, and the evaluation imports the result. An APK with only XML images gives a wrapper without an icon. When the icon is the banner, the wrapper also has the app icon as `shared/res/<package ID>-icon.png` beside the banner file `shared/res/<package ID>.png`. A launcher can show either of them.

The output has the unsigned TPK `<package ID>.tpk`, for example `org.smarttube.stable.tpk`, and the attribute `packageId` gives that Tizen package ID. tizenforge signs the TPK when it installs it. tizenforge builds a wrapper with this command:

```sh
nix build --no-link --print-out-paths --impure \
  --expr '(builtins.getFlake "<ref>").lib.wrapApk { apk = /abs/path/app.apk; }'
```

`<ref>` is a flake reference, for example `path:/abs/path/android-translation-layer` or `git+file:///abs/path/android-translation-layer`. `getFlake` needs `--impure` for a `path:` reference and for the APK path. The ATL package comes from `nix build --no-link --print-out-paths <ref>#default`, and `nix eval --raw <ref>#default.buildId` gives its build-id without a build.

### Content of the ATL package

These parts of the build keep the ATL package small. [Package size and install time](performance.md#package-size-and-install-time) has the effect of each part.

- `nix/runtime/icudata.nix` keeps the ICU data for ART and the backend only: the root, English and the languages of `/usr/share/locale` on the TV. It removes the unit, transliterator and rule-based number format data, because no native user imports them. The Java classes `android.icu` have their own ICU4J 68 data in `core-libart`.
- `aapt2 optimize` keeps only the drawables of `xhdpi`, the density of the runtime (320 dpi), in `framework-res.apk`. `resources.arsc` holds 16.0 MB of the rest.
- The fonts are `SamsungColorEmoji` and the `SamsungOneUI` fonts of `/usr/share/fonts` for emoji, CJK and 21 scripts, with a regular and a bold weight. A comparison of the character maps showed that the TV fonts lack only some Roboto punctuation, Arabic presentation forms, and rare Bengali, Sinhala and Telugu signs. The emoji font has all code points of Noto Color Emoji outside the private use area. An older TV has other weights and other names of these fonts. `AtlDeviceFonts` then takes the nearest weight of the same family, and `BreezeColorEmoji` for emoji.
- `nix/tools/repack-apk.py` stores the dex files of `framework.jar` and the boot JARs aligned to 4 bytes, as the wrappers do. dex2oat then maps them and writes no copy into the vdex files.
- TLS goes through the Conscrypt of Android 12 (`conscrypt` in the boot class path and `libjavacrypto.so`). `NativeAesCbc` of BouncyCastle also uses its BoringSSL for AES-CBC runs of four blocks or more. `libopenjdk.so` links `libcrypto.so.3` but uses none of its symbols, so the build removes that dependency. `dex2oat` takes its SHA1 from the static BoringSSL of Conscrypt, because the `libcrypto.so.3` of OpenSSL takes 5.5 MB. BouncyCastle stays, because it is the provider of the Java security algorithms.
- The backend has each function and each constant in its own section, and `nix/runtime/backend.map` hides its C++ symbols, so the linker removes the code without a user. A function that another library finds by its name must be `extern "C"`.
- The release package has no symbols and no debug data. `dex2oat` writes DWARF data by default, which takes about half of each oat file, so the build and the TV use `--no-generate-debug-info --strip`. `llvm-strip` removes the symbols of the native libraries and does not move the code. To decode a native crash of a release, use the libraries of `.#debug` at the same commit. `libatl_host.so` is different there, because it is a debug build.
- The fonts have no `DroidSans.ttf` and no `DroidSans-Bold.ttf`. Android has links to Roboto with these names, but a TPK stores each link as a full copy. The backend maps the two paths in `/system/fonts` to `Roboto-Regular.ttf`.
- The desktop puts `framework.jar` in the boot class path with `-Xbootclasspath/a`, as Android does. The TV has it only in `java.class.path`, because ART uses no odex file for a JAR behind the boot image.
- The build compiles `framework.odex` with `speed-profile` and `nix/runtime/framework-profile.txt`, as Android does for its boot image. The profile merges the framework profiles of SmartTube and Jellyfin from `run.sh profile` and `devtools/framework-profile.sh`. It has 2536 classes and 10740 lines.

## Packages on the TV

Each APK is a Tizen package of its own, and all of them use one shared ATL package. Each wrapper is a normal Tizen app, so the Home screen of Samsung also shows it in the Apps row.

- `io.github.tizenforge.atl` is a package without a visible app. Its `shared/res` holds ART, bionic-translation, the framework, the backend and `libatl_host.so`, with the boot image and the framework odex files compiled for `/opt/usr/apps/io.github.tizenforge.atl/shared/res`. The installer writes `shared/res`, and a TPK cannot contain `shared/trusted`, so `shared/res` is the place. The files have no secret, so the read access of all apps is not a problem.
- A package with the Android package name as its ID, for example `org.smarttube.stable`, is the wrapper of one APK. It has `TizenForge.Loader.dll` and `libtfloader.so` in `bin`, its native libraries and a `session.json` in `res/app`, and the APK with its odex files in `shared/res/app`. Other apps can read `shared/res`, so a launcher shows the name, the icon and the version of the APK. The name and the icon come from the APK. The app data goes to the data folder of the wrapper.
- The manifest of a wrapper sets the app metadata `tizenforge.loader.library` to `/opt/usr/apps/io.github.tizenforge.atl/shared/res/libatl_host.so`. The odex files are compiled for the path of the APK in `shared/res/app` and for the boot image of the ATL package.
- `session.json` gives `apk` and `app_lib` relative to `res/app`, so the paths do not depend on the install folder. The SmartTube wrapper ran with these relative paths on the TV on 2026-12-15. `art_root` and `atl_dir` are absolute paths in the ATL package.
- The ATL package has its own `libtfloader.so` next to `libatl_host.so`. `TizenForge.Loader.dll` of a wrapper starts that loader, so the loader and the host come from one build. The copy in `bin` of the wrapper is only for a host without a loader next to it. If the ATL package is missing, `TizenForge.Loader.dll` writes `host: /opt/usr/apps/io.github.tizenforge.atl/shared/res/libatl_host.so is missing` to `host.log` and exits with status 1.

Every app has `rx` on `User::Home`, the label of `shared/res` of each package. Packages with the same author signature have `rwx` on `User::Author::<hash>`, the label of `shared/trusted`. The private `bin` and `res` (`::RO`) are closed to other packages. The installer sets `rw-r--r--` on files in `shared/res` and keeps `rwx` in `bin`. A map with exec rights needs no exec bit, but `execve` does, so a process cannot run `dex2oat` from `shared/res`.

### Home app

An Android launcher can be the Home app. A Tizen app without an icon gets a banner with its name. An install or a removal on the TV gives the package broadcasts and the `LauncherApps` callbacks. `AtlHomeAccess` answers `ACTION_HOME_SETTINGS`. It opens the app "TizenForge" of the System package, where the user selects the Home app. When the TV does not have this app, `AtlHomeAccess` shows its own list with this launcher and Samsung Home. It also answers the request for the role `HOME`, but without a page. For the list and the role, it selects this launcher or Samsung Home through the System service of `tizenforge/system`, which asks the user on the TV first. The entry "Samsung Home" only opens Samsung Home, and the selected Home app does not change. A launcher that is not the Home app also gets an entry with its name and "Home". A start of this entry selects the launcher. The entry has the ID `io.github.tizenforge.atl.home`, because it goes away after the change and the launcher gets a removal broadcast for it. If the launcher ends three times within five minutes, the System service selects Samsung Home. [projectivy.md](projectivy.md) has the results for Projectivy Launcher.

### Installs from an app

An Android app can install APKs on the TV, also an app with split APKs. `AtlPackageInstallerService` holds the sessions of `PackageInstaller` in the data folder of the app. `src/host/src/installer.rs` gives the base APK, the splits and their hashes to the System service. The service asks the user, applies the install rules of Android, makes the wrapper with `apk-wrapper`, signs it and installs it. With the root helpers, only root can read your own signing keys. Without them, System signs with the public development keys. It accepts only the callers that the site names in `installers`, and an app that updates itself. The app gets the result through the status intent of `PackageInstaller`. The wrapper has each split as `split_<name>.apk` next to the base APK. The host puts the splits behind the base APK in `atl.app.class.path`, and `AtlLoadedApp` adds their resources and components.

### TV database

All Android apps on the TV use one TV database, so an Android launcher shows the preview channels and the Watch Next programs of the other apps. The database is in `shared/trusted/tv` of the ATL package, which each package of the same author can write. Each process has its own `TvProvider`. `AtlTvSharing` writes a file for each app in the folder `changes`, and the other processes watch this folder to send the change notifications. An app sees the rows of another app only with the rights that Android demands, and it can change only its own rows. The removal of an app deletes its rows. A desktop run keeps the database in the app data.

### Other apps of the TV

ATL runs one Android app in each process. It is not an Android system that connects several apps. Each Android app is a Tizen app of its own, so Tizen owns the start, the window and the end of each app. ATL adds only what an app needs to show and open the other apps of the TV. Do not add a general way to call another app, such as Binder between processes, for an app that does not need it.

Binder, services, content providers, broadcasts and the rights to documents work inside one app without a limit. These parts reach other apps:

- `AtlTizenApps` gives the apps of the TV as Android packages. A launcher sees all of them. Another app sees the Android apps that its `<queries>` name, as on Android 11 and later. An app that targets an API level below 30 sees all Android apps.
- A launch intent starts the Tizen app through `AppControl`.
- `AtlTizenApps.start` opens one activity of an Android app. It writes the intent as one text with `Intent.toUri` and sends it as the extra `atltv_intent` of an `AppControl`. The text has the action, the URI, the MIME type, the categories, the flags and the simple extras: a text, a number, a character or a boolean. A Jellyfin card in a launcher needs this, because it names the film in the extra `ItemId`.
- All apps open one [TV database](#tv-database) for the channels and the Watch Next programs.
- `PackageInstaller` asks the System service of `tizenforge/system` to install an app, see [Installs from an app](#installs-from-an-app).

The other app gets the text of the intent in two ways. At a cold start, `first_events` in `src/host/src/app/atl.rs` reads it before ART starts, and the activity of the intent takes the place of the main activity. In a running app, `Activity.onIntentReceived` starts the activity. The receiver does not know which app sent the intent, so it starts only an exported activity that asks for no permission. A text without an activity, for example a web link, opens the activity whose intent filter matches.

A request that another app cannot receive fails as on Android when no app takes the intent:

- An intent with a `content` URI, a `ClipData` or another type of extra gives `ActivityNotFoundException`. Only the URIs of the TV database go to another app.
- A service of another app does not start, and `bindService` gives false. `queryIntentServices` still lists it, because a launcher shows the installed plugins.
- A provider of another app is not there, and a broadcast stays in the app that sends it.
- `startActivityForResult` for another app gives `RESULT_CANCELED` at once.

A launcher reads all apps on a thread beside its start. Another app reads the list when it first asks for an app. ATL makes the package of a native Tizen app at its first use, and it draws the banner when the app shows it.

## Odex files and the compile on the TV

The TV compiles with a profile (`speed-profile`) and without one with `verify`. `speed` costs about 36 s and 92 MB of disk for each app, which is more than the JIT costs. The filter `verify` needs no profile, writes verified classes into the odex file and is much cheaper. [Odex files against the JIT](performance.md#odex-files-against-the-jit) has the measurements.

The odex files of a wrapper are good only for the ATL package that they were compiled with. The ATL package has `atl/odex-stamp`, and the session of each wrapper has `odex_stamp`: a hash of the boot image and `framework.jar`. When they differ, the host logs "the odex files are for ATL package ..." and the TV compiles the APK itself, as `src/host/src/odex.rs` describes. A wrapper that the TV installed has the stamp `none`, so it always takes this path.

- ART runs the APK with the JIT through a link in `app-data/no-odex`, and its profile saver writes `app-data/odex/<apk>.prof`. `<apk>` is a hash of the ZIP directories of the APK and of its splits with dex files, so a changed APK or split starts with an empty profile. A wrapper with a `profile` has it as `res/app/build.prof`, and the host takes it as the first profile.
- At the start, the host starts a shell that waits for the end of the app, also after a crash. The shell waits 5 s more, so Home and the next app start first. It then runs `dex2oat` of the ATL package with `speed-profile`, `SCHED_IDLE` and the idle class of the disk. `art/dex2oat-options` has the options of the build.
- After the first exit of an app without a published folder, a shell that finds no profile or one below 2 KB replaces `--compiler-filter=speed-profile` by `--compiler-filter=verify` and gives no `--profile-file`, because dex2oat fails to load an empty profile. The odex file of that compile holds the verified classes and `sizes` records a profile size of 0, so the next compile needs 2 KB again. A run with a profile of 2 KB then compiles again with `speed-profile`. A verify compile is not repeated while the profile stays below 2 KB.
- Each split with dex files gets its own `dex2oat` run after the APK. ART accepts the odex file of a split only when its stored class path names the APKs before it, so the shell gives these paths in the published folder with `--stored-class-loader-context`. A split without dex files, such as `split_config.armeabi_v7a.apk`, needs no run.
- One rename publishes the folder `app-data/odex/<apk>-<stamp>-<number>` with the odex files. The next start gives ART the links to the APK and to its splits with dex files in that folder. A split without dex files keeps its path in the package.
- The host deletes a folder for another APK or another `odex-stamp`. It also deletes a folder with an odex file whose length differs from the recorded length in the file `sizes`, because ART ignores a short odex file without a report.
- The TV compiles again when the profile is 25 % larger than at the last compile. A compile with the profile needs 2 KB or more, 200 MB of free space, and fewer than three failures for the same APK and ATL package.
- After three starts in a row that end within 20 s, the host deletes the odex files and ART runs the APK with the JIT. This protects an app from bad compiled code. The host finds no damage that keeps the length of the file, so only this rule protects an app from such damage.
- The host always starts ART with `-Xnodex2oat`, so ART never runs dex2oat itself.

The published folder can be on a USB drive. The session field `odex_root` selects the root, and the environment variable `ATL_ODEX_ROOT` overrides it when it is not empty. The values `internal`, `app-data` and `default` select `app-data/odex`. The values `usb`, `auto` and `external` select the first writable USB drive. Any other value is a folder path, and a relative path resolves against the app data folder. The host then uses the subfolder `tizenforge-odex/<app key>` of it, because it deletes all other files in the folder that it uses. A missing or empty value gives the internal folder, so a wrapper without `odex_root` keeps the old behavior.

- For `usb`, the host reads `/proc/mounts` and keeps only mounts with the option `rw`, without `ro`, and with a file system other than `vdfs`, `vdfs4`, `tmpfs` or `rootfs`. It keeps the paths that are a direct child of `/opt/media` and start with `USBDrive`, and also in the directory `/opt/media`, in name order. The folder is `<drive>/tizenforge-odex/<app key>`. The app key is the package name from `app-data`, or a stable hash of the folder path when the name is not safe. The host skips a drive whose folder fails a write test or has less than 32 MB free. Without a usable drive, it logs the fallback and uses the internal folder.
- The profile, the log, the counters of starts and failures, and the compile stay in `app-data/odex`. The compile writes `tmp` there, because exfat refuses the `fchmod(0644)` of dex2oat. With another publish folder, the script copies `tmp` to `<publish>/tmp` with `cp -R -P` to keep the APK symlinks, writes the drive with `sync`, then one rename publishes it. On a failed copy or rename, it removes the partial folder, logs the failure, and compiles again for internal storage, because ART accepts odex files only for the path of the compile. The next lookup checks both folders, so it finds an old or fallback folder in either one.
- The host removes stale folders in both the state folder and the publish folder. It keeps the folder of the current start. The profile stays internal, so a missing or removed drive falls back to internal storage with the same profile. The host checks the mount at each start and has no watcher.
- The USB mount has `noexec`. The loader and ART map the odex file, get `EACCES` from the `mprotect` to execute, and copy the code segment into anonymous memory. The data segments stay file-backed on the drive. [Performance](performance.md#odex-on-a-usb-drive) has the measurement.
- On Tizen 3, UEP accepts unsigned code only from a read-only `vdfs` mount. The ATL runtime stays internal, and only the per-app odex folder goes to USB. ART and the bionic linker have their own copy path, so odex-only USB needs no TizenForge ELF loader. The copy path on Tizen 3 waits for a TV test.

Two rules limit how dex2oat can run:

- `ld.so` must start it, because files of `shared/res` have no exec bit and the interpreter in the file is a Nix path.
- It must run in the wrapper process. From the sdb shell, `ld.so` cannot map the unsigned dex2oat. Another package cannot read the private files of the wrapper, and dex2oat then writes an empty odex file without an error.

These facts came from the study of dex2oat on the TV:

- An odex file holds the absolute dex location of the APK, and ART finds the dex file in the odex file by that location (`OatFile::GetOatDexFile`).
- `nix/deps/glibc.nix` takes `Scrt1.o` of glibc 2.24 from zig. The `_start` of glibc 2.34 and later gives `__libc_start_main` no `init` function, because the new libc runs the init array itself. glibc 2.30 on the TV runs only the `init` that it gets, so such a program never runs its static constructors. art-standalone links with the start code of glibc 2.24 (`glibc.start`), so dex2oat runs them. Libraries are not affected, because ld.so runs their init arrays.
- A wrapper process can `execve` a copy of `/lib/ld-linux.so.3` that it wrote into its data folder with mode 755. Smack and the mount of `/opt` (`vdfs`, no `noexec`) did not stop it.
- Most of the gain comes from the verified classes in the odex file, not from the compiled code.

## Player

The host plays with `EsPlayer` of `tizenforge` on each version of Tizen. [EsPlayer](https://github.com/TizenForge/platform/blob/main/docs/tizenforge-media.md#sound-and-video) has its GStreamer elements. The trait `Es` in `src/host/src/es.rs` has the calls that the host needs. The desktop build implements it with a player that only counts the frames.

The host closes the player on its own thread, so the exit from a video does not stop the main thread of the app. ExoPlayer sends the video from the keyframe before a seek target and the audio from the target, so the host starts the player at the first audio packet. A flush before the first video packet keeps the skip from the keyframe to the pause position.

The video sink of the TV logs GLib and GStreamer assertions when a stream starts. Each one is a fault in the sink and does not depend on the input of ATL. `src/host/src/backend.rs` hides exactly these messages and writes their number to the "player closed" line.

- `g_str_has_prefix`: `gst_wayland_sink_set_videocodec_info` reads the optional caps string `3Dformat` without a NULL check.
- `gst_caps_get_structure` and `gst_structure_get_int`: `gst_wayland_sink_set_caps` reads the current caps of a pad that has none yet.
- `is_repeated_pts` and `gst_clock_get_time`: `gst_wayland_sink_send_meta_and_buf` reads the clock before PLAYING.

To repeat the analysis, disassemble the GStreamer libraries of the TV with REA.

## Tizen versions

One ATL package runs on all versions. ATL looks at the libraries and functions of the TV and never at the version number. The way of Tizen 7 is always the first choice. Only Tizen 7.0 ran on a real TV. The other values come from unpacked firmware, and [Firmware of another TV](testing.md#firmware-of-another-tv) lists what ran on it in qemu.

| Tizen | firmware | glibc | .NET | web engine (Chromium) | AV1 decoder |
| --- | --- | --- | --- | --- | --- |
| 3.0 | T-KTMDEUC-1410.1, T-KTSDEUC-1410.1 | 2.20 | Mono 4.4.2 | 47 | no |
| 4.0 | T-KTM2DEUC-1400.2 | 2.24 | 2.0.0 | 56 | no |
| 5.0 | T-MSLDEUC-1510.0 | 2.24 | 2.1.4 | 63 | no |
| 5.5 | T-KTSU2DEUC-2743.0, T-NKLDEUC-2743.0 | 2.24 | 3.0.0 | 69 | yes |
| 6.0 | T-NKLADEUC-2310.0 | 2.30 | 3.1.3 | 76 | not known |
| 6.5 | T-PTMDEUC-1720.7 | 2.30 | 3.1.3 | 85 | not known |
| 7.0 | T-PTMCDEUC-2000.2 | 2.30 | 6.0.9 | 94 | yes |
| 8.0, 9.0 | T-PTMDAKUC-1400.1, T-PTMFDEUC-0090 | 2.30 | 6.0.9 | 108, 120 | not known |
| 10.0 | T-RSMFAKUC-0090 | 2.40 | 8.0.11 | 130 | not known |

The .NET files of T-KTSU2DEUC-2743.0 are not in its image, so 3.0.0 comes from the other firmware with 5.5.

These functions are absent on some versions. `devtools/tv/functions.txt` has the full list with the effect of each name.

| absent | versions | effect |
| --- | --- | --- |
| the GStreamer element `mmpcmsink` | 3.0 to 6.5 | PCM with more than two channels becomes stereo |
| the GStreamer element `opusdec` | 3.0 to 5.5 | `MediaCodecList` has no Opus |
| `libavcodec.so.58`, `libavformat.so.58`, `libavutil.so.56` in the version of Tizen 7 | all except 7.0 | ATL uses its [private FFmpeg](#ffmpeg) |
| the decode functions of `libavcodec_common.so.55`, for example `avcodec_send_packet` | 3.0 to 6.5 | no DTS and no TrueHD. The private FFmpeg decodes FLAC, ALAC and Vorbis |
| `ri_get_video_decoder_list` | 3.0 to 5.5 | the codecs come from `ri_get_video_category_id` |
| `ewk_intercept_request_view_get` | 3.0 to 6.5 | with one open WebView, the host takes that view for `shouldInterceptRequest`. With more than one, the request goes to the network |
| `ewk_view_offscreen_rendering_enabled_set` | 3.0, 4.0 | the WebView shows its own window below the app |
| `aul_get_default_app` | 3.0 to 6.0 | the host reads the Home app with `app_operation_get_current_app`. This function is absent on 3.0 and 4.0, so an app is never the Home app there |
| `libcapi-media-sound-pool.so.0` | 3.0, 4.0 | `SoundPool` plays no sound |
| the property `playback-rate` of `mmaudiosink` | 3.0 | a compressed sound plays only with the speed 1 |
| the interface `tizen_tv_screensaver` of the compositor | 3.0 | the host keeps the screen on with `libcapi-screensaver.so` |
| `libsec-video-capture.so.0` | 8.0 to 10.0 | no picture of the video |

The host opens each library at its first use, so an absent one does not stop the start of an app.

The mDNS daemon of 5.0 does not run until net-config starts it. The host asks net-config for it when the first request fails.

### FFmpeg

The backend uses FFmpeg for the containers that the MP4 parser of `MediaExtractor` does not know, and for a `MediaPlayer` file without video. Tizen 7 has FFmpeg 4.4 with one more field in `AVPacket`. The libraries of other versions have other structures. Tizen 4.0 to 6.0 have `libavformat.so.57`. Tizen 6.5 has FFmpeg 4.3.1 with the file names of Tizen 7. Tizen 8.0, 9.0 and 10.0 have `libavformat.so.59`, `.60` and `.61`.

`src/backend/media/ffmpeg.cpp` therefore opens the libraries of the TV and compares the full version of all three with the version of the headers. The versions of Tizen 7 are 56.70.100 for `avutil`, 58.134.100 for `avcodec` and 58.76.100 for `avformat`. If one version differs, the backend uses the private FFmpeg `libatl_ffmpeg.so` of the ATL package and writes this to the log.

`nix/runtime/ffmpeg.nix` builds the private FFmpeg with these properties:

- It is FFmpeg 4.4 with the field of the TV, so the backend uses one set of headers for both.
- It has the demuxers, parsers and audio decoders that ATL uses. The decoders of H.264 and HEVC are there only because FFmpeg reads the picture size of a transport stream with them. It has no DTS and no TrueHD decoder, by decision of the owner.
- It is one library of 2.2 MB. `nix/runtime/ffmpeg.map` lists its public functions, and its own calls stay in the library. So it does not mix with the FFmpeg that `libmmfile_formats.so.0` of the TV loads.

`AudioDecoder` of `tizenforge` decodes the sound for `MediaCodec`. It takes each decoder from `libavcodec_common.so.55` of the TV, and from the private FFmpeg if the TV does not have it. The library of Tizen 3.0 to 6.5 has the same name but lacks functions, so the file name tells nothing. `MediaCodecList` lists only the decoders that one of the two libraries really has. `src/host/src/software.rs` asks the library of the TV once and keeps the answer in the file `software-decoders` in the data folder of the app. It asks again when the size or the time of the library changes, that is after a firmware update.

### Code from files

The loader, the bionic linker and ART first map the code from the file. UEP of Tizen 4.0 to 5.5 can refuse an executable mapping of an unsigned file, but it permits executable anonymous memory. On Tizen 3.0, the files come from a read-only mount, which UEP accepts. No code reads the version for this. If the TV refuses the mapping, they copy the code into anonymous memory. The JIT then uses one anonymous view of its code cache instead of a shared `memfd`. A copy is private to each app. The code of the boot image alone takes about 18 MB in each app.

The check `uep` simulates the refusal with qemu, see [tests/run](testing.md#testsrun). No TV with Tizen 4.0 to 5.5 ran ATL yet.

[Tizen before 6.5](limits.md#tizen-before-65) lists what only an older TV can prove.
