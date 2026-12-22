"""Checks that an ART profile belongs to an APK.

Usage: check-profile.py <profile> <apk>

The profile holds the CRC32 of each dex file that it covers. dex2oat ignores a dex file with another checksum, so
the profile of an older APK compiles nothing. The exit status is 1 when the profile has no dex file or a dex file that is not in the APK.
"""

import struct
import sys
import zipfile
import zlib

MAGIC = b"pro\x00010\x00"


def entries(profile):
    data = open(profile, "rb").read()
    if data[:8] != MAGIC:
        sys.exit(f"{profile}: not an ART profile of version 010")
    count, _, packed = struct.unpack_from("<BII", data, 8)
    body = zlib.decompress(data[17 : 17 + packed])
    at = 0
    for _ in range(count):
        length, _, _, checksum, _ = struct.unpack_from("<HHIII", body, at)
        key = body[at + 16 : at + 16 + length].decode()
        at += 16 + length
        yield key.partition("!")[2] or "classes.dex", checksum


def main(profile, apk):
    crc = {info.filename: info.CRC for info in zipfile.ZipFile(apk).infolist()}
    found = list(entries(profile))
    wrong = [f"{name} {checksum:08x}" for name, checksum in found if crc.get(name) != checksum]
    if not found or wrong:
        print(f"{profile} does not match {apk}: {', '.join(wrong) or 'no dex files'}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
