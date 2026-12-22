# Real apps for the start check and the API check. The start check needs an APK with x86_64 code or without native code.
{ fetchurl }:
builtins.mapAttrs (name: args: fetchurl (args // { name = "${name}.apk"; })) {
  aptoide = {
    url = "https://pool.apk.aptoide.com/carolyne-silva/cm-aptoidetv-pt-542-72049303-6212d8ef0991eaf05b32f8f0141dadb8.apk";
    hash = "sha256-kRjvjZLeyGKc6ONEC1NsKXXc/cBoriILUEMErZ2ix00=";
  };
  duckduckgo = {
    url = "https://f-droid.org/repo/com.duckduckgo.mobile.android_53060000.apk";
    hash = "sha256-+cVdwTIDvcTB25cNNyL+9ROnyNashbfzhu2sD6a1S+E=";
  };
  fdroid = {
    url = "https://f-droid.org/repo/org.fdroid.fdroid_2000053.apk";
    hash = "sha256-2sVaDRex7ffnKGtIz71wx8UvuzKgCvBixogwpDfEeVk=";
  };
  jellyfin = {
    url = "https://github.com/jellyfin/jellyfin-androidtv/releases/download/v0.20.2/jellyfin-androidtv-v0.20.2-release.apk";
    hash = "sha256-x+LIT5FqQ9hAOxF9ZM/SidD6wW+oYjPpqgas35CslwE=";
  };
  jellyfin-web = {
    url = "https://github.com/jellyfin/jellyfin-android/releases/download/v2.7.3/jellyfin-android-v2.7.3-libre-release.apk";
    hash = "sha256-+fSzq0bMlDTfgRGUwtQ1FBf024OkwaD6zQpmLWlTP38=";
  };
  moonlight = {
    url = "https://github.com/moonlight-stream/moonlight-android/releases/download/v12.2/app-nonRoot-release.apk";
    hash = "sha256-qHH2GQNlOG7zrFcioBbU2gFe4VVWMewlf25dw/SkX+A=";
  };
  newpipe = {
    url = "https://github.com/TeamNewPipe/NewPipe/releases/download/v0.29.3/NewPipe_v0.29.3.apk";
    hash = "sha256-CrK5tRA70xc8tFQPmi/mYNk6RKwXJU59E7JtHY8BIZI=";
  };
  projectivy = {
    url = "https://github.com/spocky/miproja1/releases/download/4.74/ProjectivyLauncher-4.74-c101-xda-release.apk";
    hash = "sha256-dUsT2O2c8S0bQsmcDnnEGmHkUW7DbQcQzj2PYoPlCfw=";
  };
  smarttube = {
    url = "https://github.com/yuliskov/SmartTube/releases/download/32.80s/SmartTube_stable_32.80_armeabi-v7a.apk";
    hash = "sha256-+Q7qN7R0+Ei6N+i/w331qzFReqQeEtDTjhheYjeEiLg=";
  };
  teamviewer-host = {
    url = "https://pool.apk.aptoide.com/appupdater/com-teamviewer-host-market-1527067-72690884-504723b0c3ad36335be4340051101138.apk";
    hash = "sha256-g+1xxpQ0nTIhQsIhWIjg2i+unNkpcTiX9b12BiuxyJE=";
  };
  wholphin = {
    url = "https://github.com/damontecres/Wholphin/releases/download/v1.1.2/Wholphin-armeabi-v7a.apk";
    hash = "sha256-H2UG0PxSdnXvGzQFbBoHT8rXkz/9jAO/GpUMAdbxdW0=";
  };
  xmp = {
    url = "https://f-droid.org/repo/org.helllabs.android.xmp_87.apk";
    hash = "sha256-5SzhQ1lXeeWnXPVJ36SpbocJCdQWWMOKQJeEJ5ZYrgQ=";
  };
}
