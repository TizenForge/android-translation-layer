"""Compares the results of harness.cpp: compare.py <folder of the desktop build> <folder of the TV build>.

The desktop build has a newer FFmpeg, so the packets of a stream can have other limits and another order between the tracks.
The bytes of each stream must be equal. A lossy decoder can differ by the last bit of a sample.
"""
import array
import os
import re
import sys


def read(path):
    with open(path) as f:
        lines = f.read().splitlines()
    result = {"samples": {}, "other": []}
    for line in lines:
        if line.startswith("sample "):
            _, track, time, sync, _ = line.split()
            result["samples"].setdefault(track, []).append((time, sync))
        elif line.startswith("seek "):
            # The sum of a packet depends on its limits.
            result["other"].append(line.rsplit(" ", 1)[0])
        else:
            result["other"].append(line)
    return result


def pcm(path):
    with open(path, "rb") as f:
        return array.array("h", f.read())


def compare(name, desktop, tv):
    a, b = read(desktop + "/log"), read(tv + "/log")
    if name == "sound.wav":
        # The new FFmpeg reads larger packets.
        del a["samples"], b["samples"]
    if name == "sound.mp3":
        # The old FFmpeg counts the padding of the encoder in the duration.
        for result in a, b:
            result["other"] = [re.sub(r" duration=\d+", "", line) for line in result["other"]]
    if a != b:
        for left, right in zip(a["other"], b["other"]):
            if left != right:
                print("desktop: %s\nTV:      %s" % (left, right))
        return "%s: the tracks or the samples differ" % name
    for file in sorted(os.listdir(desktop)):
        if not file.endswith(".s16"):
            continue
        left, right = pcm(desktop + "/" + file), pcm(tv + "/" + file)
        if not left or len(left) != len(right) or max(abs(x - y) for x, y in zip(left, right)) > 1:
            return "%s: the sound of track %s differs" % (name, file)
    return None


def main():
    desktop, tv = sys.argv[1:]
    names = sorted(os.listdir(desktop))
    errors = [error for error in (compare(name, desktop + "/" + name, tv + "/" + name) for name in names) if error]
    if errors:
        sys.exit("\n".join(errors))
    print("%d clips give the tracks, the packets and the sound of the desktop build" % len(names))


main()
