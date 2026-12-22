# Compares the wrapper of the apk-wrapper crate with the Nix wrapper and the signer of loader. apk-wrapper has the tests of the crate.
{
  pkgs,
  loader,
  apkWrapper,
}:
let
  inherit (pkgs) lib;
  loaderPackages = loader.packages.x86_64-linux;
  atlRoot = "/opt/usr/apps/io.github.tizenforge.atl/shared/res";
  tools = apkWrapper.packages.x86_64-linux.default;
  fixture = "${apkWrapper}/tests/fixtures/v2-v3.apk";
  id = "org.example.Test";
  reference =
    (import ../nix/tv/wrap.nix {
      host = pkgs;
      framework = "/none";
      aot = _: { stamp = _: "none"; };
      apkWrapper = tools;
      inherit atlRoot;
      hostLibrary = "libatl_host.so";
      inherit (loader.lib) nativeApp;
      app = {
        name = "Test & <App>";
        version = "0.0.7";
        package = "org.example.Test";
        apk = fixture;
        iconFromApk = true;
      };
    }).debug;
in
{
  wrapper-compare =
    pkgs.runCommand "wrapper-compare"
      {
        nativeBuildInputs = [
          pkgs.openssl
          pkgs.python3
          pkgs.unzip
          loaderPackages.sign
        ];
      }
      ''
        export PYTHONDONTWRITEBYTECODE=1
        mkdir keys
        convert() {
          openssl pkcs12 -legacy -in ${loader}/nix/sign/certificates/$1.p12 -passin pass:$2 -nodes -out $1.pem
          openssl pkcs8 -topk8 -nocrypt -in $1.pem -outform DER -out keys/$1.key
          openssl crl2pkcs7 -nocrl -certfile $1.pem | openssl pkcs7 -print_certs | csplit -sz -f $1. - '/^subject/' '{1}'
          for i in 0 1; do openssl x509 -in $1.0$i -outform DER -out keys/$1.$i.der; done
        }
        convert author developer
        convert distributor tizenpkcs12passfordsigner

        ${tools}/bin/apk-wrap ${fixture} wrapper.tpk ${loaderPackages.host}/TizenForge.Loader.dll \
          ${loaderPackages.loader}/libtfloader.so ${atlRoot} keys -Xcheck:jni
        unzip -q wrapper.tpk -d wrapper
        tizenforge-sign wrapper.tpk signed.tpk
        unzip -q signed.tpk -d signed
        diff -r wrapper signed

        # Only the crate writes the signatures and the data for an update.
        rm wrapper/{author-signature,signature1}.xml wrapper/shared/res/app/apk.json
        cp -r --no-preserve=mode ${reference}/unsigned reference
        rm reference/shared/res/app/signers.json
        # Only the Nix build adds the license folder of nativeApp.
        rm -rf reference/res/licenses
        python3 -I ${./wrapper-compare.py} {wrapper,reference}/shared/res/app/${id}.apk
        rm {wrapper,reference}/shared/res/app/${id}.apk
        python3 -I -m json.tool --sort-keys wrapper/res/app/session.json > wrapper.json
        python3 -I -m json.tool --sort-keys reference/res/app/session.json > reference.json
        diff wrapper.json reference.json
        rm {wrapper,reference}/res/app/session.json
        diff -r wrapper reference
        touch $out
      '';
}
