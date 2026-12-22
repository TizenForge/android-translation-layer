# The parts of the x86 desktop build in one folder.
{
  flake,
  host,
  certs,
  desktopParts,
  framework,
  fonts,
  apkWrapper,
  ...
}:
let
  pkgs = host;
in
pkgs.linkFarm "desktop" {
  inherit (desktopParts) backend;
  inherit certs framework fonts;
  installer = apkWrapper;
  bionic = pkgs.bionic-translation;
  mesa = flake.inputs.nixpkgs.legacyPackages.x86_64-linux.mesa;
  art = pkgs.art-standalone;
}
