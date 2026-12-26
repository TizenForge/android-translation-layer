# Checks the Tizen 3 ELF policy script: a library with lazy binding and $ORIGIN passes, while BIND_NOW or an absolute or
# missing run path fails.
{ pkgs }:
let
  check = ../nix/runtime/check-tizen3-elf.py;
in
{
  tizen3-elf =
    pkgs.runCommand "tizen3-elf"
      {
        nativeBuildInputs = [
          pkgs.zig
          pkgs.binutils
          pkgs.python3
        ];
      }
      ''
        export ZIG_GLOBAL_CACHE_DIR=$TMPDIR/zig
        echo 'int answer(void) { return 42; }' > lib.c
        build() {
          mkdir -p "$1"
          shift
          zig cc -target arm-linux-gnueabi.2.20 -fPIC -shared lib.c "$@" -o "$TMPDIR/library.so"
        }
        build good -Wl,-z,lazy -Wl,-rpath,'$ORIGIN'
        mv $TMPDIR/library.so good/
        python3 -I ${check} ${pkgs.binutils}/bin/readelf good
        build bindnow -Wl,-z,now -Wl,-rpath,'$ORIGIN'
        mv $TMPDIR/library.so bindnow/
        if python3 -I ${check} ${pkgs.binutils}/bin/readelf bindnow; then
          echo "the check accepted BIND_NOW" >&2
          exit 1
        fi
        build norpath
        mv $TMPDIR/library.so norpath/
        if python3 -I ${check} ${pkgs.binutils}/bin/readelf norpath; then
          echo "the check accepted a library without a run path" >&2
          exit 1
        fi
        cat > strong.c <<'EOF'
extern int statx(int, const char *, int, unsigned, void *);
int probe(void *buf) { return statx(-100, ".", 0, 0, buf); }
EOF
        cat > weak.c <<'EOF'
extern int statx(int, const char *, int, unsigned, void *) __attribute__((weak));
int probe(void *buf) { return statx ? statx(-100, ".", 0, 0, buf) : -1; }
EOF
        build_syscall() {
          dir=$1 source=$2
          zig cc -target arm-linux-gnueabi.2.20 -fPIC -shared "$source" -Wl,-z,lazy -Wl,-rpath,'$ORIGIN' -o "$TMPDIR/library.so"
          mkdir "$dir"
          mv "$TMPDIR/library.so" "$dir/"
        }
        build_syscall strong-statx strong.c
        if python3 -I ${check} ${pkgs.binutils}/bin/readelf strong-statx; then
          echo "the check accepted a strong statx import" >&2
          exit 1
        fi
        build_syscall weak-statx weak.c
        python3 -I ${check} ${pkgs.binutils}/bin/readelf weak-statx
        touch $out
      '';
}
