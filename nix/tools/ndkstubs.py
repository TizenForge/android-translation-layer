"""Writes a weak stub for each function of the NDK libraries that the backend can lack, so that a library of an app loads as on Android.

Usage: ndkstubs.py <frameworks/base> <frameworks/native> <frameworks/av> <output.c>

The names come from the lists of the Android libraries. A stub gives the error of its library, or 0 when it has no error type.
"""

import pathlib
import re
import sys

UNSUPPORTED = {"media_status_t": -10002, "camera_status_t": -10001}
VULKAN_ERROR_INCOMPATIBLE_DRIVER = -9


def names(path):
    text = path.read_text()
    text = text[: text.index("local:")] if "local:" in text else text
    return re.findall(r"^\s+(\w+);(.*)$", text, re.M)


def error_functions(folder):
    result = {}
    for header in sorted(folder.rglob("*.h")):
        for kind, name in re.findall(r"^\s*(\w+_status_t)\s+(\w+)\s*\(", header.read_text(), re.M):
            if kind in UNSUPPORTED:
                result[name] = UNSUPPORTED[kind]
    return result


def main(base, native, av, out):
    base, native, av = map(pathlib.Path, (base, native, av))
    errors = error_functions(av / "media/ndk/include") | error_functions(av / "camera/ndk/include")
    keys = dict(re.findall(r'^EXPORT const char\* (\w+) = ("[^"]*");', (av / "media/ndk/NdkMediaFormat.cpp").read_text(), re.M))
    functions = {"eglGetNativeClientBufferANDROID": 0}
    for path in (
        base / "native/android/libandroid.map.txt",
        base / "native/graphics/jni/libjnigraphics.map.txt",
        native / "libs/nativewindow/libnativewindow.map.txt",
        av / "media/ndk/libmediandk.map.txt",
        av / "camera/ndk/libcamera2ndk.map.txt",
    ):
        for name, note in names(path):
            if "apex" not in note and "llndk" not in note and "# var" not in note:
                functions[name] = errors.get(name, 0)
    for name, _ in names(native / "vulkan/libvulkan/libvulkan.map.txt"):
        functions[name] = 0 if name.endswith("ProcAddr") else VULKAN_ERROR_INCOMPATIBLE_DRIVER
    lines = ["#include <stdint.h>", "#define EXPORT __attribute__((weak, visibility(\"default\")))", "void atltv_stub_called(const char *name);"]
    lines += [f"EXPORT const char *{name} = {value};" for name, value in sorted(keys.items())]
    lines += [f'EXPORT intptr_t {name}() {{ atltv_stub_called("{name}"); return {value}; }}' for name, value in sorted(functions.items())]
    pathlib.Path(out).write_text("\n".join(lines) + "\n")


main(*sys.argv[1:])
