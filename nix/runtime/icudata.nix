# libicudata for the TV with only the data that ART and the backend can use.
# The Java classes android.icu have their own ICU4J data in core-libart, so this library serves only ICU4C.
# ART and the backend do not import the unit, transliterator or rule-based number formats, so these parts go.
{
  host,
  tv,
  aosp,
  ...
}:
let
  icu = tv.icu68;
  major = builtins.head (builtins.splitVersion icu.version);
  # The languages of /usr/share/locale on the TV, and the old ICU names fil, no, iw and in of tl, nb, he and id.
  languages = ''
    af am ar as ast az be bg bn bo bs ca ckb cs cy da de dz el en eo es et eu fa fi fil fr fur ga gd gl gu ha he
    hi hr hu hy ia id ig in is it iw ja ka kk km kn ko kok ks ku ky lo lt lv mai mk ml mn mni mr ms my nb ne nl nn
    no oc or pa pl ps pt ro ru rw sa sat sd si sk sl sq sr sv sw ta te tg th tk tl tr tt ug uk ur uz vi xh yi yo zh zu
  '';
in
tv.runCommandCC "icudata-${icu.version}"
  {
    nativeBuildInputs = [
      host.icu68.dev
      host.python3
    ];
  }
  ''
    full=${aosp.icu-data}/icu4c/source/stubdata/icudt${major}l.dat
    icupkg -l $full | python3 -c '
    import re, sys
    keep = set(sys.argv[1].split())
    for item in sys.stdin.read().split():
        folder, _, name = item.rpartition("/")
        locale = re.fullmatch(r"([a-z]{2,3})(_\w+)?\.res", name)
        if folder in ("unit", "translit", "rbnf") or (locale and name != "res_index.res" and locale[1] not in keep):
            print(item)
    ' "${languages}" > drop.txt
    # icupkg reads a list file only when its name ends in .txt, and it names the items after the output file.
    mkdir small
    icupkg -r drop.txt $full small/icudt${major}l.dat
    genccode -a gcc -e icudt${major} small/icudt${major}l.dat
    mkdir -p $out/lib
    $CC -shared -o $out/lib/libicudata.so.${major} -Wl,-soname,libicudata.so.${major} icudt${major}l_dat.S
  ''
