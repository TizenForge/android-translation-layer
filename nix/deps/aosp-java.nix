# The Java sources of the Android 12 classes that src/aosp.txt names, and the framework resources.
# The sources of AIDL interfaces, protocol constants and R classes come from the tools of Android.
{
  flake,
  host,
  aosp,
  tools,
  ...
}:
let
  pkgs = host;
  list = builtins.path {
    name = "aosp.txt";
    path = flake.outPath + "/src/aosp.txt";
  };
  # The interfaces name these parcelables, and their AIDL files are not in frameworks/base/core.
  parcelables = [
    "android.net.IpConfiguration"
    "android.net.LinkAddress"
    "android.net.LinkProperties"
    "android.net.Network"
    "android.net.NetworkCapabilities"
    "android.net.NetworkInfo"
    "android.net.NetworkRequest"
    "android.net.RouteInfo"
    "android.os.PersistableBundle"
    "android.view.Surface"
  ];
  generated = pkgs.runCommand "aosp-generated-java" { nativeBuildInputs = [ pkgs.python3 ]; } ''
    mkdir -p stubs $out/input $out/aidl $out/proto
    for name in ${toString parcelables}; do
      file=stubs/$(echo $name | tr . /).aidl
      mkdir -p $(dirname $file)
      echo "package ''${name%.*}; parcelable ''${name##*.};" > $file
    done
    stubs=$PWD/stubs

    cd ${aosp.base}
    includes="-I$stubs"
    for dir in core graphics media location telephony telecomm wifi keystore; do includes="$includes -I$dir/java"; done
    jobs=${aosp.jobscheduler}/apex/jobscheduler/framework/java
    media=${aosp.media-module}/apex/media/aidl
    includes="$includes -I$jobs -I$media/private -I$media/stable"
    for class in $(sed 's/\.java$//' ${list}); do
      for file in core/java/$class.aidl media/java/$class.aidl location/java/$class.aidl $jobs/$class.aidl $media/private/$class.aidl; do
        if [ -f $file ] && grep -qE '^\s*(oneway\s+)?interface\s' $file; then
          ${tools}/bin/aidl --lang=java $includes -o $out/aidl $file
        fi
      done
    done
    # These types have no Java source, and their AIDL files have no interface.
    for class in DataLoaderParamsParcel DataLoaderType InstallationFileLocation InstallationFileParcel; do
      ${tools}/bin/aidl --lang=java $includes -o $out/aidl core/java/android/content/pm/$class.aidl
    done

    ${tools}/bin/aidl --lang=java --structured -I${aosp.av-aidl}/aidl -o $out/aidl ${aosp.av-aidl}/aidl/android/media/{Interpolator,VolumeShaper}*.aidl

    cd ${aosp.native}/libs/input
    ${tools}/bin/aidl --lang=java --structured -I. -o $out/input android/os/IInputConstants.aidl android/os/BlockUntrustedTouchesMode.aidl
    ${tools}/bin/aidl --lang=java -I. -o $out/input android/os/TouchOcclusionMode.aidl

    cd ${aosp.base}
    python3 -I ${../tools/protogen.py} . $out/proto $(find core/proto/android -name '*.proto')
    mkdir -p $NIX_BUILD_TOP/logging/frameworks
    cd $NIX_BUILD_TOP/logging
    ln -s ${aosp.proto_logging} frameworks/proto_logging
    python3 -I ${../tools/protogen.py} . $out/proto $(find -L frameworks/proto_logging/stats/enums -name '*.proto')
  '';
  resources =
    pkgs.runCommand "framework-res"
      {
        nativeBuildInputs = [
          pkgs.aapt
          pkgs.unzip
        ];
      }
      ''
        mkdir -p $out/java
        cp -r ${aosp.base}/core/res/res res
        chmod -R u+w res
        rm -rf res/*-mcc*

        remote=${aosp.base}/core/res/remote_color_resources_res
        aapt2 compile $remote/values/public.xml $remote/values/colors.xml -o .
        aapt2 link -o remote.apk --manifest ${aosp.base}/core/res/RemoteThemeColorsAndroidManifest.xml values_public.arsc.flat values_colors.arsc.flat
        unzip -q remote.apk resources.arsc
        mv resources.arsc res/raw/remote_views_color_resources.arsc
        cp $remote/symbols.xml res/values/remote_views_color_symbols.xml

        aapt2 compile --dir res -o res.zip
        aapt2 link -x --private-symbols com.android.internal --no-auto-version --auto-add-overlay --enable-sparse-encoding \
          --manifest ${aosp.base}/core/res/AndroidManifest.xml -A ${aosp.base}/core/res/assets \
          --min-sdk-version 31 --target-sdk-version 31 --java $out/java -o $out/framework-res.apk res.zip
      '';
  # The first root that has a class supplies it.
  roots = [
    "${aosp.icu}/android_icu4j/src/main/java"
    "${aosp.icu}/android_icu4j/libcore_bridge/src/java"
    "${generated}/input"
    "${resources}/java"
    "${aosp.libphonenumber}/repackaged/libphonenumber/src"
    "${aosp.libcore}/luni/src/main/java"
    "${aosp.libcore}/dalvik/src/main/java"
    "${aosp.base}/core/java"
    "${aosp.mime}/mime/java"
    "${aosp.sax}/sax/java"
    "${aosp.jobscheduler}/apex/jobscheduler/framework/java"
    "${aosp.media-module}/apex/media/framework/java"
    "${aosp.media-provider}/apex/framework/java"
    "${aosp.connectivity}/framework/src"
    "${aosp.libs-net}/common/framework"
    "${aosp.statsd}/framework/java"
    "${aosp.base}/graphics/java"
    "${aosp.base}/libs/hwui/apex/java"
    "${aosp.modules-utils}/java"
    "${generated}/aidl"
    "${generated}/proto"
    "${aosp.base}/media/java"
    "${aosp.base}/location/java"
    "${aosp.base}/telephony/java"
    "${aosp.base}/keystore/java"
    "${aosp.tagsoup}/src"
    "${aosp.base}/opengl/java"
    "${aosp.apache-http}/android/src"
  ];
in
pkgs.runCommand "aosp-java" { passthru = { inherit generated resources; }; } ''
  mkdir -p $out
  while read -r file; do
    for root in ${toString roots}; do
      if [ -f $root/$file ]; then
        install -Dm644 $root/$file $out/$file
        continue 2
      fi
    done
    echo "no source for $file" >&2
    exit 1
  done < ${list}
''
