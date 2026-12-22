# glibc 2.24 for the cross build: its own headers and the link stubs of zig, so each library needs only functions of
# that version. The TV gives the libraries of glibc at run time, so this package has no code.
{
  lib,
  runCommand,
  buildPackages,
  fetchurl,
  linuxHeaders,
  # nixpkgs for the same platform outside this overlay: its compiler configures the headers.
  plain,
  ...
}:
let
  version = "2.24";
  zig = buildPackages.zig;
  stubs = runCommand "glibc-${version}-stubs" { nativeBuildInputs = [ zig ]; } ''
    export ZIG_GLOBAL_CACHE_DIR=$TMPDIR/zig
    echo 'int main(void) { return 0; }' > main.c
    zig cc -target arm-linux-gnueabi.${version} main.c -o main
    mkdir -p $out
    for file in libc.so.6 libm.so.6 libpthread.so.0 libdl.so.2 librt.so.1 libutil.so.1 libresolv.so.2 libc_nonshared.a crt1.o; do
      cp $(find $ZIG_GLOBAL_CACHE_DIR -name $file | head -1) $out/
    done
    cp $(find $ZIG_GLOBAL_CACHE_DIR -name libld.so.2 | head -1) $out/ld-linux.so.3
  '';
  # The start code of glibc 2.24, which gives __libc_start_main the function that runs the static constructors. Only a
  # program for the TV needs it, and links with "-B${start}". In the glibc package, it would build the compiler again.
  start = runCommand "glibc-${version}-start" { nativeBuildInputs = [ zig ]; } ''
    export ZIG_GLOBAL_CACHE_DIR=$TMPDIR/zig
    echo 'int main(void) { return 0; }' > main.c
    zig cc -target arm-linux-gnueabi.${version} -fPIE -pie main.c -o main
    mkdir -p $out
    cp $(find $ZIG_GLOBAL_CACHE_DIR -name Scrt1.o | head -1) $out/
  '';
  headers = plain.stdenv.mkDerivation {
    pname = "glibc-headers";
    inherit version;
    src = fetchurl {
      url = "mirror://gnu/glibc/glibc-${version}.tar.xz";
      hash = "sha256-mdSj6O/RRNcUiOR49iWHV4wPTh+gtO7UfuPUl16+tdM=";
    };
    depsBuildBuild = [ buildPackages.stdenv.cc ];
    nativeBuildInputs = with buildPackages; [
      bison
      perl
      python3
    ];
    patches = [ ./glibc-2.24.patch ];
    dontConfigure = true;
    buildPhase = ''
      mkdir build && cd build
      ../configure --host=${plain.stdenv.hostPlatform.config} --prefix=$out \
        --with-headers=${linuxHeaders}/include --enable-kernel=3.2 --without-selinux \
        libc_cv_forced_unwind=yes libc_cv_c_cleanup=yes
      make install-headers install-bootstrap-headers=yes
    '';
    dontInstall = true;
    dontFixup = true;
  };
in
runCommand "glibc-${version}"
  {
    pname = "glibc";
    inherit version;
    outputs = [
      "out"
      "bin"
      "dev"
      "static"
      "getent"
      "debug"
    ];
    passthru = plain.glibc.passthru // {
      inherit version headers start stubs;
    };
  }
  ''
    mkdir -p $out/lib $dev $bin/bin $static/lib $getent/bin $debug
    cp -r ${headers}/include $dev/
    chmod -R u+w $dev/include
    # A bootstrap install of the headers has no stubs.h and no lib-names-soft.h, so they come from zig.
    cp -n ${zig}/lib/zig/libc/include/arm-linux-gnu/gnu/stubs.h $dev/include/gnu/
    cp -n ${zig}/lib/zig/libc/include/generic-glibc/gnu/{stubs-soft.h,lib-names-soft.h} $dev/include/gnu/
    for dir in ${linuxHeaders}/include/*; do
      [ -e $dev/include/$(basename $dir) ] || ln -s $dir $dev/include/
    done

    # Programs link against the 2.24 stubs, but the build runs some of them through qemu, so they load a real glibc.
    cp -P ${plain.glibc.out}/lib/*.so.* $out/lib/
    chmod u+w $out/lib/*
    # crti.o and crtn.o do not depend on the glibc version. The Scrt1.o of glibc 2.34 and later gives __libc_start_main
    # no init function, so a program of this build runs no static constructors with the glibc 2.30 of the TV.
    cp ${plain.glibc.out}/lib/{crti.o,crtn.o,Scrt1.o} ${stubs}/libc_nonshared.a $out/lib/
    echo "GROUP ( ${stubs}/libc.so.6 libc_nonshared.a AS_NEEDED ( ${stubs}/ld-linux.so.3 ) )" > $out/lib/libc.so
    for name in m pthread dl rt util resolv; do
      echo "GROUP ( $(ls ${stubs}/lib$name.so.*) )" > $out/lib/lib$name.so
    done
    for name in c m pthread dl rt util resolv; do
      printf '!<arch>\n' > $static/lib/lib$name.a
    done
  ''
