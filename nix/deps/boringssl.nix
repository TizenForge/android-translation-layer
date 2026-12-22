# The BoringSSL of Android 12 as static libraries for libjavacrypto. AOSP has the generated assembly, so the build needs no Go or Perl.
{ stdenv, fetchgit }:
let
  platform = if stdenv.hostPlatform.isAarch32 then "arm" else "x86_64";
in
stdenv.mkDerivation {
  pname = "boringssl-android";
  version = "12";
  src = fetchgit {
    url = "https://android.googlesource.com/platform/external/boringssl";
    rev = "160e1757ccacbde7488b145070eca94f2c370de2";
    hash = "sha256-gr8+Ojbpf7zQhIE8ewZMn3Ldu14cLn28sYyTnTQH1rI=";
    sparseCheckout = [
      "linux-arm"
      "linux-x86_64"
      "src/crypto"
      "src/include"
      "src/ssl"
      "src/third_party"
    ];
  };
  makefile = ''
    include sources.mk
    CRYPTO := $(patsubst %,%.o,$(crypto_sources) $(linux_${platform}_sources))
    SSL := $(patsubst %,%.o,$(filter-out %_test.cc,$(wildcard src/ssl/*.cc)))
    FLAGS := -O3 -fPIC -fvisibility=hidden -fno-strict-aliasing -D_XOPEN_SOURCE=700 -DBORINGSSL_IMPLEMENTATION -Isrc/include -Isrc/crypto -Wa,--noexecstack
    all: libcrypto.a libssl.a
    libcrypto.a: $(CRYPTO)
    libssl.a: $(SSL)
    %.a:
    	$(AR) rcs $@ $^
    %.c.o: %.c
    	$(CC) -std=gnu11 $(FLAGS) -c $< -o $@
    %.cc.o: %.cc
    	$(CXX) -std=gnu++14 -fno-exceptions -fno-rtti $(FLAGS) -c $< -o $@
    %.S.o: %.S
    	$(CC) $(FLAGS) -c $< -o $@
  '';
  passAsFile = [ "makefile" ];
  enableParallelBuilding = true;
  postPatch = "cp $makefilePath Makefile";
  installPhase = ''
    runHook preInstall
    install -Dm644 -t $out libcrypto.a libssl.a
    cp -r src/include $out/include
    runHook postInstall
  '';
}
