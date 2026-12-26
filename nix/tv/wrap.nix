# The TPK of one APK. It runs the host of the ATL package with the runtime of that package.
# app.package is the Android package name. The System service refuses an APK with the package name of another wrapper.
# A launcher adds the privileges and the metadata that it needs in app.privileges and app.metadata.
# With app.profile, a profile of ART from a run of the APK, the release build compiles only the methods in the profile.
# The wrapper keeps that profile as app/build.prof, so that the TV can compile with it after an update of the ATL package.
# With app.strictProfile, a profile of another APK version fails the build.
# The attribute debug runs the APK without dex2oat files and with CheckJNI. The attribute checks has the debug build
# and a build with the verify filter, which fails when dex2oat cannot verify a class.
{
  host,
  framework,
  aot,
  apkWrapper,
  nativeApp,
  atlRoot,
  hostLibrary,
  app,
  tizen3 ? false,
  ...
}:
let
  inherit (host) lib;
  inherit (app) name apk;
  # The Tizen package ID is the Android package name, so that an update from each route replaces the installed wrapper.
  id = app.package;
  packageId = id;
  # Other apps can read this folder, as Android lets them read the APK of each app.
  sharedFolder = "shared/res/app";
  appDir = if tizen3 then "/opt/usr/home/owner/apps_rw/${packageId}/${sharedFolder}" else "/opt/usr/apps/${packageId}/${sharedFolder}";
  apkName = "${id}.apk";
  icon = app.icon or null;
  # With app.iconFromApk and without app.icon, the wrapper has the icon that the System service takes from the APK.
  apkIcon = host.runCommand "${id}-icon" { } ''
    mkdir $out
    ${apkWrapper}/bin/apk-icon ${apk} $out/icon.png $out/icon-square.png
  '';
  iconFromApk =
    if icon == null && app.iconFromApk or false && builtins.pathExists "${apkIcon}/icon.png" then
      "${apkIcon}/icon.png"
    else
      null;
  # With the banner as the icon, the launcher can show the app icon from beside it.
  squareIcon = lib.optional (iconFromApk != null && builtins.pathExists "${apkIcon}/icon-square.png") {
    source = "${apkIcon}/icon-square.png";
    target = "shared/res/${id}-icon.png";
  };
  repacked =
    host.runCommand "${id}.apk" { }
      "${host.python3}/bin/python3 -I ${../tools/repack-apk.py} ${apk} $out";
  odex =
    filter:
    (aot { artRoot = "${atlRoot}/art"; }).odex {
      name = id;
      file = repacked;
      location = "${appDir}/${apkName}";
      parent = {
        file = "${framework}/lib/java/dex/android_translation_layer/framework.jar";
        location = "${atlRoot}/atl/framework.jar";
      };
      inherit filter;
      profile = if filter == "speed-profile" then app.profile else null;
      strict = app.strictProfile or false;
    };
  session =
    options:
    host.writeText "session.json" (
      builtins.toJSON {
        apk = "../../${sharedFolder}/${apkName}";
        app_lib = "lib";
        atl_dir = "${atlRoot}/atl";
        art_root = "${atlRoot}/art";
        odex_stamp = (aot { artRoot = "${atlRoot}/art"; }).stamp framework;
        inherit options;
      }
    );
  variant =
    {
      suffix,
      filter,
      options,
    }:
    let
      files =
        host.runCommand "${packageId}-files${suffix}"
          {
            nativeBuildInputs = [
              host.aapt
              host.unzip
              host.libwebp
            ];
          }
          ''
            package=$(aapt2 dump packagename ${apk})
            [ "$package" = ${lib.escapeShellArg app.package} ] || { echo "app.package of ${id} must be $package" >&2; exit 1; }
            mkdir -p $out/app/lib $out/shared
            cp ${repacked} $out/shared/${apkName}
            # The repacked APK has no signing block, and PackageManager gives these signers to other apps.
            ${apkWrapper}/bin/apk-signers ${apk} > $out/shared/signers.json
            cp ${session options} $out/app/session.json
            ${lib.optionalString (app.profile or null != null) "cp ${app.profile} $out/app/build.prof"}
            ${lib.optionalString (
              filter != null
            ) "mkdir $out/shared/oat && cp -r ${odex filter}/arm $out/shared/oat/"}
            unzip -q -j ${apk} 'lib/armeabi-v7a/*' -d $out/app/lib || [ $? = 11 ]
            ${lib.optionalString (icon != null) ''
              unzip -p ${apk} ${lib.escapeShellArg icon} > icon
              ${if lib.hasSuffix ".webp" icon then "dwebp icon -o $out/icon.png" else "cp icon $out/icon.png"}
            ''}
          '';
    in
    nativeApp {
      inherit id name packageId tizen3;
      version = app.version or "1.0.0";
      sharedLibrary = "${atlRoot}/${hostLibrary}";
      # The links that apps open, the USB drives of StorageManager, the network and its proxy, the popups of NotificationManager,
      # the live list of installed apps, the microphone of AudioRecord and the restart by an alarm. Keep this list the same as
      # PRIVILEGES in pack.rs.
      privileges = [
        "alarm.set"
        "appmanager.launch"
        "externalstorage"
        "internet"
        "network.get"
        "notification"
        "packagemanager.info"
        "recorder"
      ]
      ++ app.privileges or [ ];
      metadata = {
        "http://tizenforge.github.io/metadata/apk.package" = app.package;
      }
      // app.metadata or { };
      icon = if icon == null then iconFromApk else "${files}/icon.png";
      extraFiles = [
        {
          source = "${files}/app";
          target = "res/app";
        }
        {
          source = "${files}/shared";
          target = sharedFolder;
        }
      ]
      ++ squareIcon;
    };
  options = app.options or [ ];
  debug = variant {
    suffix = "-debug";
    filter = null;
    options = options ++ [ "-Xcheck:jni" ];
  };
in
variant {
  suffix = "";
  filter = if app.profile or null != null then "speed-profile" else "speed";
  inherit options;
}
// {
  inherit debug;
  checks = {
    inherit debug;
    verify = variant {
      suffix = "-verify";
      filter = "verify";
      inherit options;
    };
  };
}
