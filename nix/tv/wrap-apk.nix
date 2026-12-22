# The wrapper TPK of an APK file, for a caller that has only the APK. See "Wrap an APK" in docs/architecture.md.
# Without package or name, a build reads them from the APK, and the evaluation imports the result.
{
  host,
  wrap,
}:
{
  apk,
  name ? null,
  package ? null,
  icon ? null,
  options ? [ ],
  ...
}@args:
let
  inherit (host) lib;
  badging = lib.importJSON (
    host.runCommand "apk-badging.json" { nativeBuildInputs = [ host.aapt ]; } ''
      aapt2 dump badging ${apk} > badging
      ${host.python3}/bin/python3 -I ${../tools/apk-badging.py} badging > $out
    ''
  );
  apkPackage = if package != null then package else badging.package;
in
wrap (
  args
  // {
    name = if name != null then name else badging.label;
    package = apkPackage;
    inherit icon;
    iconFromApk = icon == null;
    options = [
      "-Xusejit:true"
      "-Xnoimage-dex2oat"
      "-Xmx256m"
      "-Xuse-stderr-logger"
    ]
    ++ options;
  }
)
