"""Compares the names, the contents, the storage and the alignment of the files in two APKs.

Usage: wrapper-compare.py <apk> <apk>
"""

import sys
import zipfile


def files(path):
    with zipfile.ZipFile(path) as apk:
        for info in apk.infolist():
            data = info.header_offset + 30 + len(info.filename.encode())
            with open(path, "rb") as raw:
                raw.seek(info.header_offset + 28)
                data += int.from_bytes(raw.read(2), "little")
            stored = info.compress_type == zipfile.ZIP_STORED
            mapped = info.filename == "resources.arsc" or info.filename.endswith(".dex")
            yield info.filename, apk.read(info), stored, not mapped or data % 4 == 0


first, second = (list(files(path)) for path in sys.argv[1:])
if first != second or not all(aligned for *_, aligned in first):
    sys.exit("the APKs are different or not aligned")
