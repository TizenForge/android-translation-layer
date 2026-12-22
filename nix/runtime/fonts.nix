# The fonts of Android 12. The set for the TV uses the fonts of the TV for CJK, emoji and the scripts that the TV has
# a font for, and fonts.xml names them.
{
  host,
  aosp,
  tvFonts,
  ...
}:
let
  # A regular and a bold weight of each script. The TV fonts lack only rare signs, Arabic presentation forms and
  # punctuation that Roboto has.
  deviceFonts = {
    "zh-Hans" = [ "SamsungOneUISCN-400" ];
    "zh-Hant,zh-Bopo" = [ "SamsungOneUITCN-400" ];
    "ja" = [ "SamsungOneUIJP-400" ];
    "ko" = [ "SamsungOneUIKorean-400" ];
    "und-Zsye" = [ "SamsungColorEmoji" ];
    "und-Arab" = [ "SamsungOneUIArabic-400" "SamsungOneUIArabic-600" ];
    "und-Ethi" = [ "SamsungOneUIEthiopic-450" "SamsungOneUIEthiopic-700" ];
    "und-Hebr" = [ "SamsungOneUIHebrew-400" "SamsungOneUIHebrew-600" ];
    "und-Thai" = [ "SamsungOneUIThai-450" "SamsungOneUIThai-700" ];
    "und-Armn" = [ "SamsungOneUIArmenian-450" "SamsungOneUIArmenian-700" ];
    "und-Geor,und-Geok" = [ "SamsungOneUIGeorgian-450" "SamsungOneUIGeorgian-700" ];
    "und-Deva" = [ "SamsungOneUIDevanagari-450" "SamsungOneUIDevanagari-700" ];
    "und-Gujr" = [ "SamsungOneUIGujarati-400" "SamsungOneUIGujarati-600" ];
    "und-Guru" = [ "SamsungOneUIGurmukhi-400" "SamsungOneUIGurmukhi-600" ];
    "und-Taml" = [ "SamsungOneUITamil-400" "SamsungOneUITamil-600" ];
    "und-Mlym" = [ "SamsungOneUIMalayalam-450" "SamsungOneUIMalayalam-700" ];
    "und-Beng" = [ "SamsungOneUIBangla-450" "SamsungOneUIBangla-700" ];
    "und-Telu" = [ "SamsungOneUITelugu-450" "SamsungOneUITelugu-600" ];
    "und-Knda" = [ "SamsungOneUIKannada-450" "SamsungOneUIKannada-700" ];
    "und-Orya" = [ "SamsungOneUIOdia-450" "SamsungOneUIOdia-600" ];
    "und-Sinh" = [ "SamsungOneUISinhala-400" "SamsungOneUISinhala-600" ];
    "und-Khmr" = [ "SamsungOneUIKhmer-450" "SamsungOneUIKhmer-700" ];
    "und-Laoo" = [ "SamsungOneUILao-450" "SamsungOneUILao-700" ];
    "und-Mymr" = [ "SamsungOneUIMyanmar-450" "SamsungOneUIMyanmar-700" ];
    "und-Olck" = [ "SamsungOneUIOlChiki-450" "SamsungOneUIOlChiki-700" ];
    "und-Tglg" = [ "SamsungOneUITagalog-400" "SamsungOneUITagalog-600" ];
  };
in
host.runCommand "android-fonts" { nativeBuildInputs = [ host.python3 ]; } ''
  mkdir $out
  cp ${aosp.roboto-fonts}/*.ttf $out/
  # AtlBar uses this font, and fonts.xml does not name it.
  cp ${host.lexend}/share/fonts/truetype/lexend/deca/LexendDeca-{Regular,SemiBold}.ttf $out/
  cp ${aosp.noto-fonts}/other/*.?tf ${aosp.noto-fonts}/other-vf/*.ttf $out/
  cp ${aosp.noto-fonts}/emoji-compat/font/NotoColorEmojiCompat.ttf $out/NotoColorEmoji.ttf
  cp ${aosp.noto-fonts}/emoji-compat/font/NotoColorEmojiFlags.ttf $out/
  for repo in ${aosp.carrois-gothic-sc} ${aosp.coming-soon} ${aosp.cutive-mono} ${aosp.dancing-script}; do cp $repo/*.ttf $out/; done
  cp ${aosp.base}/data/fonts/{AndroidClock.ttf,DroidSansMono.ttf,fonts.xml} $out/
  ln -s Roboto-Regular.ttf $out/DroidSans.ttf
  ln -s Roboto-Regular.ttf $out/DroidSans-Bold.ttf
  ${
    if tvFonts then
      "chmod u+w $out/fonts.xml && python3 -I ${../tools/tv-fonts.py} $out/fonts.xml ${host.writeText "device-fonts.json" (builtins.toJSON deviceFonts)} | (cd $out && xargs rm -f)"
    else
      "cp ${aosp.noto-fonts}/cjk/*.ttc $out/"
  }
''
