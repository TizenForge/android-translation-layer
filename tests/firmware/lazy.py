#!/usr/bin/env python3
"""Copies a library without BIND_NOW: lazy.py <library> <copy>. The loader of glibc 2.20, on Tizen 3.0, crashes on a library
with this flag when .rel.dyn and .rel.plt are not adjacent."""

import struct
import sys

PT_DYNAMIC, DT_BIND_NOW, DT_FLAGS, DT_FLAGS_1, DT_DEBUG = 2, 24, 30, 0x6FFFFFFB, 21
CLEAR = {DT_FLAGS: 8, DT_FLAGS_1: 1}

data = bytearray(open(sys.argv[1], "rb").read())
start, count = struct.unpack_from("<I", data, 28)[0], struct.unpack_from("<H", data, 44)[0]
for kind, offset, _, _, length, _, _, _ in (struct.unpack_from("<8I", data, start + 32 * i) for i in range(count)):
    if kind == PT_DYNAMIC:
        for entry in range(offset, offset + length, 8):
            tag, value = struct.unpack_from("<II", data, entry)
            if tag == DT_BIND_NOW:
                struct.pack_into("<I", data, entry, DT_DEBUG)
            elif tag in CLEAR:
                struct.pack_into("<I", data, entry + 4, value & ~CLEAR[tag])
open(sys.argv[2], "wb").write(data)
