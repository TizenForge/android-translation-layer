ATL runs Android apps on the TV. It uses `art-standalone`, `bionic-translation`, the crates of `platform` and `loader`. [README.md](README.md) describes the build, and [docs/testing.md](docs/testing.md) describes `tests/run` and the tools for the TV.

Run a test or a measurement once. Repeat it at most one time, and only to confirm a failure or an unclear result.

The Java tree and the backend tree follow the packages of Android:

- A class that stands in for an Android class keeps its name and package. An own class goes in the Android package whose package-private members it needs. An own system service goes in the package of the service that it replaces. Other own classes go in `android.atl`. Own classes have the prefix `Atl`.
- The JNI code of a class goes in the folder of its package, with the AOSP file name. Code that several packages share goes in a folder for its subsystem. Stand-ins for the C and C++ libraries of Android go in `compat`.
- The code for the TV goes in the Rust crate `src/host`. The repository `apk-wrapper` makes the Tizen package of an APK. Change its crate there.

To test a change of `platform` in `src/host`, use the ignored file `.cargo/config.toml` of [Test a local change](https://github.com/TizenForge/platform#test-a-local-change). `nix build` needs the checkouts by name:

```sh
nix build .#debug --override-input art-standalone ../art-standalone
nix build .#debug --override-input bionic-translation ../bionic-translation
nix build .#debug --override-input platform ../platform --override-input loader ../loader
```
