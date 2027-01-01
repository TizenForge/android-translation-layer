# Limits and decisions

This page lists the parts of ATL that stay as they are, with the reason, and the recorded decisions. [todo.md](todo.md) has the open work.

## Framework

### Hardware and services that the TV does not have

- `tests/apps/gaps.txt` lists the Android 12 members that the pinned apps name and ATL does not have, with the reason, see [Real apps](testing.md#real-apps). Most need a camera, Bluetooth sockets, USB host access, a fingerprint sensor, a print spooler, a modem or a metrics service.
- The `android.webkit` classes for safe browsing, tracing and the render process are the Android 12 classes. They have no effect, because the web engine of the TV does not have these functions.
- `LocationManager` has no location hardware. `AtlLocationManagerService` has only the passive provider and gives no location. It permits a request for an unknown provider on purpose.
- `BatteryManager` reports a full battery on AC power.
- `WifiInfo` gives the RSSI and the address of the wireless interface. It gives "<unknown ssid>", no BSSID and no link speed, as Android does for an app without the location permission.
- `MediaProjectionManager` opens a permission page that refuses at once, because the TV gives an app no screen capture. The app gets `RESULT_CANCELED`.
- `UiModeManager` always reports `television`, also in car mode, as Android does on a TV.
- The TV shows one app at a time. So there is no lock task mode, no voice interaction and no picture of a recent task, and `addAppTask` adds no task.
- No backup service exists, so nothing calls the backup agent of an app.
- Content capture and media metrics do nothing, because the TV has no service that collects the data.
- A proxy file descriptor is a read-only copy of the data at the time of the open.
- The TV has no status bar, no vendor input popup and no vendor picture manager. [projectivy.md](projectivy.md) names the Projectivy options that need them.

### WebView

`WebView` has the full Android 12 API, with these limits of the web engine of the TV:

- `CookieManager` can accept or refuse cookies and delete all of them. It cannot read or set the cookies of a URL. The cookies stay after a restart.
- A link with `target="_blank"` does not call `onCreateWindow`.
- `restoreState` gives back the list of saved pages, but the engine loads only the current page.
- `getHitTestResult` always reports an unknown type.
- `DownloadListener` gets the URL and the user agent. The content disposition is empty, the length is -1, and the MIME type comes from the file extension.
- Of `WebSettings`, only the user agent and JavaScript change the engine. The other settings keep their value and have no effect.

### Keys, accounts and permissions

- `AndroidKeyStore` keeps each entry in the app folder `atl_keystore`, without hardware protection, because the TV gives the app no key store. It makes AES and HMAC keys, but no RSA and EC key pairs. An alias of more than 125 bytes fails, because it becomes a file name with two characters for each byte.
- `KeyguardManager` reports no secure lock. A key with user authentication fails, as on an Android device without a lock.
- `AccountManager` keeps the accounts of each app in its own file, `atl_accounts.properties`. Apps do not share accounts, because each app is a separate Tizen package. It does not bind the `AbstractAccountAuthenticator` of an app. `getAuthToken` gives only a token that the app stored with `setAuthToken`, else it throws `AuthenticatorException`. A request with features finds no account.
- `Context` permits more than Android on purpose, because all components run in the process of the app. An app can make world-readable files, `checkUriPermission` gives `PERMISSION_GRANTED`, and `sendBroadcast` does not check the receiver permission.
- `ContentProviderClient` does not call `enforceFilePermission`. All providers run in the process of the app, which can open its own files.
- The process of an app does not check system permissions. For example, an app can use an audio effect on session 0.
- `PackageManager` gives the pages that ATL or the TV shows for a system intent (web link, settings, documents, installer) as activities of the package `atl`. An app can start them.

### Notifications

- A notification shows as a TV popup only if it alerts the user. The other notifications stay in the process, where `getActiveNotifications` gives them. ATL deletes the entry in the TV notification list when the popup ends.
- There is no popup for a media, ongoing, foreground service or progress notification, or for a channel below `IMPORTANCE_DEFAULT`.
- There is no popup while the window is hidden or a player is open, because the popup takes the focus of the remote.
- The popup has the title, the text and at most 6 buttons: "Open" for the content intent, then the actions. An action with a `RemoteInput` has no button. The TV shows a popup for at least 10 s. The icon is the wrapper icon, or a bell if the wrapper has none.
- `AtlNotificationManagerService` runs in the process and knows only the notifications, channels and rules of its app. Each app has notification policy access, because its do-not-disturb rules apply only to its own notifications. The rules do not change the TV or another app, and they do not mute audio streams.
- The service does not bind a `ConditionProviderService`, so an automatic rule changes its state only through `setAutomaticZenRuleState`.
- There are no bubbles and no conversations.

### Audio

- `AudioManager` sets and mutes only the volume of the app, and the TV applies its own volume to the result (REAL08-11). The owner decided on 2026-12-18 that an app does not change the TV volume, so that no app can make the TV loud. All streams have the volume of the app, also the streams for calls and for accessibility.
- `AudioManager` keeps the audio mode, the communication device, the microphone mute and the surround settings as process state. They do not change the TV. The ringer mode is always normal.
- A muted microphone gives silence to `AudioRecord` of the app. `getActiveRecordingConfigurations` lists only the `AudioRecord` objects of the process. `isBluetoothScoAvailableOffCall` is false, because the TV opens no voice link to a headset for an app.
- `isMusicActive` tells if an `AudioTrack` or a `MediaPlayer` of the app plays.
- `AudioRecord.read` with `READ_NON_BLOCKING` blocks until the data is there. It stays so until an app needs a read that does not wait.
- Audio effects have no result on the audio of the TV player (S31-01), because its samples do not go through ATL.
- The TV has no ringtones. `RingtoneManager` lists only the sounds in the media store of the app. A ringtone with a file URI plays.

### Media

- `MediaCodec` is a front for the video player of the TV:
  - The app never gets the pixels of a frame. Each video packet gives an output buffer of one byte with its time stamp.
  - A video without sound starts 2 s late, because the player waits for a possible audio codec. An app that plays its own sound does not wait.
  - An app that decodes its own sound, for example Opus in the YouTube app of Cobalt, uses the player as for a video without sound. After a seek, the packets start at a key frame before the target. The host keeps them until the app keeps a frame, and the player starts at that frame. The sound of the app waits at most 3 s for the start of the player. The host knows such an app by an `AudioTrack` for PCM that the app makes after its video codec, or at most 500 ms before it.
  - The player takes the speed of such an app from the release times of the frames. It knows a new speed after about 2 s, and then goes faster or slower until the picture is with the sound again.
  - The player plays at most at speed 2. At speed 2 it cannot go faster to come to the sound, so the sound of the app stops for about 1 s. At a higher speed, the picture stays behind.
  - The time stamps of a stream must not jump. An app that jumps must flush the codec first.
  - The TV player has no DTS, TrueHD, FLAC, ALAC and Vorbis. The host decodes them on the CPU and gives PCM with at most 5.1 channels to the player. So a receiver gets no DTS or TrueHD bitstream and no Atmos or DTS:X objects.
  - An encrypted stream of these formats or of Opus gives an error, because the TV has no secure decoder for them. So does a stream whose first 256 packets give no sound. The FFmpeg of the TV and the private FFmpeg of ATL have version 4.4 and do not decode FLAC with 32 bits for each sample.
  - The private FFmpeg has no DTS and no TrueHD decoder. A TV without these decoders does not list the two formats.
- The TV has one hardware decoder for sound. A new player with AAC, AC-3 or E-AC-3 takes it from an app that plays in the background. The codec of that app then gives a `CodecException`, and the app stops its playback.
- The TV selects the display output rate from the video: 50 Hz for 25 and 50 frames each second, 60 Hz for other videos. The display mode and `Surface.setFrameRate` do not change it.
- `MediaPlayer` has no DRM and reports no subtitle tracks inside a file. Two files with video cannot play at the same time, because the TV has one video decoder for each app (MP4-01). A file without video plays through FFmpeg and `audio_out`.
- `MediaExtractor` reads only files without encryption.
- `MediaMetadataRetriever` and `ThumbnailUtils` read no HEIF files. `libcapi-media-metadata-extractor` cannot select the previous or the next sync frame, and it gives no frame count and no index.
- `MediaRecorder.start` throws `RuntimeException`, because ATL has no encoder. `CamcorderProfile` has no profiles, because the TV has no camera.
- `PixelCopy` of a video gives the picture of the video plane, in about 80 ms. Protected video gives `ERROR_SOURCE_NO_DATA`, because the TV does not give its picture. The desktop build has no video plane.
- `MediaSessionManager` knows only the sessions of its own app, so a controller app does not see other apps. An app can have any number of sessions, and it can read its media key session without a permission, on purpose.
- The TV handles its volume keys, so they do not reach a session with remote playback.
- `MediaRouter2` finds the route provider services of its own app only.

### Other apps, packages and installs

- Google Play and apps that need Google Play Services do not work. Functions such as Google login, Google Cast, purchases and push messages fail.
- An Android app can open another app and one of its activities. It cannot use the services, the providers or the receivers of another app. This is a decision, see [Other apps of the TV](architecture.md#other-apps-of-the-tv), which also lists the requests that fail. In addition:
  - An implicit intent finds another Android app only when the intent is not a web link, is not `ACTION_MAIN`, and this app and the ATL pages do not take it. The first matching activity starts, because ATL has no chooser, and a result of another app is canceled at once. `queryIntentActivities` and `resolveActivity` see the apps that the queries of this app show; `startActivity` starts an app that the caller does not see, as on Android. An implicit web link stays with the browser of ATL.
  - All apps have one user ID, so `getPackagesForUid` gives only the package of the app itself.
- `PackageInstaller` takes one app in each session: the base APK with all its splits. A staged session and a session with more than one package fail. A session with `MODE_INHERIT_EXISTING` also fails, because the System service cannot check the signature of the installed parts again. The sessions end with the process, so an app must start an interrupted install again.
- As on Android, an app can install other apps if it requests `android.permission.REQUEST_INSTALL_PACKAGES`, and remove them if it requests `android.permission.REQUEST_DELETE_PACKAGES`. The System service reads these permissions from the APK in the wrapper of the app. Without them, an app can update only itself. The user confirms each install and each removal in the dialog of the System service.
- Without its root helpers, System installs over SDB. The TV accepts one SDB connection, so an install from an app then fails while a PC holds the connection.
- The installer refuses an APK with only a DSA signature. The job ends with `signature` for a JAR signature and `unsupported` for a newer signature scheme.
- The installer and `lib.wrapApk` refuse an app that requires the feature `android.hardware.type.watch`, because a Wear OS app does not start on a TV. Some stores give the Wear OS build of an app to a TV, for example Spotify 8.4.90 on Aptoide.
- An app that the TV installed runs with the JIT at its first start, see [Odex files and the compile on the TV](architecture.md#odex-files-and-the-compile-on-the-tv).
- A launcher sees only the firmware apps of `FIRMWARE_APPS` in `src/host/src/apps.rs`. The TV has about 70 more visible firmware apps, such as the factory, hotel and update pages. No field of the package data separates them from the apps for people.
- An app cannot start a program from its library folder, because the Tizen installer removes the execute permission of the files in `res`. For this reason, DuckDuckGo runs without its crash reporter `libcrashpad_handler.so`.
- A share of a file opens the document page of ATL and saves the file in a folder, because a Tizen app cannot receive an Android intent.
- An installed app has the network rules of the TV. If the site blocks the internet for the TV, F-Droid and its apps reach only the hosts of the site proxy.

### Faults of apps that the Android emulator also shows

- In F-Droid 2.0.3 the focused button is only a little darker, so the focus is hard to see.

## Tested apps

On 2026-12-21 these apps ran on a Samsung S90C with Tizen 7, without a login. The APKs came from Aptoide TV, F-Droid or the vendor. "Store" is an install from Aptoide TV 5.4.2 or F-Droid 2.0 on the TV. "tizenforge" is `tizenforge install` and `tizenforge uninstall`. "Launcher" is Uninstall in the long press menu of the TV launcher.

| App | Version | Install | Start and remote | Uninstall | Result |
| --- | --- | --- | --- | --- | --- |
| Spotify for Android TV | 1.134.2 | store, tizenforge with 3 split APKs | pass | launcher, tizenforge | works, shows the login with a code |
| Spotify | 8.4.58 | tizenforge | pass | tizenforge | works |
| BBC iPlayer | 5.77.0.38331 | store, tizenforge | pass | launcher, tizenforge | works |
| YouTube Music | 9.50.51, 6.42.52 | store, tizenforge | the app starts, then closes itself | launcher, tizenforge | needs Google Play services |
| DuckDuckGo | 5.188.0, 5.308.0 | store, tizenforge | pass | launcher, tizenforge | works |
| Kodi | 20.5, 21.0 | store, tizenforge | pass | launcher, tizenforge | works, plays a video from a USB drive |
| VLC | 3.7.2 | store, tizenforge | pass | launcher, tizenforge | works, plays a video from a USB drive |
| Pluto TV | 3.7.0-leanback, 17.0.7 | store, tizenforge | pass | launcher, tizenforge | works |
| Firefox for Fire TV | 4.8 | tizenforge | pass | launcher, tizenforge | works, the stores do not offer the Mozilla build |
| Aptoide TV | 5.4.2 | tizenforge | pass | tizenforge | works |

On 2026-12-25 Jellyfin 0.20.2 and NewPipe 0.29.3, installed with `tizenforge install`, also played videos. [Results of the player](testing.md#results-of-the-player) has the streams of these runs.

On 2026-12-26 these apps ran with `tizenforge install`:

| App | Version | Result |
| --- | --- | --- |
| Nuvio | 1.2.0-beta.10 | works without an account |
| Stremio | 1.10.4 | starts and shows its login page. The pages after the login were not tested |
| OTT Navigator | 1.7.0.2.4 | works with a playlist and plays a channel |
| TiviMate | 4.7.0, 5.1.6, 5.3.3, 6.0.0 | does not start. Its DexProtector library gives the error -500 (4.7.0: -543) from `JNI_OnLoad`, and then the classes of the app are missing. A public analysis of the library says that it makes its decryption key from the state of the linker of Android, which it finds through the start data of the process. An ATL process starts with the linker of Tizen, so this is the probable reason. 5.3.3 also fails with -500 in the emulator with Android 12, but the ARM translation there can have the same effect. The 32-bit build of 6.0.0 also needs API level 32, and ATL has 31 |

The paste of a text from the phone remote was not tested.

Aptoide TV searches with the Go key of the TV keyboard, and its OPEN button starts an installed app. In the table, Kodi 20.5 and Pluto TV 17.0.7 came from Aptoide TV, and VLC came from F-Droid. `tizenforge uninstall` does not remove an app that a store installed through TizenForge System, but the launcher removes it.

YouTube Music reads the Google accounts through Google Play services. Without them the account check fails, and the app closes itself.

### USB drives

Tizen mounts a USB drive at `/opt/media/USBDrive*`. `StorageManager.getStorageVolumes` gives the drive as a removable volume with the label "USB drive". `/proc/mounts` of an app has an extra FUSE line for each drive, as Android shows it, because VLC finds drives only through such a line. `getExternalFilesDirs` gives the folder of the app on the drive, and apps write to it. The file picker shows the drive through `AtlExternalStorageProvider`, and `DocumentPickerTest` checks it. VLC and Kodi list the files of the drive and play a H.264 video from it with the hardware decoder. When a drive is mounted or removed while an app runs, the app gets `ACTION_MEDIA_MOUNTED`, or `ACTION_MEDIA_EJECT`, `ACTION_MEDIA_UNMOUNTED` and `ACTION_MEDIA_BAD_REMOVAL`. The test used the `Unmount` and `Mount` methods of the storage service of Tizen, which the TV also uses to remove a drive safely. VLC then updated its media library and did not crash. No test pulled a drive out by hand.

The compiled odex folder can go to a USB drive with the session field `odex_root` or the environment variable `ATL_ODEX_ROOT`, see [Odex files and the compile on the TV](architecture.md#odex-files-and-the-compile-on-the-tv). These limits apply:

- dex2oat fails on exfat at `fchmod(0644)`. The host compiles in internal app data and copies the finished folder to the drive.
- A drive without symlinks cannot hold the APK links. The copy then fails, and the host falls back to internal storage.
- The USB mount has `noexec`. The loader copies the code segment of each odex file into anonymous memory, so each app loses the shared code pages. The tested Jellyfin code segment was about 6.65 MiB.
- The host checks the drive at each start. A missing, read-only or full drive, or one with less than 32 MB free, falls back to internal storage.
- Tizen 3 UEP rejects unsigned code on exfat. Only the odex folder can move there. The ATL runtime stays internal on a read-only `vdfs` mount, and the copy path on Tizen 3 was not tested.

## Parts that ATL leaves out

ATL leaves out the parts below, because no known app needs them.

| Part | Condition to add it |
| --- | --- |
| Android 12 key store with a key service | an app fails with the key store in files (`atl_keystore`) |
| `libaaudio` | an app has no sound through OpenSL ES or `AudioTrack` |
| ICU libraries of Android for native code | a native library of an app does not load without them |
| Stubs for all public libraries of Android | a native library of an app does not load without one of them |
| Linker namespace for each class loader | two class loaders of one app need different libraries with the same name |
| `Build.getSerial()`, which ATL does not have | an app calls it |
| Process importance for observers | an app registers such an observer and needs the calls |
| Backup classes of Android 12 | an app fails without one of these classes |
| Full `UiAutomation` | a test of this repository needs it |
| `PerformanceHintManager` | an app fails without it |
| `PeopleManager` | an app fails without it |
| Usage and storage statistics | an app fails without them |
| Account authenticators of an app | an app cannot sign in with `AccountManager.setAuthToken` and its own accounts |
| Calls between apps with the Android 12 classes | never. Apps start activities of other apps only through `AppControl` |

## Tizen 3 and 2

The libraries of Tizen 3.0 have what ATL needs, and each check that needs no TV passes with the firmware files. A rooted TV with Tizen 3.0 ran SmartTube on 2026-12-26 up to its home screen with live content, but the first version ended when a video started. The fontconfig of the TV used the FreeType of ATL and crashed on a variable font of ATL when a WebView opened. ATL now gives it only the static fonts, and the same TV then played a video. TizenTube Cobalt 2.0.3 also works on this TV since 2026-12-27, with 1080p VP9 video on the hardware decoder, sound and the DRM program of [TizenForge System](https://github.com/TizenForge/system/blob/main/docs/services.md#drm). The .NET entry of the package cannot start there, because Mono 4.4.2 has no `netstandard.dll`, so the package `atl-tizen3` has a start program in native code. UEP of such a TV refuses unsigned files on a writable mount, so the start needs root access.

ATL does not support Tizen 2. It has X11 and no Wayland, and 355 functions of ATL are absent. No way to start the package is known.

| | Tizen 3.0 (T-KTMDEUC-1410.1, T-KTSDEUC-1410.1) | Tizen 2 (T-JZMDEUC-1270.1) |
| --- | --- | --- |
| C# runtime | Mono 4.4.2, no CoreCLR | none |
| native app | the app type `capp`, with files that UEP accepts | the same |
| window system | Wayland | X11 |
| glibc | 2.20 | 2.20 |
| kernel | 4.1.10 | 3.10.30 |
| web engine | Chromium 47 | WebKit |
| absent functions of ATL | 49, and 46 on 4.0 | 355 |

The dynamic linker of glibc 2.20 crashes on a library with the flag `BIND_NOW` when its sections `.rel.dyn` and `.rel.plt` are not adjacent. `libtfloader.so` and `libatl_host.so` are such libraries. A start program that opens them with the linker of the TV needs libraries that were linked with `-z lazy`. The loader of TizenForge does not have this fault. The glibc of 4.0 does not have it either.

These limits come in addition to the ones of 4.0 in the next section:

- `MediaCodec` plays AC-3, E-AC-3 and AAC only with the speed 1, because the sound driver has no other speed. PCM plays with each speed.
- The log has no number of the shown and dropped frames.

## Tizen before 6.5

ATL is ready for Tizen 4.0 to 6.0, but no TV with these versions ran it. [Tizen versions](architecture.md#tizen-versions) has the differences and the way of ATL for each one. The checks used the firmware files in qemu and the Tizen 7 TV, see [Firmware of another TV](testing.md#firmware-of-another-tv). [Test an older TV](testing.md#test-an-older-tv) has the steps for a person with such a TV.

These limits are known:

- 4.0 to 6.5 play PCM with more than two channels in stereo, because the TV has no `mmpcmsink`.
- 4.0 to 5.5 have no Opus decoder that ATL uses, so `MediaCodecList` has no Opus. Apps then take AAC, for example SmartTube.
- 4.0 to 6.5 have no DTS and no TrueHD. The private FFmpeg has no such decoder, by decision of the owner.
- 4.0 to 6.5 send the request of a page to the network when more than one WebView is open, so `shouldInterceptRequest` gets no call.
- 4.0 to 5.5 (Chromium 56 to 69) call `shouldInterceptRequest` while their IO thread waits. A request without an answer in 5 s goes to the network. `-Datltv.ewk_hide=network_service` sets this limit on Tizen 7.
- 3.0 and 4.0 have no message port for the TV inputs, so an app sees no HDMI port and no tuner.
- 3.0 and 4.0 do not tell which app is the Home app, so a launcher cannot become it.
- 3.0 and 4.0 play no `AudioTrack` above 48 kHz, because their audio output takes at most 48 kHz.
- 4.0 has no `SoundPool`, and a WebView is below the views of the app.
- 4.0 and 5.0 list no AV1 decoder, because the TV has none. They report no HDR10+.
- 4.0 to 5.5 run the code of an app from copies in memory if UEP refuses the files. The boot image alone takes about 18 MB more in each app.

These decisions apply:

- One package runs on all versions. A path depends on the functions of the TV, not on its version number.
- ATL uses one player on all versions, `EsPlayer` of `tizenforge`. It makes a GStreamer pipeline from the elements of the TV. The library `libesplusplayer.so` changes its functions between the versions, and the public media player refuses HDR colors, other speeds and PCM with more than two channels.
- The private FFmpeg replaces the FFmpeg of the TV if a version differs, because a wrong structure can crash an app.
- Logs go to the folder `tizenforge-logs` of a USB drive, because SDB without root cannot read the files of an app. The loader writes nothing without this folder.
- ATL does not use the emulators in `tests/run`. They run no ARM code of ATL, and their images lack the TV functions.

Only an old TV can prove these points:

- UEP accepts the signed packages, and it permits the copies of the code in memory.
- The C# part of the loader starts on .NET 2.0, 2.1, 3.0 and 3.1, and the TV installs a package with this manifest.
- The player gets a decoder from the resource manager, plays, and shows the video below the surface of the app. In qemu, its GStreamer elements load on each version, but the decoders need the hardware.
- The codecs, resolutions and HDR formats that the decoders really accept, and the codec list of 6.0 and 6.5.
- Protected video. The code gives the packets of `libdrmdecrypt.so.0` to `tzappsrc`, and no test played it on an old TV.
- The access of an app to the input devices, the gamepads, the mDNS daemon and the USB drive.
- The start of the mDNS daemon by net-config, the restart with an alarm, and the Home app from vconf.
- Web pages in Chromium 56 to 76.
- The kernel and its features for ART. The runtime needs ARMv7 with NEON and VFPv4.
- The OpenGL ES extensions for Skia, the speed, the free memory and the disk space.
