# The files of dex2oat for a runtime at "artRoot" on the TV: "boot" is the boot image, "odex" compiles one APK or JAR.
# "parent" is the JAR of the parent class loader. ART accepts the oat file only with this JAR.
# An app always needs "parent": R8 puts stubs of new Android classes in the APK, and without the JAR dex2oat compiles
# the field offsets of the stubs into the app.
# A profile of another APK version gives an odex without code, because dex2oat skips dex files with other checksums.
# odex then compiles with speed, or fails with strict.
# "deviceOptions" are the options of dex2oat for an APK on the TV, where the host compiles with the profile of the user.
# "stamp" names the boot image and the framework JAR that the odex files of an app need. The ATL package and the
# session of a wrapper carry it, and the host ignores the odex files of a wrapper with another stamp.
# "symbols" keeps the ELF symbols and the debug data, which take about half of each oat file. ART does not read them.
{
  host,
  tv,
  artRoot,
  symbols,
  ...
}:
let
  inherit (host) lib;
  art = tv.art-standalone;
  # ART builds the boot class path from the real path of its library folder, and /home is a link to /opt/usr/home.
  bootDir = "${lib.optionalString (lib.hasPrefix "/home/" artRoot) "/opt/usr"}${artRoot}/lib/java/dex/art";
  bootJars = [
    "core-oj"
    "apachehttp"
    "apache-xml"
    "bouncycastle"
    "core-junit"
    "core-libart"
    "junit-runner"
    "okhttp"
    "conscrypt"
  ];
  # The JARs with the dex files stored and aligned, so that dex2oat maps them and puts no copy into the vdex files.
  jars = host.runCommand "atltv-boot-jars" { } ''
    mkdir $out
    for name in ${toString bootJars}; do
      ${host.python3}/bin/python3 -I ${../tools/repack-apk.py} ${art}/lib/java/dex/art/$name-hostdex.jar $out/$name-hostdex.jar
    done
  '';
  jar = name: "${jars}/${name}-hostdex.jar";
  location = name: "${bootDir}/${name}-hostdex.jar";
  # ART does not compare these features with the CPU when it loads an oat file, so the code must run on the CPU of each supported TV.
  features = "-div,-atomic_ldrd_strd,-armv8a";
  target = [
    "--instruction-set=arm"
    "--instruction-set-features=${features}"
  ];
  debugOptions = lib.optionals (!symbols) [
    "--no-generate-debug-info"
    "--strip"
  ];
  dex2oat = "${host.qemu-user}/bin/qemu-arm ${art}/bin/dex2oat ${toString (target ++ debugOptions)} -j$NIX_BUILD_CORES";
  boot = host.runCommand "atltv-boot-image" { } ''
    mkdir -p $out/arm
    ${dex2oat} --runtime-arg -Xms64m --runtime-arg -Xmx1g \
      ${lib.concatMapStringsSep " " (n: "--dex-file=${jar n} --dex-location=${location n}") bootJars} \
      --image=$out/arm/boot.art --oat-file=$out/arm/boot.oat --oat-location=${bootDir}/oat/arm/boot.oat \
      --base=0x70000000 --compiler-filter=speed --image-format=uncompressed > dex2oat.log 2>&1 || { cat dex2oat.log; exit 1; }
  '';
  bootClassPath = lib.concatMapStringsSep ":" jar bootJars;
  bootLocations = lib.concatMapStringsSep ":" location bootJars;
in
{
  inherit
    boot
    jars
    bootClassPath
    bootLocations
    ;
  deviceOptions =
    parent:
    target
    ++ debugOptions
    ++ [
      "-j4"
      "--runtime-arg"
      "-Xbootclasspath:${lib.concatMapStringsSep ":" location bootJars}"
      "--runtime-arg"
      "-Xbootclasspath-locations:${lib.concatMapStringsSep ":" location bootJars}"
      "--boot-image=${bootDir}/oat/boot.art"
      "--class-loader-context=PCL[];PCL[${parent}]"
      "--compiler-filter=speed-profile"
    ];
  stamp =
    framework:
    builtins.substring 0 16 (
      builtins.hashString "sha256" (builtins.unsafeDiscardStringContext "${boot}:${framework}")
    );
  odex =
    {
      name,
      file,
      location,
      parent ? null,
      filter ? "speed",
      profile ? null,
      strict ? false,
    }:
    let
      context =
        if parent == null then
          "--class-loader-context='&'"
        else
          "--class-loader-context='PCL[];PCL[${parent.file}]' --stored-class-loader-context='PCL[];PCL[${parent.location}]'";
    in
    host.runCommand "atltv-odex-${name}" { } ''
      mkdir -p $out/arm
      filter=${filter} profile=
      ${lib.optionalString (profile != null) ''
        if ${host.python3}/bin/python3 -I ${../tools/check-profile.py} ${profile} ${file}; then
          profile=--profile-file=${profile}
        else
          ${
            if strict then
              ''echo "error: the profile is not for this APK of ${name}" >&2; exit 1''
            else
              ''echo "warning: the profile is not for this APK, so dex2oat compiles ${name} with speed" >&2''
          }
          filter=speed
        fi
      ''}
      ${dex2oat} --runtime-arg -Xbootclasspath:${lib.concatMapStringsSep ":" jar bootJars} \
        --runtime-arg -Xbootclasspath-locations:${
          lib.concatMapStringsSep ":" (n: "${bootDir}/${n}-hostdex.jar") bootJars
        } \
        --boot-image=${boot}/boot.art --dex-file=${file} --dex-location=${location} \
        --oat-file=$out/arm/${name}.odex --compiler-filter=$filter $profile ${context} > dex2oat.log 2>&1 || { cat dex2oat.log; exit 1; }
    '';
}
