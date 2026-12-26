# Performance

All values are from the Samsung S90C with Tizen 7. The TV has 4 cores and 1.8 GB of memory. Unless a section names another method, each value is the median of three runs, with the range in brackets, in seconds from the launch. The frame values come from the `atltv: ... fps` lines of `art.log`.

## Start time

The odex rows of [Odex files from the build](#odex-files-from-the-build) give the start times of the release wrappers of 2026-12-15. `devtools/tv/run.sh` builds them with a profile of the app from `run.sh profile` (`speed-profile`).

- Jellyfin has no playback time, because the server returned HTTP 500 for `POST /Users/AuthenticateByName`.
- One SmartTube run started the playback 25 s after the first app frame. The other runs show no such delay, so the cause is probably the network.
- With the framework profile of `framework.odex`, one run of each app on 2026-12-15 gave a first app frame of 2.4 s for SmartTube and 2.0 s for Jellyfin. These values are in the range of the odex rows. The first run after a wrapper install was 0.4 s slower (2.8 s and 2.4 s), because the new files were not in the page cache yet.
- With all changes of [Package size](#package-size-and-install-time), two SmartTube runs just after an install of the ATL package gave a first app frame of 2.6 s and playback after 11.1 s and 11.4 s.

The largest costs are the first activity and its first frame, that is the Java code of the app and its first layout.

## Odex files against the JIT

[Odex files and the compile on the TV](architecture.md#odex-files-and-the-compile-on-the-tv) describes the design.

### Odex files from the build

The runs were on 2026-12-15, with `MUTE=1`. The odex variant was the release wrapper of `run.sh` with a profile from `run.sh profile` (`speed-profile`). The JIT variant was the same wrapper with `"odex_stamp": "none"` in the session, so ART ran the APK with the JIT and without CheckJNI.

| app | variant | first app frame | playback | fps in animations | longest frame ms |
|---|---|---|---|---|---|
| SmartTube | odex | 2.2 (2.2 to 2.4) | 10.6 (10.2 to 27.4) | 49.2 (47.5 to 49.5) | 98 to 100 |
| SmartTube | JIT only | 3.9 (3.9 to 4.0) | 12.9 (12.0 to 14.2) | 48.6 (47.6 to 56.4) | 100 |
| Jellyfin | odex | 2.1 (2.0 to 2.1) | | 64.2 (51.7 to 64.8) | 33 to 71 |
| Jellyfin | JIT only | 3.4 (3.4 to 3.4) | | 56.6 (52.7 to 63.7) | 48 to 100 |

- The odex files make the first app frame 1.7 s earlier for SmartTube and 1.3 s earlier for Jellyfin. The SmartTube playback starts about 2 s earlier. The frame rates show no difference.
- The Jellyfin frame values are for the screen of the server address.
- Wholphin had one run of each variant after the framework profile. The first app frame came at 3.0 s with odex files and at 4.4 s without them. Its session starts the playback with keys after 67 s, so its playback times (71.6 s and 73.3 s) do not compare the variants.

A copy of dex2oat in the wrapper process gave these costs for SmartTube, with 980 MB of memory available during the probe:

| filter | time | CPU time | peak RSS | odex | vdex |
|---|---|---|---|---|---|
| `speed-profile` with a profile from `run.sh profile`, `-j4` | 6.3 s | 14.9 s | 114 MB | 5.4 MB | 0.1 MB |
| `speed`, `-j4` | 36.4 s | 82.0 s | 219 MB | 92.4 MB | 0.1 MB |

### Compile on the TV

The runs of 2026-12-19 used an ATL package with another package ID and wrappers with the stamp `none`.

| app | variant | first app frame | playback |
|---|---|---|---|
| SmartTube | odex | 1.9 (1.8 to 1.9) | 7.9 (7.8 to 8.6) |
| SmartTube | JIT only | 3.3 (3.3 to 3.5) | 10.1 (10.1 to 10.2) |
| Jellyfin | odex | 1.8 (1.8 to 1.9) | |
| Jellyfin | JIT only | 2.8 (2.6 to 2.9) | |

| app | compile time | CPU time | profile | odex folder |
|---|---|---|---|---|
| SmartTube | 6.4 to 7.7 s | 15.3 to 16.0 s | 15 to 21 KB | 4.6 MB |
| Jellyfin | 5.9 s | 14.8 s | 14 KB | 7.2 MB |

- The first start of an app that the TV installed has no odex files, so its first app frame comes 1.3 to 1.7 s later. A later start uses the odex files that the TV compiled.
- The Jellyfin frames above are from the app without an account. One more run of each variant on 2026-12-20 played a video with an account. The first app frame came after 1.6 s with odex files and 3.5 s without them, probably with a compile beside the JIT start. The session keys start the video after 18 s, and the playback came after 21.9 s and 21.6 s, so this run shows no gain for the playback.
- SmartTube with zeros in place of the compiled code had its first app frame after 2.0 to 2.3 s and playback after 8.3 to 8.7 s.
- The peak RSS of dex2oat for Jellyfin was 70 MB. dex2oat makes the ATL package 1.8 MB larger.
- Prime Video showed no gain. Its first app frame came after 1.8 to 3.2 s with the JIT and after 2.1 s with the odex files. The start with 1.8 s was the last of three JIT starts in a row, so the order of the starts has a large effect.
- With the split `split_config.armeabi_v7a.apk`, the first app frame came after 2.3 s with the JIT and after 1.6 s with the odex file, one start of each.
- On 2026-12-20 a test app had 150 classes in the base APK and 150 in a split. The two dex2oat runs took 1.3 s and 1.2 s, and ART then mapped both odex files. The calculation of the app took 0.6 s with odex files and 6.5 s with the JIT, because it calls many methods in loops. The first app frame came after 1.6 s with odex files and 1.3 s with the JIT.
- OpenCalculator, a small app without a build profile, did not reach the 2 KB profile in a first run of 6 s. The TV compiled it after a later use.
- A compile did not slow a Home press. On 2026-12-20, from Jellyfin, Projectivy became visible 186 ms after its raise request during the SmartTube compile, and 215 ms after it without a compile, one press each. The JIT start of Jellyfin had its first app frame after 3.4 s during the compile and 2.9 s without it.

### Odex on a USB drive

On 2026-12-26 one test on the S90C (Tizen 7.0) moved the odex folder of Jellyfin 0.20.2 to a USB stick at `/opt/media/USBDriveA1` (exfat, mounted `rw,nosuid,noexec`). The ATL package stamp was `c307d1e08dcd8099`, and the wrapper had `odex_stamp: "none"`.

- A direct compile to the stick failed after 12.5 ms with `Failed to make oat file world readable: ... Operation not permitted`. dex2oat calls `fchmod(oat_fd, 0644)`, and exfat rejects it. The host therefore compiles in internal storage and copies the finished folder to the stick.
- The fresh internal folder held `org.jellyfin.androidtv.odex` of 9,572,876 bytes, `.vdex` of 40,538 bytes, the APK symlink and `sizes` = `33854 9572876`.
- After the move and an app start, `host.log` showed `elf: org.jellyfin.androidtv.odex runs from a copy, mprotect of the file gave errno 13`, then `elf: 0x87bf8000-0x8852f000 org.jellyfin.androidtv.odex`, and the loader loaded it with 0 more libraries in 36 ms: map 0, relocate 36, init 0. The app was running.
- `/proc/<pid>/maps` showed the data segments of the odex and vdex as file-backed `r--p` and `r--s` on the stick. The code segment was an anonymous `r-xp` copy of about 6.65 MiB (`87e6e000-88515000`). The TizenForge loader made the copy from `mprotect` EACCES. The ART `ElfFile::CopyCodeSegment` path handles the separate `mmap` EPERM case on the same TV.
- Symlinks work on the tested exfat mount, and `cp -R -P` kept the APK link. Other sticks and Tizen 3 were not tested. The start time with the USB folder was not measured.

### Interruptions, updates and damaged files

- After a SIGKILL of the app, the compile still publishes its files. After a SIGKILL of dex2oat or of all processes, it publishes no files. The next start uses the JIT, and the TV compiles again after it.
- A start of SmartTube during its own compile uses the JIT, with the first app frame after 4.1 s. The compile then takes 11.8 s and publishes its files. A start of Jellyfin during the SmartTube compile had its first app frame after 2.2 s, not 1.8 s.
- The first start after an ATL update uses the JIT. The compile keeps the profile, and the next start uses the new odex files. The first start after an APK update also uses the JIT, with an empty profile. The host deletes the files of the old APK.
- With a wrong header, a short file or zeros in the section headers, ART ignores the odex file and uses the JIT. The size check also removes a short file.
- With undefined instructions in the compiled code, the app crashed at three starts. The fourth start used the JIT, the TV compiled again, and the fifth start used the new odex files.
- The released package under its own ID passed the same cases on 2026-12-20, with one Prime Video start for each case. The cases were files for an older ATL package, an ATL update, a cut odex file, a SIGKILL of dex2oat with its script, and a changed APK. The changed APK was simulated with the hash of another APK on the compiled files. Each start used the JIT, the host deleted the files that did not match, and the TV compiled again in 2.6 to 3.3 s. The compile after the SIGKILL published nothing.

## Return from Home to a video

These values are from 2026-12-18, with 1080p60 VP9 and AAC in SmartTube. Each column has ten or more returns.

| value | before | after |
|---|---:|---:|
| visible to player start, median, ms | 1551 | 598 |
| visible to player start, range, ms | 1048 to 2276 | 523 to 962 |
| longest frame during the return, median, ms | 227 | 60 |
| CPU of SmartTube during playback, % of 4 CPUs | 72.6 | 4.7 |
| largest video lead of the player, s | 35.5 | 5.0 |

Four faults made the returns slow. Keep these decisions:

- `pthread_cond_timedwait_monotonic_np` takes an absolute deadline on the monotonic clock. A relative wait made the threads of Cronet run without a pause.
- A separate process writes `art.log`. A direct write to the disk of the TV can block a thread for more than one second.
- The host returns a packet to the codec when it is more than 5 s ahead of the player clock. The limit grows with the playback speed.
- ART keeps up to 64 compiled patterns of `String.matches`, `replaceAll` and `split`, because SmartTube compiles the same pattern for each line of a manifest.

## CPU use of a hidden app

The values are from 2026-12-19 and 2026-12-20. The commit IDs of this repository belong to the private history before version 0.1.0. Each value is a single sample of about 30 s, at least 10 s after the Home press. The CPU time is in % of one core.

| hidden app | version | waits of all threads per s | CPU |
|---|---|---:|---:|
| SmartTube, animator not started | poll every 100 ms | 12.2 | 0.89 |
| SmartTube, animator started | sleep of up to 10 s | 61.2 | 2.6 |
| SmartTube | sleep of up to 10 s, animators paused | 2.0 | 0.29 |
| SmartTube | the libraries and the framework of `bc794486` together | 2.0 | 0.40 |
| Jellyfin | poll every 100 ms | 10.0 | 0.99 |
| Jellyfin | sleep of up to 10 s | 0.2 | 0.13 |
| Jellyfin | the libraries of `bc794486` with the framework of `0c37c9fe` | 0.2 | 0.24 |

- The runs of `bc794486` loaded its framework without an odex file.
- The hidden SmartTube kept its process, and its window was visible 70 ms after the launch request. In a 1080p60 VP9 and AAC video, the window was hidden 167 ms after Home and the video paused after 419 ms. After the next launch, the window was visible after 52 ms, and the video started after 752 ms, 29 ms from the pause position.
- With `bc794486`, a test app with a silent `AudioTrack` had no underrun in 20 s behind the Home screen, and its latest timer was 14 ms late. Each key arrived 0 to 1 ms after its event, also after the return.
- Jellyfin ran without a sign-in. Its start activity is `noHistory`, so it ends when the window hides, and the samples show the app without an activity. Before `0c37c9fe`, the next launch closed the app after 0.5 s. With `0c37c9fe`, ATL starts the launcher activity again in the same process. The window was visible 81 ms after the launch request, and the activity resumed 53 ms later.

## Package size and install time

On 2026-12-15 `shared/res` of the ATL package was 257.0 MB, with a TPK of 122.7 MB. [Content of the ATL package](architecture.md#content-of-the-atl-package) describes these changes:

| change | effect on the part | `shared/res` after | TPK after |
|---|---|---:|---:|
| ICU data for ART and the backend only | `libicudata.so.68` 33.1 MB to 23.7 MB | 247.6 MB | 119.9 MB |
| `xhdpi` drawables only in `framework-res.apk` | 30.2 MB to 24.4 MB | | |
| TV fonts in place of the Android fonts | 32.3 MB to 13.3 MB | 222.8 MB | 102.6 MB |
| stored and aligned dex files in the boot JARs | `framework.vdex` 11.7 MB to 26 KB | 205.7 MB | 92.4 MB |
| no wolfSSL and no `libcrypto.so.3` | 2.5 MB and 5.5 MB less | 200.2 MB | 90.2 MB |
| unused backend code removed | 14.6 MB to 12.8 MB | | |

On 2026-12-24 the release package lost its symbols, its debug data and two copies of Roboto. One install of each build on the TV gave these values:

| value | before | after |
|---|---:|---:|
| installed package | 218.1 MB | 176.0 MB |
| size that `pkgcmd -g` reports | 430.3 MB | 346.1 MB |
| TPK | 93.3 MB | 80.6 MB |
| boot image | 50.3 MB | 25.3 MB |
| odex file of Jellyfin from the TV | 7.6 MB | 5.5 MB |
| odex file of SmartTube from the TV | 7.7 MB | 4.1 MB |

- The start times and the memory of Jellyfin and SmartTube did not change.
- Tizen counts `shared/res` twice, because `apps_rw/<package>/shared/res` is a link to it. The reported size of ATL is thus about two times the real size.
- An update keeps the old package as `<package>.bck` until it ends. It needed about 640 to 665 MB of free space before the change, with the uploaded TPK.
- A boot image with the filter `verify` has 2.4 MB, but the first app frame came 0.7 to 0.8 s later.
- The stored dex files also took `boot.vdex` from 5.2 MB to 7 KB, and `boot-core-libart-hostdex.vdex` from 3.0 MB to 3 KB.
- With the backend without unused code, SmartTube used 8056 KB instead of 9636 KB of file pages on 2026-12-20, and Jellyfin 8060 KB instead of 9648 KB. The apps share these pages, so the TV saves them once. One SmartTube session with each library showed 54 fps and 59 fps in its first two intervals.
- The framework profile came before these changes. It took `framework.odex` from 35.6 MB to 5.0 MB, `shared/res` from 287.2 MB to 257.0 MB, and the TPK from 133 MB to 123 MB.

On 2026-12-15, `wascmd` took 46.5 s and 47.9 s to install the ATL package of 90.2 MB TPK and 200.2 MB in `shared/res`, and 61.7 s for a TPK of 133 MB. The push takes about 9 s on 5 GHz Wi-Fi and about 40 s on 2.4 GHz. All parts of the install grow with the bytes, and none with the file count. In an update of the large package, a phase of `tpk-backend` with about 2 busy cores and no writes took 22 s. It is probably the digest check of the signature.

The wrappers from the build had these sizes in the site build on 2026-12-14, with a profile for each app. All six apps passed on the TV with the repacked APKs, and an update kept their data folders.

| App | APK MB | odex MB | vdex MB | lib MB | TPK MB |
|---|---|---|---|---|---|
| jellyfin | 13.0 | 7.0 | 0.0 | 4.2 | 11.1 |
| jellyfin-web | 10.7 | 5.5 | 0.0 | 1.3 | 8.0 |
| moonlight | 5.0 | 1.2 | 0.0 | 3.2 | 5.0 |
| newpipe | 18.1 | 6.2 | 0.1 | 1.2 | 10.9 |
| smarttube | 32.5 | 5.2 | 0.1 | 18.8 | 23.3 |
| wholphin | 18.0 | 11.2 | 0.0 | 29.1 | 29.2 |
