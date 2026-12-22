# Support a new app

This procedure makes an Android TV app work in ATL. It finds what the app needs, reads the Android 12 source and puts each fix in the correct repository.

## 1. Get the APK

Get the APK only from a legitimate source: a store, F-Droid or the download page of the vendor. Keep the APK out of the repositories. Pin it in `tests/apps/apks.nix` with its URL and hash:

```sh
nix-prefetch-url https://f-droid.org/repo/<package>_<version code>.apk
nix hash convert --hash-algo sha256 --to sri <hash>
```

The desktop start check needs x86_64 code or no native code. Put an APK with only 32-bit ARM code in `armOnly` of `tests/default.nix`.

## 2. Find the missing members

ATL reports API level 31 (Android 12). `bionic-translation` sets `ro.build.version.sdk`, and apps read it as `Build.VERSION.SDK_INT`. Apps call a member of level 32 or newer only behind a check of `SDK_INT`, so ATL does not need it. A member of level 31 or older that ATL lacks gives `NoSuchMethodError` or `NoClassDefFoundError` when the app reaches it.

The check `app-api` lists these members for all pinned APKs:

```sh
tests/run app-api
```

A new line `NEW <class> <member>` is a gap. For one APK without a pin, run `devtools/gap.py` directly. The jars are the boot class path of a runtime build. The level file comes from the Android SDK, platform 35:

```sh
R=$(nix build --print-out-paths .#default)/unsigned/shared/res
J="$R/atl/framework.jar:$(ls $R/art/lib/java/dex/art/*.jar | grep -v junit | paste -sd:)"
python3 -I devtools/gap.py members <api-versions.xml> "$J" app.apk
```

Each output line has the API level, the number of APKs and the member. Start with the highest level that is 31 or lower.

## 3. Run the app on the TV

Install the APK with `tizenforge install app.apk`, or run it with `tizenforge run --root app.apk --build --atl path:<checkout>`. Hold `tizenforge lock` for each run. Read the log with `tizenforge log --root <Tizen package>`.

The full log of the ART runtime is in the data folder of the app on the TV: `/opt/usr/home/owner/apps_rw/<Tizen package>/data/art.log`, with older runs in `art.log.1` to `art.log.4`. The files have binary bytes, so use `grep -a`. Look for `FATAL EXCEPTION`, `NoSuchMethodError`, `NoClassDefFoundError` and `Sending signal`.

An install of the runtime TPK does not restart an app that runs. Close the app with `app_launcher -k <Tizen package>` before the next test.

## 4. Read the code of the app

Decompile only the class that the stack trace names. Use the command-line tools, not a program with a window:

```sh
nix shell nixpkgs#jadx -c jadx -q --single-class <class> -d <output folder> app.apk
uvx --from androguard python -I <script> app.apk
```

Put the output in a folder outside the repositories. Find the Android call and the condition around it, for example a check of `SDK_INT` or a `try` block that makes the call optional.

## 5. Read the Android 12 source

`nix build .#aosp` gives the Android 12 sources that ATL uses. Read the class there before a change, and copy its behaviour. Do not write the behaviour from memory. A missing class that Android 12 has is often a copy of the Android 12 file.

## 6. Put the fix in the correct place

| What the app needs | Where the fix goes |
|---|---|
| A class or a member of the Android framework | First look for the class in `src/aosp.txt`: the build takes these files from Android 12, and a copy in `src/java` is a duplicate class. To take one more Android 12 file without a change, add its name to `src/aosp.txt`. Else the fix goes to `src/java`, in the package of the Android class. Keep the Android 12 file where possible. A changed class of `android.util`, `android.text`, `android.graphics`, `android.view` or `android.widget` needs a line in `src/aosp-exceptions.txt`. |
| A native method of a framework class | `src/backend`, in the folder of the package, with the AOSP file name. |
| A function of the TV, such as a Tizen library or a service | `src/host`, in Rust. The C++ code calls it through `src/backend/host.h` only. |
| A Tizen library function that `platform` does not have | The `platform` repository: a binding in `tizenforge-sys` with `cargo xtask bindgen` (do not edit its generated source), then a safe function in the crate of that area. Then lock the new `platform` in ATL. |
| The Tizen package of the APK: the manifest, the icon, the banner or the files | The [apk-wrapper](https://github.com/TizenForge/apk-wrapper) repository, branch `main`. ATL and TizenForge System both use this crate. Then lock the new `apk-wrapper` in ATL. |
| The install of an APK on the TV, for example from a store app | The `system` repository (TizenForge System). |
| The ART runtime, or a C library function that the Android libraries need | The `art-standalone` or `bionic-translation` repository. |
| A function that the TV does not have, such as a camera or a modem | No code. Add the member to `tests/apps/gaps.txt` with the reason. |

[Architecture](architecture.md) describes the layout of each part.

## 7. Test and record

1. Add a test that shows the fix in the desktop build. [Rules for a change](testing.md#rules-for-a-change) gives the steps.
2. Run `tests/run app-api` again. Each gap that the fix closes prints `CLOSED`. Delete its line in `gaps.txt`.
3. Build the runtime with `nix build .#default` and install only `io.github.tizenforge.atl.tpk`. The apps share the runtime, so a change of the framework needs no new install of the app.
4. Run the app on the TV again, and repeat from step 2 until it works.
