"""Writes a weak stub for each JNI function of the framework headers, so that a native method without code writes its
name to the log and gives 0.

Usage: jnistubs.py <folder with the JNI headers> <output.c>
"""

import pathlib
import re
import sys

PROTO = re.compile(r"JNIEXPORT\s+(\w+)\s+JNICALL\s+(Java_\w+)\s*\(([^)]*)\)\s*;", re.S)


def stub(ret, name, params):
    types = [p.strip() for p in params.split(",") if p.strip()]
    args = ", ".join(f"{t} a{i}" for i, t in enumerate(types))
    body = "" if ret == "void" else " return 0;"
    return (
        f"__attribute__((weak)) JNIEXPORT {ret} JNICALL {name}({args})\n"
        f'{{ atltv_stub_called("{name}");{body} }}\n'
    )


def main(headers, out):
    seen = set()
    lines = ['#include <jni.h>', 'void atltv_stub_called(const char *name);', '']
    for header in sorted(pathlib.Path(headers).glob("*.h")):
        for ret, name, params in PROTO.findall(header.read_text()):
            if name not in seen:
                seen.add(name)
                lines.append(stub(ret, name, params))
    pathlib.Path(out).write_text("\n".join(lines))
    print(f"{len(seen)} stubs", file=sys.stderr)


main(*sys.argv[1:])
