# Real apps for the start check and the API check. The start check needs an APK with x86_64 code or without native code.
{ fetchurl }:
builtins.mapAttrs (name: args: fetchurl (args // { name = "${name}.apk"; })) {
  antennapod = {
    url = "https://f-droid.org/repo/de.danoeh.antennapod_3130095.apk";
    hash = "sha256-YevF5/uoDGceInNj3UO2LuChtXKl3LZlk4d6kTF2W5U=";
  };
  aptoide = {
    url = "https://pool.apk.aptoide.com/carolyne-silva/cm-aptoidetv-pt-542-72049303-6212d8ef0991eaf05b32f8f0141dadb8.apk";
    hash = "sha256-kRjvjZLeyGKc6ONEC1NsKXXc/cBoriILUEMErZ2ix00=";
  };
  auxio = {
    url = "https://f-droid.org/repo/org.oxycblt.auxio_75.apk";
    hash = "sha256-wgU9NsKNvnTeQOrc2JeOyHTEZe0zUrumVdSys2R4C0U=";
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
  just-player = {
    url = "https://f-droid.org/repo/com.brouken.player_2172.apk";
    hash = "sha256-DPQgqM5AHGXFlqVY0q3yN6oMlalEhED1eR8QknQaBQo=";
  };
  kodi = {
    url = "https://f-droid.org/repo/org.xbmc.kodi_2103000.apk";
    hash = "sha256-MMtlFOc55Uvs9yFN0h8vQfEAJ/w/KYX3g+orcGLK8PE=";
  };
  libretube = {
    url = "https://f-droid.org/repo/com.github.libretube_72.apk";
    hash = "sha256-eSseN+e9aibY2hyCamhndGXDM2M8shmCJMyWyEJX1hU=";
  };
  moonlight = {
    url = "https://github.com/moonlight-stream/moonlight-android/releases/download/v12.2/app-nonRoot-release.apk";
    hash = "sha256-qHH2GQNlOG7zrFcioBbU2gFe4VVWMewlf25dw/SkX+A=";
  };
  mpv = {
    url = "https://f-droid.org/repo/is.xyz.mpv_48.apk";
    hash = "sha256-XLoiN7ILo0t56sz705vbWwnSqad0vczuCcpFDqxO3TQ=";
  };
  newpipe = {
    url = "https://github.com/TeamNewPipe/NewPipe/releases/download/v0.29.3/NewPipe_v0.29.3.apk";
    hash = "sha256-CrK5tRA70xc8tFQPmi/mYNk6RKwXJU59E7JtHY8BIZI=";
  };
  next-player = {
    url = "https://f-droid.org/repo/dev.anilbeesetti.nextplayer_78.apk";
    hash = "sha256-FE9CA8ORG9NjivgS+GTaqUgVGvY2zrfMlLE8OGFeicw=";
  };
  nova = {
    url = "https://f-droid.org/repo/org.courville.nova_6040003.apk";
    hash = "sha256-yLBsLVqXw+p7Ewnlc2XvnZISRLrzYCO2N6H/SOSATlw=";
  };
  opensudoku = {
    url = "https://f-droid.org/repo/org.moire.opensudoku_20261215.apk";
    hash = "sha256-cpuHdBX2sEv0CgV+p1Z/PIT73/6YzhHOjqJ2GnkYg2U=";
  };
  ppsspp = {
    url = "https://f-droid.org/repo/org.ppsspp.ppsspp_200000000.apk";
    hash = "sha256-kxYTlgJ4mRL1vNFdNOTIoJwBWdm1JSxbnByTAHPiqPg=";
  };
  projectivy = {
    url = "https://github.com/spocky/miproja1/releases/download/4.74/ProjectivyLauncher-4.74-c101-xda-release.apk";
    hash = "sha256-dUsT2O2c8S0bQsmcDnnEGmHkUW7DbQcQzj2PYoPlCfw=";
  };
  retroarch = {
    url = "https://f-droid.org/repo/com.retroarch_1597175267.apk";
    hash = "sha256-cSD9en8Vt6JgNmqBIsdwcKgLwUvyjTS8YJQ5srUv22Q=";
  };
  smarttube = {
    url = "https://github.com/yuliskov/SmartTube/releases/download/32.80s/SmartTube_stable_32.80_armeabi-v7a.apk";
    hash = "sha256-+Q7qN7R0+Ei6N+i/w331qzFReqQeEtDTjhheYjeEiLg=";
  };
  supertuxkart = {
    url = "https://f-droid.org/repo/org.supertuxkart.stk_312.apk";
    hash = "sha256-tkadKIiXCwyH3wyetHLqfRLzMfV/diPGdpmGIJ6DCi8=";
  };
  teamviewer-host = {
    url = "https://pool.apk.aptoide.com/appupdater/com-teamviewer-host-market-1527067-72690884-504723b0c3ad36335be4340051101138.apk";
    hash = "sha256-g+1xxpQ0nTIhQsIhWIjg2i+unNkpcTiX9b12BiuxyJE=";
  };
  twire = {
    url = "https://f-droid.org/repo/com.perflyst.twire_538.apk";
    hash = "sha256-ZEnXqXYCJONBDnUTpmnP6FPhuH+rdsodG6+JhpCfBP4=";
  };
  wholphin = {
    url = "https://github.com/damontecres/Wholphin/releases/download/v1.1.2/Wholphin-armeabi-v7a.apk";
    hash = "sha256-H2UG0PxSdnXvGzQFbBoHT8rXkz/9jAO/GpUMAdbxdW0=";
  };
  xmp = {
    url = "https://f-droid.org/repo/org.helllabs.android.xmp_87.apk";
    hash = "sha256-5SzhQ1lXeeWnXPVJ36SpbocJCdQWWMOKQJeEJ5ZYrgQ=";
  };
  xtra = {
    url = "https://f-droid.org/repo/com.github.andreyasadchy.xtra_367.apk";
    hash = "sha256-gxHm9grR7OJf3YXyhClmtMLxOMsC0U9VH8YyR8DvrWw=";
  };
}
