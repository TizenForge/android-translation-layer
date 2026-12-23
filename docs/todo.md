# Open work

This is the one list of open work. Remove an item when it is done. [limits.md](limits.md) has the parts that stay as they are. [testing.md](testing.md) has the procedures.

## Framework

- A gamepad reports no light. The light bar and the player lights of a DualShock 4 or DualSense are in `/sys/class/leds`, which only root can write. The root helpers of TizenForge System can give that access. Then `InputManager.getInputDeviceLightsManager` can write them.
- `UsbManager.getDeviceList` is empty. The nodes in `/dev/bus/usb` belong to the group `system_share`, and an app is not in that group. The same helpers can open a device and give the app its file descriptor.
- A gamepad has no vibration. The gamepad service can rumble a pad (`ServicePad::rumble` of the platform), but the host gives Android no force feedback bits.
- TV check of the gamepads after a pause. The host closes the connections of the gamepad service at a pause and connects again at the resume. Press Home during a game, start the app again, and check that the pad still gives input.
- TV check of the gamepad battery. `InputDevice.getBatteryState` reads `power_supply` of the HID device of the input device that has the name of the pad in sysfs. Pair a DualSense over Bluetooth and check that `getCapacity` gives its level. The Smack rules of the TV can refuse the read.
- TV check of the captions. `CaptioningManager.isEnabled` reads the vconf key `db/menu/caption/caption`. The `tizen.tvinfo` plugin of the TV (`libtizen_tvinfo.so`) maps 0 to `CAPTION_OFF` and 1 to `CAPTION_ON`. The caption style keys under `db/menu/caption/digitalcaptionoptions/` have no verified value map, so ATL keeps the default style.
- TV check of the audio routing event. Change the Samsung Sound Output setting during playback, and check that `onRoutingChanged` comes, see [How it works](architecture.md#how-it-works).
- Silent JNI stubs. On 2026-12-19 the backend had 2622 weak stubs of `nix/tools/jnistubs.py`, and 194 of them are in classes without a `RegisterNatives` binding. These remain: the RenderScript graphics functions (85), the system display functions of `SurfaceControl` and its listeners (77), the system counters of `Debug`, such as binder, dmabuf and zram (21, all zero; the heap, PSS and `getMemoryInfo` functions are real), `MemoryIntArray` (6), the external service and UnifiedPush functions of `Context` (3) and `Hyphenator.nInit` (no hyphenation). `devtools/stubs.py` lists them.
- The Bionic and CTS tests of 2026-12-19 found these gaps. `libicu.so`, `AFileDescriptor_*` and `android_res_*` are absent. A service with its own `android:process` runs in the process of the app.
- `InvalidCASignatureTest2` and `InvalidBadCRLSignatureTest4` fail with the provider order of Android 12. BouncyCastle throws `IllegalStateException` for a malformed signature, and the validator does not convert it. ATL accepts no invalid signature.
- `TvProvider` has no cleanup job and no maps of the broadcast genres. The home screen of Samsung does not show the preview channels or the Watch Next programs of Android apps.

## Backend

- TV check of `MediaMetadataRetriever` on `MetadataExtractor` of `tizenforge`. The desktop JUnit tests pass, but no TV run has read a file yet. One Jellyfin thumbnail or one duration of a local file must come from the extractor.
- Quality switch with a new audio codec (J53-02). A new AAC or Dolby codec switches the started player with `esplusplayer_switch_audio_stream_onthefly`, and other codecs with a deactivate and an activate of the audio stream. A flush of the audio codec alone continues the audio stream without a seek. On 2026-12-13, a run on the TV started SmartTube with audio off and then selected AAC 5.1 (AAC-LC), AC-3 and E-AC-3. The audio packets went up after each switch, and the position went from 0.6 s to 70.3 s in 70 s. A second run dropped the audio during an E-AC-3 playback. Only the desktop build has run the HE-AAC output size of `608ad87f`.
- `MediaDrm` needs persistent licenses, the scheme `cbcs` and PlayReady. [drm.md](drm.md) has the parts that no test covers.

## Compile on the TV

- The filter `verify` needs no profile and can give most of the gain with less disk. It is not tested.
- No real app with code in a split was tested.
- An odex file holds the absolute dex location of the APK. So the odex files of a wrapper probably do not match after a new package ID, and ART uses the JIT. Check this on the TV.

## App packages

- The install of the ATL package is slow, see [Package size and install time](performance.md#package-size-and-install-time). `run.sh` skips the install when the TV has the same `build-id`, so only a new ATL build costs this time.

## APK installer for other users

The converter exists. The crate of `apk-wrapper` makes and signs the wrapper of an APK and needs no ART. On a TV with `tizenforge/system`, the System service runs it, see [Installs from an app](architecture.md#installs-from-an-app). A user without Nix gets the ATL package and the System service from the GitHub releases, and `tizenforge install app.apk` converts an APK through System on the TV. No central service must convert APKs, because it would hand out copies of apps whose licenses do not allow it.

Do the work in this order:

1. Add the Cachix cache `tizenforge` and its public key to `nixConfig` in `flake.nix`. CI already builds the ATL package as a release for each ATL version. Without a cache, a user of `lib.wrap` compiles the ARM toolchain for glibc 2.24, the ARM package set and ART from source, which takes hours.
2. Publish a signed repository, made from `Apps2Samsung/repository-template`, with the ATL package, the System service and the wrappers of open apps whose licenses allow copies (NewPipe, Jellyfin, Moonlight, SmartTube). These wrappers have odex files and profiles for the ATL version of the same release. A wrapper of a GPL app names the source of exactly that version and keeps the credit and the license of the app.
3. Open a discussion with the maintainers of Apps2Samsung before a pull request. The dependency of a wrapper on the ATL package changes their catalog model.

## Decisions of the owner

ATL keeps the named behaviour until the owner decides.

| ID | question | now |
|---|---|---|
| MEDIA-19 | Must a second decoder of the same type fail, or share the stream? | it shares the stream |
| I43-02 | Must `MediaCodecList` list VP8? Play a VP8 file on the TV to get the data. The host already reads the decoder table of the TV through `multimedia::video_decoder_codecs` (`atltv_video_decoders`). | it does not |
| J54-06 | Can the .NET host give the app a nice limit, and must each Java thread get the nice value of its priority? `ProcessTest` of the JUnit module `os` gives the data. | threads keep the default nice value |
| R6S3-03 | Must Back on the root activity keep the app in the background, as Android 12 does? ATL moves the task to the back, and the backend then ends the app after 0.5 s, because no window is visible. The Home key already hides an app and resumes it. | the app ends |

## Work that needs the owner

- A real USB or Bluetooth keyboard on the TV. A Back key with the Linux code 158 that a test wrote to the virtual device `AUTO_MODE_DEVICE` did not reach the app. The remote sends the code 1. The platform takes 158 as Back (`key::is_back`). On 2026-12-16 the TV had no real keyboard, only the remote, the Smart Control and virtual devices. Connect a keyboard and press Back in an app.
- The speech output and input on the TV. `TextToSpeech` speaks with the TTS engine of the TV and `SpeechRecognizer` listens with its STT engine, which needs the Samsung servers. Run the speech output of SmartTube (`TextToSpeech.speak`) and a recognition with the microphone of the remote.
- Checks by eye and by ear, see [Checks on the TV](testing.md#checks-on-the-tv). A script cannot hear the sound or judge the picture.
