#!/usr/bin/env python3
"""Compares the TV functions that ATL uses with the libraries of another TV:

  functions.py <ATL package> <root of a TV that runs ATL> <root of the other TV>

A root is an unpacked firmware or a copy of the system files of a TV. The names come from the undefined symbols and from
the texts of the native code in the package. A text counts when a library of the first TV exports a function with this
name. functions.txt lists the known functions that an older TV does not have, with the effect. Another missing function
or library gives the exit status 1. The libraries of a TV are not public, so CI cannot run this check.
"""

import os
import re
import struct
import sys
import zipfile

NAME = re.compile(rb"[A-Za-z_][A-Za-z0-9_]{2,}")
C_NAME = re.compile(rb"\0([A-Za-z_][A-Za-z0-9_]{2,})(?=\0)")
LIBRARY = re.compile(rb"lib[A-Za-z0-9_+-]+(?:\.[0-9]+)*\.so(?:\.[0-9]+)*")
PT_LOAD, SHT_RELA, SHT_DYNAMIC, SHT_REL, SHT_DYNSYM, DT_NEEDED, R_ARM_RELATIVE = 1, 4, 6, 9, 11, 1, 23


class Elf:
    """A 32-bit little-endian ELF file."""

    def __init__(self, data):
        self.data = data
        program, sections = struct.unpack_from("<II", data, 28)
        size, count, section_size, section_count = struct.unpack_from("<HHHH", data, 42)
        self.segments = [struct.unpack_from("<IIIIIIII", data, program + i * size) for i in range(count)]
        self.sections = [struct.unpack_from("<IIIIIIIIII", data, sections + i * section_size) for i in range(section_count)]
        self.exports, self.imports, self.needed = set(), set(), []
        for _, kind, _, _, offset, length, link, _, _, _ in self.sections:
            if kind == SHT_DYNSYM:
                names = self.sections[link][4]
                for name, value, _, info, _, section in struct.iter_unpack("<IIIBBH", data[offset : offset + length]):
                    if section and info >> 4 in (1, 2, 10):
                        self.exports.add(self.text(names + name))
                    elif not section and info >> 4 == 1:
                        self.imports.add(self.text(names + name))
            elif kind == SHT_DYNAMIC:
                names = self.sections[link][4]
                self.needed += [self.text(names + value) for tag, value in struct.iter_unpack("<II", data[offset : offset + length]) if tag == DT_NEEDED]

    def text(self, offset):
        return self.data[offset : self.data.index(b"\0", offset)].decode()

    def offset(self, address):
        for kind, offset, start, _, size, _, _, _ in self.segments:
            if kind == PT_LOAD and start <= address < start + size:
                return offset + address - start
        return None

    def names(self):
        """The texts that can be the name of a function: a C string, or a pointer and a length as Rust stores a text."""
        found = {name.decode() for name in C_NAME.findall(self.data)}
        for _, kind, _, _, offset, length, _, _, _, _ in self.sections:
            if kind != SHT_REL:
                continue
            for place, info in struct.iter_unpack("<II", self.data[offset : offset + length]):
                at = self.offset(place) if info & 0xFF == R_ARM_RELATIVE else None
                if at is None:
                    continue
                pointer, size = struct.unpack_from("<II", self.data.ljust(at + 8, b"\0"), at)
                start = self.offset(pointer) if 2 < size < 128 else None
                if start is not None and NAME.fullmatch(self.data, start, start + size):
                    found.add(self.data[start : start + size].decode())
        return found


class Tv:
    def __init__(self, root):
        self.root = os.path.abspath(root)
        self.elves = {}

    def resolve(self, path):
        """An absolute link of the copy must resolve inside the copy."""
        for _ in range(16):
            if not os.path.islink(path):
                return path
            target = os.readlink(path)
            path = self.root + target if target.startswith("/") else os.path.join(os.path.dirname(path), target)
        sys.exit(f"{path} is a loop of links")

    def library(self, name):
        if name not in self.elves:
            paths = [self.resolve(os.path.join(self.resolve(os.path.join(self.root, folder)), name)) for folder in ("usr/lib", "lib")]
            path = next((path for path in paths if os.path.isfile(path)), None)
            self.elves[name] = None
            if path:
                with open(path, "rb") as file:
                    data = file.read()
                self.elves[name] = Elf(data) if data[:6] == b"\x7fELF\x01\x01" else None
        return self.elves[name]

    def exports(self, libraries):
        """The functions of the libraries and of all libraries that they need."""
        found, waiting, seen = set(), list(libraries), set()
        while waiting:
            name = waiting.pop()
            if name in seen:
                continue
            seen.add(name)
            if elf := self.library(name):
                found |= elf.exports
                waiting += elf.needed
        return found


def package(path):
    with zipfile.ZipFile(path) as archive:
        for name in archive.namelist():
            data = archive.read(name)
            if data[:6] == b"\x7fELF\x01\x01":
                yield os.path.basename(name), Elf(data)


def known():
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "functions.txt")) as file:
        return dict(line.rstrip("\n").split("\t", 1) for line in file if line.strip())


def main():
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    elves = dict(package(sys.argv[1]))
    if not elves:
        sys.exit(f"{sys.argv[1]} has no native code for the TV")
    works, other = Tv(sys.argv[2]), Tv(sys.argv[3])
    own = set().union(*(elf.exports for elf in elves.values()))
    # A text is the name of a TV function only in a file that looks up functions by name.
    texts = (elf.names() for elf in elves.values() if elf.imports & {"dlsym", "dlvsym"})
    used = set().union(*(elf.imports for elf in elves.values()), *texts) - own
    named = {name.decode() for elf in elves.values() for name in LIBRARY.findall(elf.data)} - set(elves)
    libraries = {name for name in named if works.library(name)}
    functions = used & works.exports(libraries)
    absent = {name for name in libraries if not other.library(name)}
    missing = functions - other.exports(libraries)
    reasons = known()
    new = 0
    for name in sorted(absent) + sorted(missing):
        new += name not in reasons
        print(f"{name}: {reasons.get(name, 'NEW, functions.txt does not name it')}")
    print(f"{len(functions)} functions of {len(libraries)} libraries, {len(missing)} functions and {len(absent)} libraries are absent, {new} are new")
    return 1 if new or not functions else 0


if __name__ == "__main__":
    sys.exit(main())
