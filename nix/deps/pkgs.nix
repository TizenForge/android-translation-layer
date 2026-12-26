{
  flake,
  cross ? true,
  glibcVersion ? "2.24",
}:
import flake.inputs.nixpkgs (
  {
    localSystem = "x86_64-linux";
    config = {
      allowUnfree = true;
      allowUnsupportedSystem = true;
    };
    overlays = [ (import ./overlay.nix { inherit flake glibcVersion; }) ];
  }
  // (
    if !cross then
      { }
    else
      {
        crossSystem = {
          config = "armv7l-unknown-linux-gnueabi";
          gcc = {
            arch = "armv7-a";
            fpu = "neon";
            float = "softfp";
          };
        };
      }
  )
)
