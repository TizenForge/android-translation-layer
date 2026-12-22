# profman of the x86 ART, for the text profile of the framework. ART does not build it by default.
{ host, ... }:
host.art-standalone.overrideAttrs (old: {
  pname = "art-profman";
  buildFlags = [
    "____art_all"
    "profman"
  ];
  # Without -fPIC, the link of profman fails with a copy relocation against a protected vtable of libdexfile.
  env = (old.env or { }) // {
    NIX_CFLAGS_COMPILE = toString (old.env.NIX_CFLAGS_COMPILE or "") + " -fPIC";
  };
  postInstall = (old.postInstall or "") + ''
    install -Dt $out/bin out/host/linux-x86/bin/profman
  '';
})
