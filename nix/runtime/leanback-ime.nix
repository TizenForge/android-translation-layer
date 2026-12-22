# The AOSP Android TV keyboard (LeanbackIME of Android 12, Apache 2.0) as a resource and code APK.
# ATL loads it from the folder of framework-res.apk into the app process as the soft keyboard.
{
  host,
  sdk,
  tools,
  ...
}:
let
  pkgs = host;
  jar = "${sdk}/android.jar";
  d8 = "${tools}/share/java/d8.jar";
  src = pkgs.fetchgit {
    url = "https://android.googlesource.com/platform/packages/inputmethods/LeanbackIME";
    rev = "40b72d02ed2af7d1696cd8903682dcfcd963323c";
    hash = "sha256-4pjlm2G+SYavIIXfxWJgaZ/pdhD0Bc+dWNvrH9Hbjqc=";
  };
in
pkgs.runCommand "leanback-ime.apk"
  {
    nativeBuildInputs = [
      pkgs.jdk17_headless
      pkgs.zip
      pkgs.aapt
    ];
  }
  ''
    mkdir gen classes dex
    aapt2 compile --dir ${src}/res -o res.zip
    aapt2 link --manifest ${src}/AndroidManifest.xml -I ${jar} --java gen --auto-add-overlay -o base.apk res.zip
    javac -source 8 -target 8 -nowarn -bootclasspath ${jar} -d classes $(find ${src}/src gen -name '*.java')
    java -cp ${d8} com.android.tools.r8.D8 --min-api 21 --lib ${jar} --output dex $(find classes -name '*.class')
    (cd dex && zip -q -X ../base.apk classes.dex)
    zip -q -X -j base.apk ${src}/LICENSE
    cp base.apk $out
  ''
