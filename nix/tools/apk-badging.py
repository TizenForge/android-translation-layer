"""Writes the package name and the label of an APK as JSON. The argument is the output of aapt2 dump badging.

An app that needs a watch does not start on a TV, so the script refuses it."""

import json
import sys

values = {}
with open(sys.argv[1], encoding="utf-8", errors="replace") as badging:
    for line in badging:
        line = line.rstrip("\n")
        if line.startswith("package: name='"):
            values["package"] = line.split("'")[1]
        elif line.startswith("application-label:'"):
            values["label"] = line[line.index("'") + 1 : line.rindex("'")]
        elif line.strip() == "uses-feature: name='android.hardware.type.watch'":
            sys.exit("the app is for a watch, and it cannot start on a TV")
if "package" not in values:
    sys.exit("aapt2 dump badging shows no package name")
values.setdefault("label", values["package"])
json.dump(values, sys.stdout)
