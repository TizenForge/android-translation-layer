# DRM

`MediaDrm` plays Widevine streams with the decryption module of the TV. This file has the results of the tests of 2026-12-19 on the S90C (Tizen 7.0) and the design that follows from them. The TV does all decryption. ATL must not read keys or clear video data.

## Playback through ATL

An app with Media3 1.8 played the Widevine test stream "Tears of Steel" (H.264 and AAC, HD keys) with the DRM service, which is now in TizenForge System (Root).

- The service accepts each installed Android app. The version 0.2.1 of TizenForge System (Root) and older versions accept only packages with the prefix `io.github.tizenforge`, so `MediaDrm` finds no key system there.
- The license request, the license and the playback of video and audio work.
- A person watched the test on the TV, and the picture was good.
- Seek, pause, and a second player after the release of the first one work.
- When the service crashes, the app gets `ERROR_CODE_DECODING_FAILED`. The next player starts the service again after 5.5 s and plays.
- The service does not start at boot. ATL starts it when an app needs it.
- A 1080p stream with 20 Mbit/s works, so the TV accepts HD keys.

On 2026-12-25 a test app with Media3 1.8 played three Widevine test streams on the S90C with the GStreamer player. A script read the logs, and no person judged the picture and the sound.

| stream | result |
|---|---|
| H.264 with AAC, 854x380 to 1920x856 | the change from the clear start to encrypted packets, a seek to 60 s in 1.1 s, a pause and the release work |
| HEVC 3840x1714 with AAC, 20 Mbit/s | the same, with a seek in 0.14 s. 40 seeks in 20 s to clear frames of 2.8 MB did not stop the playback |
| VP9 3840x1714 without sound | the same |

The VP9 stream has encrypted Vorbis sound. The CPU decodes Vorbis and cannot read encrypted packets, so the app gets an error when it selects this sound.

No test covers two players at the same time or other TVs.

### Prime Video

Prime Video for Android TV 6.24.15 plays titles that are included with Prime. The sign-in, the license, pause, seek and subtitles work. The module decrypted all packets without an error.

| title | stream | result |
|---|---|---|
| a series in UHD | HEVC 3840x2160 at 24 fps, AAC | 300 s without an error, and the TV reported the resolution 2160 |
| a series in UHD with HDR10+ | HEVC 3840x2160 at 24 fps with HDR10+, AAC | 87 s without an error, and the TV reported the resolution 2160. The TV log shows BT.2020, the PQ transfer function, HDR10+ and the HDR picture mode |
| a film | HEVC 1920x1080 at 23.97 fps, AAC | 657 s without an error. The app shows the badge "UHD", but the stream stayed at 1080p. The reason is not known |

The TV reads the HDR data from the video stream, so ATL does nothing for it. The `MediaFormat` of the app has no HDR value.

The sound is AAC stereo, and no test showed Dolby audio. The app asks for E-AC-3 only with a decoder for it and an output of `AudioManager.getDevices` that takes 5.1 PCM. ATL lists the decoder `eac3`, but it reports only mono and stereo for each output. This is correct for the test TV: its sound sink and the connected USB sound device have 2 channels. ATL has no support for a 5.1 output, for example a receiver on HDMI eARC.

Amazon has no own device type for this TV, and the app uses its default type. That type gets UHD streams.

The app needs these three things:

- It uses HEVC, UHD and AV1 only with a decoder that has `adaptive-playback` and `secure-playback`. `MediaCodecList` lists `h264.secure` and `hevc.secure` when the Widevine module is available. Both names open the normal decoder, because the player takes the handles of the protected packets.
- It sets the property `sessionSharing` to `enable`, opens a main session without keys, and gives that session to `MediaCrypto`. The keys are in a second session. The sessions of such a `MediaDrm` are thus one group in `drm.rs`, and a packet goes to the session that has its key.
- The module gives `Disconnected` for the current and the maximum HDCP level, because the TV is the display and has no digital video output. The app reads this as version 0.0. This is correct, because the screen of a TV is built in and needs no HDCP. `ro.hdmi.device_type` tells the app what the device is. ATL gives the value `0`, which is the HDMI-CEC type of a TV, because the device is a TV. ATL does not change the HDCP level that the module reports.

`hdcpLevel`, `maxHdcpLevel`, `getConnectedHdcpLevel` and `getMaxHdcpLevel` give the answer of the module.

