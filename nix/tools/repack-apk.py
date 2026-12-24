"""Writes an APK or JAR without native libraries, with the dex files and resources.arsc stored.

All stored files are aligned to 4 bytes, as zipalign does.

Usage: repack-apk.py <input apk> <output apk>

dex2oat then maps the dex files from the file and does not copy them into the vdex file. The entries keep their
content, so the v1 signature that ATL reads stays valid. The v2 signing block is lost.
"""

import re
import sys
import zipfile

STORED = re.compile(r"classes\d*\.dex|resources\.arsc")
ALIGN = 4


def main(source, target):
    with zipfile.ZipFile(source) as src, zipfile.ZipFile(target, "w") as out:
        for info in src.infolist():
            if info.filename.startswith("lib/"):
                continue
            entry = zipfile.ZipInfo(info.filename, info.date_time)
            entry.external_attr = info.external_attr
            entry.create_system = info.create_system
            if STORED.fullmatch(info.filename):
                entry.compress_type = zipfile.ZIP_STORED
            else:
                entry.compress_type = info.compress_type
            if entry.compress_type == zipfile.ZIP_STORED:
                start = out.fp.tell() + 30 + len(info.filename.encode())
                entry.extra = b"\0" * (-start % ALIGN)
            out.writestr(entry, src.read(info))


if __name__ == "__main__":
    main(*sys.argv[1:])
