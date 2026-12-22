# Builds a test APK from a folder with Java sources, and optional res, assets, jni and manifest parts.
{
  pkgs,
  sdk,
  tools,
}:
let
  d8 = "${tools}/share/java/d8.jar";
  jar = "${sdk}/android.jar";
  optional = "${sdk}/optional";
in
{
  name,
  src,
}:
let
  targetSdk =
    if builtins.pathExists (src + "/target-sdk") then
      builtins.fromJSON (builtins.readFile (src + "/target-sdk"))
    else
      29;
  extra =
    file: if builtins.pathExists (src + "/${file}") then builtins.readFile (src + "/${file}") else "";
  testJars = "${optional}/android.test.base.jar:${optional}/android.test.runner.jar";
  libs = "${jar}:${testJars}";
  testLibs = "--lib ${optional}/android.test.base.jar --lib ${optional}/android.test.runner.jar";
  testElements = ''
    <uses-library android:name="android.test.base" android:required="false" />
    <uses-library android:name="android.test.runner" android:required="false" />
  '';
  instrumentation = ''
    <instrumentation android:name="android.test.InstrumentationTestRunner" android:targetPackage="test.conf.${
      builtins.replaceStrings [ "-" ] [ "_" ] name
    }" />
  '';
  manifest = pkgs.writeText "AndroidManifest.xml" ''
    <?xml version="1.0" encoding="utf-8"?>
    <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="test.conf.${
      builtins.replaceStrings [ "-" ] [ "_" ] name
    }">
      <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="${toString targetSdk}" />
      <uses-feature android:name="android.software.leanback" android:required="false" />
      <uses-feature android:name="android.hardware.touchscreen" android:required="false" />
      ${extra "manifest-top.xml"}
      <application ${extra "application-attrs.xml"} android:label="conf-${name}" android:banner="@android:drawable/sym_def_app_icon">
        ${extra "manifest-app.xml"}
        ${testElements}
      </application>
      ${instrumentation}
    </manifest>
  '';
in
pkgs.runCommand "conf-${name}.apk"
  {
    nativeBuildInputs = [
      pkgs.jdk17_headless
      pkgs.zip
      pkgs.aapt
      pkgs.apksigner
    ]
    ++ pkgs.lib.optionals (builtins.pathExists (src + "/assets.sh")) [ pkgs.ffmpeg-headless ]
    ++ pkgs.lib.optionals (builtins.pathExists (src + "/jni")) [
      pkgs.llvmPackages.clang-unwrapped
      pkgs.llvmPackages.lld
    ];
  }
  ''
    mkdir classes dex
    javac -source 8 -target 8 -nowarn -bootclasspath ${libs} -d classes $(find ${src} -name '*.java')
    java -cp ${d8} com.android.tools.r8.D8 --min-api 21 ${testLibs} --lib ${jar} --output dex $(find classes -name '*.class')
    res=""
    if [ -d ${src}/res ]; then
      aapt2 compile --dir ${src}/res -o res.zip
      res=res.zip
    fi
    assets=""
    mkdir assets
    if [ -d ${src}/assets ]; then
      cp -r ${src}/assets/. assets/
    fi
    if [ -f ${src}/assets.sh ]; then
      (cd assets && ANDROID_JAR=${jar} bash ${src}/assets.sh)
    fi
    if [ -n "$(ls -A assets)" ]; then
      assets="-A assets"
    fi
    aapt2 link --manifest ${manifest} -I ${jar} -o base.apk $res $assets
    (cd dex && zip -q -X ../base.apk classes.dex)
    if [ -d ${src}/jni ]; then
      for abi in x86:i686 x86_64:x86_64; do
        mkdir -p lib/''${abi%%:*}
        cflags="--target=''${abi#*:}-linux-android21 -O2 -fPIC -ffreestanding -fno-builtin -fno-stack-protector -nostdlib -shared -fuse-ld=lld -Wl,--hash-style=both"
        printf 'void AAssetManager_open(void){}\nvoid AAsset_getLength(void){}\nvoid AAsset_read(void){}\nvoid AAsset_close(void){}\n' > stub.c
        clang $cflags -Wl,-soname,libandroid.so -o libandroid.so stub.c
        printf 'void AndroidBitmap_getInfo(void){}\nvoid AndroidBitmap_lockPixels(void){}\nvoid AndroidBitmap_unlockPixels(void){}\n' > bitmap.c
        clang $cflags -Wl,-soname,libjnigraphics.so -o libjnigraphics.so bitmap.c
        stubs=""
        for stub in $(find ${src}/jni/stubs -name '*.c' 2>/dev/null); do
          name=lib$(basename $stub .c).so
          clang $cflags -Wl,-soname,$name -o $name $stub
          stubs="$stubs $name"
        done
        clang $cflags -Wl,-soname,libconfnative.so -o lib/''${abi%%:*}/libconfnative.so ${src}/jni/*.c libandroid.so -Wl,--as-needed libjnigraphics.so $stubs
      done
      zip -q -X -r base.apk lib
    fi
    keytool -genkeypair -keystore k.jks -storepass android -keypass android -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname CN=conf >/dev/null 2>&1
    apksigner sign --ks k.jks --ks-pass pass:android --out $out base.apk
  ''
