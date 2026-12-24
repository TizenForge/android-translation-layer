# Runs ART and the bionic linker for the TV through qemu, with a simulated UEP of Tizen 4 and 5 that refuses code from a file.
# The run without UEP proves that the file mapping stays the first choice.
{ pkgs, nix }:
let
  inherit (nix) tv;
  art = tv.art-standalone;
  cc = "${tv.stdenv.cc}/bin/${tv.stdenv.cc.targetPrefix}cc";
  aot = nix.aot { artRoot = "/opt/usr/apps/io.github.tizenforge.atl/shared/res/art"; };
in
{
  uep =
    pkgs.runCommand "uep"
      {
        nativeBuildInputs = [
          pkgs.jdk17_headless
          pkgs.qemu-user
        ];
      }
      ''
        ${cc} -O1 -fPIC -shared ${./uep/shim.c} -o shim.so
        ${cc} -O1 -fPIC -shared -nostdlib -Wl,--hash-style=both -Wl,-soname,libcode.so ${./uep/code.c} -o libcode.so
        mkdir classes
        javac -nowarn -source 8 -target 8 -d classes ${./uep}/UepTest.java
        java -cp ${nix.tools}/share/java/d8.jar com.android.tools.r8.D8 --min-api 26 --lib ${nix.sdk}/android.jar --output uep-test-classes.jar classes/*.class

        run() {
          mode=$1; shift
          mkdir -p data-$mode/dalvik-cache/arm
          echo "== $mode"
          timeout 300 qemu-arm -E LD_LIBRARY_PATH=${art}/lib/art:${art}/lib/java/dex/art/natives -E LD_PRELOAD=$PWD/shim.so -E BIONIC_LD_LIBRARY_PATH=$PWD -E ANDROID_DATA=$PWD/data-$mode "$@" ${art}/bin/dalvikvm \
            -Xbootclasspath:${aot.bootClassPath} -Xbootclasspath-locations:${aot.bootLocations} -Ximage:${aot.boot}/boot.art \
            -Xnodex2oat -Xnoimage-dex2oat -Xusejit:true -Xjitthreshold:100 -verbose:jit -Xuse-stderr-logger \
            -cp uep-test-classes.jar UepTest $PWD/libcode.so > $mode.out 2> $mode.err || { tail -60 $mode.err; cat $mode.out; exit 1; }
          cat $mode.out
        }
        has() { grep -aq -- "$2" "$1" || { echo "$1 has no line: $2"; tail -60 $mode.err; exit 1; }; }
        results() {
          has $mode.out '^native result 41$'
          has $mode.out '^boot result 500$'
          has $mode.err 'JIT added (osr=false) int UepTest.hot(int)'
          cmp <(grep 'java result' file.out) <(grep 'java result' $mode.out)
        }

        run file
        results
        has file.out '^native code r-xp file$'
        has file.out '^boot code file$'

        run protect -E UEP=protect
        results
        has protect.out '^native code r-xp copy$'

        run all -E UEP=all
        results
        has all.out '^native code r-xp copy$'
        has all.out '^boot code copy$'
        # Without these lines, ART runs without the compiled boot image, and the results stay the same.
        has all.err 'boot.oat runs from a copy'
        has all.err 'The JIT uses a single view'
        grep -a "runs from a copy\|single view\|JIT added" all.err > $out
        echo "the code runs from the file, and from a copy when the TV refuses the file" >> $out
      '';
}
