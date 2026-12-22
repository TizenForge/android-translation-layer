# The APKs of the Android 12 CTS modules for x86.
{ pkgs }:
pkgs.runCommand "android-cts-12"
  {
    nativeBuildInputs = [
      pkgs.cacert
      pkgs.python3
    ];
    outputHashMode = "recursive";
    outputHash = "sha256-DxDSOYgXr4U7M/Ih6B9MoDK4tlsPstkYs+ctQjAtBuQ=";
  }
  ''
    mkdir $out
    python3 ${./fetch-zip.py} https://dl.google.com/dl/android/cts/android-cts-12_r14-linux_x86-x86.zip $out \
      Cts{Animation,Graphics,Text,Util,View,Widget}TestCases.apk CtsWidgetApp.apk TestIme.apk
  ''