## Results of the probes

These tests came before the service and show what the TV allows.

The test stream is the public Widevine test stream "Tears of Steel" (H.264, 480p, video only, SD keys of the `widevine_test` provider). The first 12 s are clear, and 569 of the 857 packets are encrypted.

| process | opens the Widevine module | gets a license | plays to the end |
|---|---|---|---|
| normal app (uid 5001, `User::Pkg::<package>`) | no, `EPERM` | no | not possible alone |
| uid 5001, `System::Privileged`, no capabilities | yes | yes | yes |
| root, `User` | yes | yes | yes |
| root process decrypts, normal app plays the handles | only the root process | only the root process | yes |

- "Plays to the end" means that the player took each packet, reported no error and moved its position to the end. No person looked at the picture in these probes. The frame dump of `tizenforge` does not have the video layer.
- A decrypt gives a handle to secure memory, not data. The handle is valid in another process, also in a normal app.
- A decrypt took 1.1 ms on average in one process, and 1.3 ms through a socket. The slowest took 28 ms. In the socket test, the server had the encrypted data already, so the copy of the data is not in these times.
- The TV stopped the root app about 5 s after another app came to the front. The server must be a service and not an app with a window.
- The TV also reports PlayReady and ClearKey as supported. No test made a PlayReady license request.

A second test on 2026-12-22 confirmed the first row with an app that the TV itself started. The app got `EPERM` for the files of the Widevine, PlayReady and ClearKey modules, so `isKeySystemSupported` gave 6. The files are readable for all users, and their Smack label is `_`. The privileges `drmplay` and `tee.client` in the manifest did not change the result.

A process that root starts with uid 5001 and the Smack label of an app can open the module. Such a process is thus not a valid test of a normal app.

The service follows the last row of the table. A system process opens the module, and the TV still checks each license and decrypts each packet in the TrustZone.

## Interface of the TV

The libraries have no public headers.

- `libcdmbase.so.0` has the C++ class `eme::IEME`. `isKeySystemSupported` gives 11 for a supported key system and 6 for another one. `create(listener, key system, false, 1)` gives the module in the same process.
- The virtual functions of `IEME`, by index: 4 `getDecryptor`, 5 `setServerCertificate`, 6 `session_create`, 7 `session_generateRequest`, 8 `session_load`, 9 `session_update`, 10 `session_getExpiration`, 11 `session_getKeyStatuses`, 12 `session_close`, 13 `session_remove`. The functions take `std::string` of libstdc++.
- The virtual functions of the listener: 0 `onMessage`, 1 `onKeyStatusesChange`, 2 `onRemoveComplete`, 3 `onHostNetwork`.
- The C functions for C# cut binary data at the first zero byte, so they cannot carry a license.
- `eme_decryptarray` of `libdrmdecrypt.so.0` takes the decryptor, the key ID, the IV with 16 bytes and the list of clear and encrypted sizes. It replaces the output pointer with its own allocation, which the caller must free.
- The player takes the handles through the GStreamer element `tzappsrc`, so the host calls `EsPlayer::set_secure_packets` before the prepare. The secure decoder refuses a packet without a handle. `EsPlayer` copies the clear packets of a protected stream, for example its first seconds, into the TrustZone with `libdummydrm.so.0`.

## Design

1. The service `io.github.tizenforge.system.root.drm` of the package TizenForge System (Root) holds the module. One connection to its socket is one DRM session, and the end of the connection closes the session. [DRM](https://github.com/TizenForge/system/blob/main/docs/services.md#drm) of `tizenforge/system` describes the service.
2. The app talks to the license server itself, as on Android. The license messages and the encrypted packets go through the socket.
3. `MediaDrm` and `MediaCrypto` are the Android files. Their natives are in `android_media_MediaDrm.cpp`, and `src/host/src/drm.rs` calls the service.
4. `queueSecureInputBuffer` sends the packet with its `CryptoInfo` to the service. The player gets the handle of the decrypted packet.
5. When the service does not run, ATL starts it and waits at most 15 s. Without the service, `isCryptoSchemeSupported` gives false.

Only the Widevine UUID and the scheme `cenc` work. There are no persistent licenses.

A license server decides which clients get a license. The test server accepts each client. A commercial service can refuse the app for other reasons, for example an app check of Google, and this design does not change that.
