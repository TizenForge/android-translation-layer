# The Java framework: framework.jar with the Android 12 classes and the classes of ATL, its resources and the test runner.
{
  flake,
  host,
  tv,
  aosp,
  tools,
  aospJava,
  leanbackIme,
  tizenApp,
  ...
}:
let
  pkgs = host;
  source =
    name:
    builtins.path {
      inherit name;
      path = flake.outPath + "/src/${name}";
    };
  # The class jars do not depend on the architecture, and the TV build needs only the ART for ARM.
  core = "${tv.art-standalone}/lib/java";
  jdk = pkgs.jdk17_headless;
  javac = "${jdk}/bin/javac -J-Xmx6g -nowarn -proc:none -parameters -source 1.8 -target 1.8 -encoding UTF-8 -Xmaxerrs 1000 -Xmaxwarns 1 -bootclasspath ${core}/conscrypt_classes.jar:${core}/core-all_classes.jar:${core}/apachehttp_classes.jar:${core}/bouncycastle_classes.jar:${core}/okhttp_classes.jar:${tools}/share/java/core-lambda-stubs.jar";
  d8 = "${jdk}/bin/java -Xmx6g -cp ${tools}/share/java/d8.jar com.android.tools.r8.D8 --release --min-api 28 --lib ${core}/core-all_classes.jar --lib ${core}/conscrypt_classes.jar --lib ${core}/apachehttp_classes.jar --lib ${core}/bouncycastle_classes.jar --lib ${core}/okhttp_classes.jar";
  classes =
    pkgs.runCommand "framework-classes"
      {
        outputs = [
          "out"
          "headers"
        ];
      }
      ''
        mkdir -p $out $headers
        find ${aospJava} ${source "java"} -name '*.java' > files
        ${javac} -d $out -h $headers @files
      '';
  jar =
    name: libs: dir:
    pkgs.runCommand "${name}.jar" { nativeBuildInputs = [ pkgs.zip ]; } ''
      mkdir dex
      (cd ${dir} && find . -name '*.class' -printf '${dir}/%P\n') > files
      ${d8} ${libs} --output dex @files 2> log || { cat log; exit 1; }
      cd dex
      TZ=UTC touch -t 198001010000 classes*.dex
      zip -q -0 -X $out classes*.dex
    '';
  # These classes need android.test.mock, which needs more of the platform than ATL has.
  withoutMocks = pkgs.lib.concatMapStrings (name: " ! -name ${name}.java") [
    "ActivityUnitTestCase"
    "ApplicationTestCase"
    "IsolatedContext"
    "LoaderTestCase"
    "ProviderTestCase"
    "ProviderTestCase2"
    "RenamingDelegatingContext"
    "ServiceTestCase"
  ];
  # libphonenumber reads its metadata as Java resources.
  phoneNumbers = "${aosp.libphonenumber}/repackaged/libphonenumber/src";
  testRunnerSource = builtins.path {
    name = "test-runner";
    path = flake.outPath + "/tests/desktop/runner";
  };
  testRunner = pkgs.runCommand "test-runner-classes" { } ''
    mkdir $out
    find ${testRunnerSource} ${aosp.testing}/test-base/src ${aosp.testing}/test-runner/src -name '*.java'${withoutMocks} > files
    ${javac} -classpath ${classes}:${core}/core-junit_classes.jar:${core}/junit-runner_classes.jar -d $out @files
  '';
in
pkgs.runCommand "android-framework"
  {
    nativeBuildInputs = [
      pkgs.zip
      pkgs.aapt
    ];
    passthru = {
      inherit aospJava classes;
      inherit (classes) headers;
    };
  }
  ''
    dir=$out/lib/java/dex/android_translation_layer
    mkdir -p $dir
    cp ${jar "framework" "" classes} $dir/framework.jar
    chmod u+w $dir/framework.jar
    cp -r --no-preserve=mode ${phoneNumbers} metadata
    (cd metadata && find . -exec touch -d 1980-01-01 {} + && find com/android/i18n/phonenumbers/data -type f | sort | TZ=UTC zip -q -0 -X $dir/framework.jar -@)
    # The commands of frameworks/base/mime/Android.bp make the tables of DefaultMimeMapFactory.
    mkdir res
    minimize() { awk '{gsub(/#.*$/, ""); $1=$1} NF > 1' $1; }
    minimize ${aosp.mime-support}/mime.types > res/debian.mime.types
    minimize ${aosp.mime}/mime/java-res/android.mime.types > res/android.mime.types
    minimize ${aosp.mime}/mime/java-res/vendor.mime.types | awk '{for (i = 1; i <= NF; i++) sub(/^\??/, "?", $i); print}' > res/vendor.mime.types
    touch -d 1980-01-01 res/*
    TZ=UTC zip -q -0 -X $dir/framework.jar res/*
    ${pkgs.python3}/bin/python3 -I ${../tools/repack-apk.py} $dir/framework.jar framework.jar
    mv framework.jar $dir/framework.jar
    cp ${jar "test_runner" "--classpath ${classes}" testRunner} $dir/test_runner.jar
    # The runtime reports 320 dpi (xhdpi), so other densities only add size.
    aapt2 optimize --target-densities xhdpi -o $dir/framework-res.apk ${aospJava.resources}/framework-res.apk
    cp ${leanbackIme} $dir/leanback-ime.apk
    cp ${tizenApp} $dir/tizen-app.apk
  ''
