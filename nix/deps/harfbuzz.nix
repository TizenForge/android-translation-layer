# HarfBuzz without GLib and Graphite2, so that the runtime needs no more libraries than FreeType.
{ pkgs, fpuFlags }:
(pkgs.harfbuzz.override {
  withGraphite2 = false;
  withIntrospection = false;
}).overrideAttrs
  (old: {
    mesonFlags = old.mesonFlags ++ [
      "-Dglib=disabled"
      "-Dgobject=disabled"
      "-Dtests=disabled"
      "-Ddocs=disabled"
      "-Dutilities=disabled"
    ];
    outputs = [
      "out"
      "dev"
    ];
    doCheck = false;
    env = (old.env or { }) // {
      NIX_CFLAGS_COMPILE = toString fpuFlags;
    };
  })
