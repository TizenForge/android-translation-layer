"""Writes the OpenGL ES functions outside the core of OpenGL ES 2.0 as C++ functions that find the driver function at the first call.

The GL libraries of the TVs do not all export them, so the link must not need them.
It also exports the EGL functions of Android. A function of the same name in ndk/bionic_egl.cpp replaces the weak one.
Usage: gllazy.py <folder with EGL, GLES, GLES2 and GLES3> <libEGL.map.txt of Android> <output file>
"""
import pathlib
import re
import sys

PROTO = re.compile(r"GL_API(?:CALL)?\s+([\w\s*]+?)\s*GL_APIENTRY\s+(\w+)\s*\(([^)]*)\)\s*;", re.S)
# Android has these in its OpenGL ES 1 library. They take the number of elements as one more parameter and ignore it.
BOUNDS = ["glColorPointer", "glNormalPointer", "glTexCoordPointer", "glVertexPointer", "glPointSizePointerOES", "glMatrixIndexPointerOES", "glWeightPointerOES"]
EGL_PROTO = re.compile(r"EGLAPI\s+([\w\s*]+?)\s*EGLAPIENTRY\s+(\w+)\s*\(([^)]*)\)\s*;", re.S)
HEADERS = ["GLES3/gl32.h", "GLES2/gl2ext.h", "GLES/gl.h", "GLES/glext.h"]


def protos(path):
    return {name: (ret.strip(), params.strip()) for ret, name, params in PROTO.findall(path.read_text())}


def wrapper(name, ret, params, linkage="HIDDEN"):
    names = [] if params == "void" else [re.search(r"(\w+)\s*$", p).group(1) for p in params.split(",")]
    call = f"fn({', '.join(names)})"
    body = f"if (fn) {call};" if ret == "void" else f"return fn ? {call} : ({ret})0;"
    return (
        f'extern "C" {linkage} {ret} GL_APIENTRY {name}({params})\n'
        f'{{ static const auto fn = ({ret} (GL_APIENTRY *)({params}))find("{name}"); {body} }}\n'
    )


def bounds(name, params):
    args = ", ".join(re.search(r"(\w+)\s*$", p).group(1) for p in params.split(","))
    return f'extern "C" HIDDEN void GL_APIENTRY {name}Bounds({params}, GLsizei)\n{{ {name}({args}); }}\n'


def egl(include, names):
    exported = set(re.findall(r"^\s+(egl\w+);", pathlib.Path(names).read_text(), re.M)) - {"eglGetNativeClientBufferANDROID"}
    found = {}
    for header in ("EGL/egl.h", "EGL/eglext.h"):
        for ret, name, params in EGL_PROTO.findall((include / header).read_text()):
            if name in exported:
                found[name] = (ret.strip(), params.strip())
    return found


def main(include, names, out):
    include = pathlib.Path(include)
    core = protos(include / "GLES2/gl2.h")
    lazy = {}
    for header in HEADERS:
        for name, proto in protos(include / header).items():
            if name not in core:
                lazy.setdefault(name, proto)
    lines = ["#define GL_GLEXT_PROTOTYPES", "#define EGL_EGLEXT_PROTOTYPES", *(f"#include <{h}>" for h in HEADERS)]
    lines += [
        "#include <EGL/egl.h>",
        "#include <EGL/eglext.h>",
        "#include <dlfcn.h>",
        '#define HIDDEN __attribute__((visibility("hidden")))',
        '#define WEAK __attribute__((visibility("default"), weak))',
        'extern "C" void atltv_stub_called(const char *name);',
        "void *real_egl_symbol(const char *name);",
        "static void *find_egl(const char *name)",
        "{",
        "\tvoid *f = real_egl_symbol(name);",
        "\treturn f ? f : (void *)((decltype(&eglGetProcAddress))real_egl_symbol(\"eglGetProcAddress\"))(name);",
        "}",
        "static void *find(const char *name)",
        "{",
        "\tvoid *f = dlsym(RTLD_DEFAULT, name);",
        "\tif (!f) {",
        '\t\tstatic void *gles1 = dlopen("libGLESv1_CM.so.1", RTLD_LAZY);',
        "\t\tf = gles1 ? dlsym(gles1, name) : nullptr;",
        "\t}",
        "\tif (!f)",
        "\t\tf = (void *)eglGetProcAddress(name);",
        "\tif (!f)",
        "\t\tatltv_stub_called(name);",
        "\treturn f;",
        "}",
        "",
    ]
    lines += [wrapper(name, *lazy[name]) for name in sorted(lazy)]
    lines += [bounds(name, lazy[name][1]) for name in BOUNDS]
    lines += [wrapper(name, *proto, "WEAK").replace("))find(", "))find_egl(") for name, proto in sorted(egl(include, names).items())]
    pathlib.Path(out).write_text("\n".join(lines))
    print(f"{len(lazy)} lazy GL functions", file=sys.stderr)


main(*sys.argv[1:])
