#!/usr/bin/env bash
# framework-profile.sh <framework.prof>...: merges profiles of framework.jar from `run.sh profile` into
# nix/runtime/framework-profile.txt. The profiles must be for the framework.jar of the current build.
set -euo pipefail
repo=$(cd "$(dirname "$0")/.." && pwd)
profman=$(nix build --no-link --print-out-paths "$repo#profman")/bin/profman
jar=$(nix build --no-link --print-out-paths "$repo#framework")/lib/java/dex/android_translation_layer/framework.jar
out=$repo/nix/runtime/framework-profile.txt
for profile in "$@"; do
  "$profman" --profile-file="$profile" --apk="$jar" --dex-location=framework.jar --dump-classes-and-methods
done | LC_ALL=C sort -u > "$out.new"
mv "$out.new" "$out"
echo "$(wc -l < "$out") lines in $out"
