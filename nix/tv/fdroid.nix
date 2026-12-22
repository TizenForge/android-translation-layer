# An APK from an F-Droid repository, for the apk argument of lib.wrap. devtools/fdroid.py prints the arguments.
# The file name comes from the index, because it is not always <id>_<versionCode>.apk.
{ fetchurl }:
{
  file,
  sha256,
  repo ? "https://f-droid.org/repo",
}:
fetchurl {
  url = "${repo}/${file}";
  inherit sha256;
}
