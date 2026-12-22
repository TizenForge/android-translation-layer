# The folder of platform 31 of the Android SDK.
{ androidPkgs, ... }:
let
  sdk =
    (androidPkgs.androidenv.composeAndroidPackages {
      platformVersions = [ "31" ];
      buildToolsVersions = [ ];
    }).androidsdk;
in
"${sdk}/libexec/android-sdk/platforms/android-31"
