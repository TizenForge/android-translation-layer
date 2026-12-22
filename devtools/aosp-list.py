"""Checks src/aosp-exceptions.txt: aosp-list.py <frameworks/base> <src folder>.

Each class of the packages must be the Android 12 file (src/aosp.txt) or have a line "<file> <absent|changed>: <reason>".
"""

import pathlib
import sys

PACKAGES = ["util", "text", "graphics", "view", "widget"]


def classes(root):
    files = (f for package in PACKAGES for f in (root / "android" / package).rglob("*.java"))
    return {str(f.relative_to(root)) for f in files if f.name != "package-info.java"}


base, src = map(pathlib.Path, sys.argv[1:])
android = set().union(*(classes(base / root) for root in ("core/java", "graphics/java", "libs/hwui/apex/java")))
own = classes(src / "java")
whole = set((src / "aosp.txt").read_text().split())
reasons = dict(line.split(" ", 1) for line in (src / "aosp-exceptions.txt").read_text().splitlines())

errors = [f"{f} is not the Android 12 file and has no reason" for f in (android | own) - whole - reasons.keys()]
errors += [f"{f} is the Android 12 file and has a reason" for f in reasons.keys() & whole]
errors += [f"{f} is not in Android 12 and not in src/java" for f in reasons.keys() - android - own]
for f, reason in reasons.items():
    kind = reason.split(":")[0]
    if kind not in ("absent", "changed") or (kind == "changed") != (f in own):
        errors.append(f"{f} has the wrong kind '{kind}'")
print("\n".join(sorted(errors)) or f"{len(android & whole)} classes are the Android 12 files, {len(reasons)} have a reason")
sys.exit(bool(errors))
