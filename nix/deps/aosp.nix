# The repositories of Android 12 (android-12.0.0_r34) that the runtime uses.
{ pkgs }:
let
  repo =
    path: rev: hash: folders:
    pkgs.fetchgit (
      {
        url = "https://android.googlesource.com/platform/${path}";
        inherit rev hash;
      }
      // pkgs.lib.optionalAttrs (folders != [ ]) { sparseCheckout = folders; }
    );
in
{
  base =
    repo "frameworks/base" "9ea17a554d1cb8c895ac0fa3c1b3513309817d69"
      "sha256-LTCz/jL0kMlWTvcTn8GDHcxQiBmjUyUCNCKfbs1+0g0="
      [
        "core/java"
        "core/jni"
        "core/proto"
        "core/res"
        "data/fonts"
        "data/keyboards"
        "graphics/java"
        "keystore/java"
        "libs/androidfw"
        "libs/hwui"
        "location/java"
        "media/java"
        "native/android"
        "native/graphics/jni"
        "opengl/java"
        "telecomm/java"
        "telephony/java"
        "wifi/java"
      ];
  testing =
    repo "frameworks/base" "9ea17a554d1cb8c895ac0fa3c1b3513309817d69"
      "sha256-xeUQMQ1lhP3X3TsSn9W7HUvdiFoWHrkP3idQECD1MUM="
      [
        "test-base/src"
        "test-runner/src"
      ];
  sax =
    repo "frameworks/base" "9ea17a554d1cb8c895ac0fa3c1b3513309817d69"
      "sha256-qyK3v7Gfc4vDJcZ0MLp/kUSVS/m1NBU4AeU0y1TSFaE="
      [ "sax/java" ];
  jobscheduler =
    repo "frameworks/base" "9ea17a554d1cb8c895ac0fa3c1b3513309817d69"
      "sha256-4jpjuZc6lRptAiHCG63YhZKUN+wxSXed6FnccpA3CMM="
      [ "apex/jobscheduler/framework/java" ];
  media-module =
    repo "frameworks/base" "9ea17a554d1cb8c895ac0fa3c1b3513309817d69"
      "sha256-flx5tuP/hc1Hhl9TT2uhAbRCiMq8vT8fCp+BTziPDHo="
      [
        "apex/media/aidl"
        "apex/media/framework/java"
      ];
  media-provider =
    repo "packages/providers/MediaProvider" "91ebf4ac61664dec477c42a611206c656569d500"
      "sha256-5u0tpmeJLnSd5ss+v5SZFLhgaXDFAZPG6wIBtIBT0D4="
      [ "apex/framework/java" ];
  mime =
    repo "frameworks/base" "9ea17a554d1cb8c895ac0fa3c1b3513309817d69"
      "sha256-a/AfzjCzq/3lpBth9wxBTeNTjtFn6Ic6r/0aLYJ9EDE="
      [ "mime" ];
  mime-support =
    repo "external/mime-support" "08bbb5e1f4b8b4d3f4a15f37b34da4ec2d175c4d"
      "sha256-2tTd3y8NMZldAAUuxj3OEM3WB2LDrK/IfxDcZS/UfNI="
      [ ];
  av =
    repo "frameworks/av" "28c005633b2b3867d403ee0ceb8fded4b319e3ad"
      "sha256-awQGw7QSQJMcpIoAPiA7cIHZjeqHsHUfVY0Kx7GKQW0="
      [
        "camera/ndk"
        "media/libaudioclient"
        "media/ndk"
      ];
  av-aidl =
    repo "frameworks/av" "28c005633b2b3867d403ee0ceb8fded4b319e3ad"
      "sha256-YAc7VbYQFigxSf2+90oPcc12oa4y6hKSfPE5xJbMMuM="
      [ "aidl" ];
  timezone =
    repo "system/timezone" "487eadcce60a59c0102df49efc710b1bc53e6cdc"
      "sha256-Q9z39XQawisQZjCJv6fp6s84PaIliUqEShaSDFjjqzI="
      [ "output_data" ];
  minikin =
    repo "frameworks/minikin" "dc505a70cc8699d614bbf20044d39e1067d6b70c"
      "sha256-KVXl7oQSLFV7mknJsWHWlv6K8EYkxiKm3D8jsa5MSj4="
      [ ];
  modules-utils =
    repo "frameworks/libs/modules-utils" "0b432c61cb185b3cf42eb36658e5e5df8aefdb37"
      "sha256-BxOuOC10rfgkycrS7iHUMhEgh1tRh1Ktr27DVxhOaGQ="
      [ "java" ];
  native =
    repo "frameworks/native" "3e846409f064570d19769748a3050882c29fa999"
      "sha256-FUGa8l2BKvk34Y5ROu4FO+3MnoBtJoq4DMYgn9AXEfg="
      [
        "include"
        "libs"
        "opengl/include/ETC1"
        "opengl/libs/ETC1"
        "vulkan/libvulkan"
      ];
  connectivity =
    repo "packages/modules/Connectivity" "55a737c0b303157a63e397f3f7dd8bfbad964865"
      "sha256-1ly2966l+EecspZzz9RedyzqoEDhTm9+7UZ6kzCiXz8="
      [
        "framework/jni"
        "framework/src"
      ];
  statsd =
    repo "packages/modules/StatsD" "b050b0066bb7002384c8beddefff698e215486a9"
      "sha256-7iYIK8pIRcDe3dDOko7jO6HP9+Xrw+TwfN/RZlkJ+iI="
      [ "framework/java" ];
  libs-net =
    repo "frameworks/libs/net" "92a6b2ff4bb6b70288896b6975d2c3ff3e3a41f4"
      "sha256-hxqc0TqGCuw93vSaZT7dlxynIFM1i8lRrs1o62e7Dp0="
      [ "common" ];
  proto_logging =
    repo "frameworks/proto_logging" "4c13dbcdbd9a8247c02bc48745dbeb1f5fdf4378"
      "sha256-ItzclFuAxurhz7RqKQXtGmxf9d2LbKuMD5BJYbnR2xY="
      [ ];
  syscore =
    repo "system/core" "d7959b58d50b2a0a1f52e0842076660f87c8f5d5"
      "sha256-CQbGQ3TMhQzGJkNlwbZjfVHUoTN8r9yAZhoLk3Sg4zs="
      [
        "libcutils/include"
        "libsync"
        "libsystem"
        "libutils"
      ];
  skia =
    repo "external/skia" "9324b5e46869bd833f87722242b1e78a53f9323a"
      "sha256-qje+jo3Yg/UcUv5DFUmIX+Rz58Un1zJ9HGHpoaG2YXI="
      [ ];
  jpeg =
    repo "external/libjpeg-turbo" "e5a79de25f08a193da7ab14959f1d1cddb87974e"
      "sha256-YpB4RO6XbFoWBRP1M2hPGCwXmFsjYtzTdnX9EhMybQA="
      [ ];
  icu =
    repo "external/icu" "592fc6c865a350b8e1fb31a7845a019968dc7fdb"
      "sha256-YEVIHlYBqNS9ToIXkdQFOfrUczib61grwYGmSSGtQIw="
      [
        "android_icu4j/libcore_bridge"
        "android_icu4j/src/main/java/android/icu/platform"
      ];
  icu-data =
    repo "external/icu" "592fc6c865a350b8e1fb31a7845a019968dc7fdb"
      "sha256-RVY+/nDrQT/tO6Ww11ZShcdj2xjFTJJpDyzPUAsHIjw="
      [ "icu4c/source/stubdata" ];
  sqlite =
    repo "external/sqlite" "734246b3029d245d6e5f9649f36acaf5ed36581d"
      "sha256-bk4rFjSgTw9+QPePurJA1oDZ0MACiMMOFzANr5V7tGE="
      [ "android" ];
  libphonenumber =
    repo "external/libphonenumber" "39fa932907af51ad466adcf6449697b9c05ee3b7"
      "sha256-SSjtJwfPeIgbKlci5UpjvFjb91kuqzQTsz+kLx26d7U="
      [ "repackaged/libphonenumber/src" ];
  tagsoup =
    repo "external/tagsoup" "801e8ee90fbfa8cb146aa09edcea6dc2d1cdd40f"
      "sha256-4eo/vIw0FqC81yfr/u1vInKL3hfFsXn6mNAz3dhdLlQ="
      [ "src" ];
  apache-http =
    repo "external/apache-http" "0ca72fb76c45c13c672e87bdffcf839e3e0c0a61"
      "sha256-/vQeifgCcaKj3HfSjURm47YKXWTdkwinNn1JPtK0Ghs="
      [ "android/src" ];
  libcore =
    repo "libcore" "e5e796352c04ed005d34367fbb737e7c3b300e00"
      "sha256-3D2qYQwN1RWYOLIOZIIjGMjCB0hWfZpkbuf2wLctUXE="
      [
        "dalvik/src/main/java/dalvik/annotation"
        "luni/src/main/java/android/compat"
        "luni/src/main/java/libcore"
      ];
  roboto-fonts =
    repo "external/roboto-fonts" "dd2ef4e2a45f66d26998f9159473385666c60e7b"
      "sha256-hNNkCBuXj6XyjNzPHSesbwPSZVsvD3w1YUjacOes//k="
      [ ];
  noto-fonts =
    repo "external/noto-fonts" "98cf96a665720266a0ef9146a4da1787b07ac262"
      "sha256-j11axz8VVai0us728rG3M9WJKfjTsyOhPglMy+doOgc="
      [
        "cjk"
        "emoji-compat/font"
        "other"
        "other-vf"
      ];
  carrois-gothic-sc =
    repo "external/google-fonts/carrois-gothic-sc" "754cf03e68bae63432c272a221ea9047914403ba"
      "sha256-sjTDpsWcCOnOlHLAOP+/7pJzfPCtZ3fy3M8e0x7E/Rg="
      [ ];
  coming-soon =
    repo "external/google-fonts/coming-soon" "7a0d45598676cc1531b27a72f34037f26907507b"
      "sha256-CVdnjcCCfjQeV0ce3Bwzk3vxZP3A8tVQeXBNZKJU5vM="
      [ ];
  cutive-mono =
    repo "external/google-fonts/cutive-mono" "84157e35ad1bfdb5f859e7d02f3dfd2c5ec6fca4"
      "sha256-zuVpzSc/i2d0UwW5DXBSm6c4q0zqD3V3ZBZrQJmSjgM="
      [ ];
  dancing-script =
    repo "external/google-fonts/dancing-script" "796261983abd3d6bb14f79eccadc1e2dc608bc79"
      "sha256-1DeFtifDqo5tRze4puzgu96BsWvFxPYfQnYI+4Ait0E="
      [ ];
}
