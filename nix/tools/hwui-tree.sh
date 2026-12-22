# Makes the source tree of the renderer: hwui and minikin of Android 12, the patch, then the files of the backend.
# Usage: hwui-tree.sh <libs/hwui> <minikin/libs/minikin> <src/backend/hwui> <output folder>
set -e
hwui=$1 minikin=$2 ours=$3 out=$4
rm -rf "$out"
mkdir -p "$out"
cp -r "$hwui" "$out/hwui"
cp -r "$minikin" "$out/minikin"
chmod -R u+w "$out"
rm -rf "$out/hwui/tests"
[ -z "$PRISTINE" ] || exit 0
if [ -f "$ours/hwui.patch" ]; then patch -s -d "$out" -p1 < "$ours/hwui.patch"; fi
(cd "$ours" && find . -name '*.cpp' -o -name '*.h') | while read -r file; do
	mkdir -p "$out/hwui/$(dirname "$file")"
	cp "$ours/$file" "$out/hwui/$file"
done
