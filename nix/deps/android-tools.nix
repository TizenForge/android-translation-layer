# The AIDL compiler, D8 and the lambda stubs of the Android build tools.
{ host, ... }:
let
  pkgs = host;
in
pkgs.stdenv.mkDerivation {
  pname = "android-build-tools";
  version = "35.0.0";
  src = pkgs.fetchzip {
    url = "https://dl.google.com/android/repository/build-tools_r35_linux.zip";
    hash = "sha256-/qWpYbYNo8/bit/1v09VzCrtFdViXVy6g0kjW/gqvi4=";
  };
  nativeBuildInputs = [ pkgs.autoPatchelfHook ];
  buildInputs = [ pkgs.stdenv.cc.cc.lib ];
  dontStrip = true;
  installPhase = ''
    install -Dm755 -t $out/bin aidl
    install -Dm755 -t $out/lib64 lib64/libc++.so
    install -Dm644 -t $out/share/java lib/d8.jar core-lambda-stubs.jar
  '';
}
