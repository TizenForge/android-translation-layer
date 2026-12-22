"""Writes the ninja file of one part of the C++ code of Android 12 in the backend.

Usage: backend-ninja.py <jpeg|skia|hwui|core> <x86_64|arm> <output folder> <name>=<path>...

The lists of the source files come from the Android.bp files. The paths are:
  jpeg, skia, minikin, native, syscore   the AOSP repositories
  skia-config  the folder with the configuration of Skia for this host
  art        the source of art-standalone
  hwui       the output of hwui-tree.sh
  tree       the output of core-tree.sh
  backend    src/backend
  av         the source of frameworks/av
  opensles   the source of libopensles-standalone
  sonic      the source of the Sonic library
  generated  the output of gllazy.py
"""

import os
import re
import sys

ARM = "-mfloat-abi=softfp -mfpu=neon"
# The link of backend.nix removes the sections without a user.
SECTIONS = "-ffunction-sections -fdata-sections"
WARNINGS = "-Wall -Wno-unused-parameter -Wno-attributes -Wno-unknown-pragmas -Wno-unused-but-set-variable"
SKIA_INCLUDES = "android codec config core docs effects encode gpu pathops ports private utils".split()

# The parts of libhwui that its Android.bp builds only for a device.
HWUI_DEVICE = """
DeviceInfo.cpp FrameInfo.cpp FrameInfoVisualizer.cpp JankTracker.cpp Layer.cpp LayerUpdateQueue.cpp ProfileData.cpp
ProfileDataContainer.cpp DeferredLayerUpdater.cpp TreeInfo.cpp WebViewFunctorManager.cpp platform.cpp
apex/android_bitmap.cpp apex/android_canvas.cpp apex/jni_runtime.cpp hwui/AnimatedImageThread.cpp
jni/AnimatedImageDrawable.cpp jni/BitmapRegionDecoder.cpp jni/GIFMovie.cpp jni/Movie.cpp jni/MovieImpl.cpp jni/Region.cpp
jni/android_graphics_HardwareRenderer.cpp jni/android_graphics_HardwareRendererObserver.cpp jni/android_graphics_TextureLayer.cpp
pipeline/skia/ATraceMemoryDump.cpp pipeline/skia/LayerDrawable.cpp pipeline/skia/SkiaMemoryTracer.cpp renderstate/RenderState.cpp
renderthread/CacheManager.cpp renderthread/CanvasContext.cpp renderthread/RenderProxy.cpp renderthread/RenderTask.cpp
renderthread/RenderThread.cpp renderthread/TimeLord.cpp thread/CommonPool.cpp utils/HostColorSpace.cpp utils/StringUtils.cpp
""".split()

CORE = {
    "input": """Input InputDevice InputEventLabels InputTransport KeyCharacterMap KeyLayoutMap Keyboard PropertyMap VelocityTracker
        VirtualKeyMap""",
    "androidfw": """ApkAssets Asset AssetDir AssetManager AssetManager2 AssetsProvider AttributeResolution ChunkIterator
        ConfigDescription CursorWindow Idmap LoadedArsc Locale LocaleData PosixUtils ResourceTypes ResourceUtils StreamingZipInflater TypeWrappers
        Util ZipFileRO ZipUtils misc""",
    "utils": """Errors FileMap JenkinsHash LightRefBase Looper Printer RefBase SharedBuffer StopWatch String16 String8 StrongPointer
        SystemClock Threads Timers Tokenizer Trace Unicode VectorImpl misc""",
}


def files(text):
    return re.findall(r'"([^"]+\.(?:cpp|cc|c|S|asm))"', text)


def block(text, start, end):
    start = text.index(start)
    return text[start : text.index(end, start)]


def folder(path):
    return sorted(
        os.path.join(base, name) for base, _, names in os.walk(path) for name in names if name.endswith(".cpp")
    )


class Ninja:
    def __init__(self, out, flags, includes, language="cxx"):
        self.out = out
        self.objects = []
        self.lines = [
            f"flags = {flags} {SECTIONS} {' '.join('-I' + path for path in includes)}",
            "rule compile",
            f"  command = {'$$CXX' if language == 'cxx' else '$$CC'} $flags $extra -MMD -MF $out.d -c $in -o $out",
            "  depfile = $out.d",
            "rule ar",
            "  command = rm -f $out; $$AR crs $out @$out.rsp",
            "  rspfile = $out.rsp",
            "  rspfile_content = $in",
        ]

    def add(self, source, extra="", rule="compile"):
        name = f"{len(self.objects):04}-{os.path.basename(source)}.o"
        self.objects.append(name)
        self.lines.append(f"build {name}: {rule} {source}")
        if extra:
            self.lines.append(f"  extra = {extra}")

    def write(self, archive):
        self.lines.append(f"build {archive}: ar {' '.join(self.objects)}")
        self.lines.append(f"default {archive}")
        os.makedirs(self.out, exist_ok=True)
        with open(f"{self.out}/build.ninja", "w") as file:
            file.write("\n".join(self.lines) + "\n")


def skia_includes(path):
    skia = path["skia"]
    return (
        [path["skia-config"], skia]
        + [f"{skia}/include/{name}" for name in SKIA_INCLUDES]
        + [f"{skia}/client_utils/android", f"{skia}/include", f"{skia}/src/core", f"{skia}/src/image"]
    )


def art_includes(art):
    names = [
        "system/core/include",
        "libbase/include",
        "incfs/util/include",
        "incfs/util",
        "libziparchive/include",
        "libnativehelper/include/nativehelper",
        "libnativehelper/include",
    ]
    return [f"{art}/{name}" for name in names]


def native_includes(native):
    libs = ["arect/include", "nativebase/include", "ui/include", "ui/include_types", "nativewindow/include", "attestation/include"]
    return [f"{native}/libs/{name}" for name in libs] + [f"{native}/include"]


def jpeg(arch, out, path):
    root = path["jpeg"]
    defaults = open(f"{root}/Android.bp").read().split('name: "libjpeg-defaults"')[1]
    sources = files(defaults[: defaults.index("arch:")])
    sources += files(block(defaults, f"\n        {arch}: {{", "\n        },"))
    flags = "-O3 -fPIC -w -fvisibility=hidden -fstrict-aliasing -DWITH_SIMD -DNO_GETENV"
    if arch == "arm":
        ninja = Ninja(out, f"{flags} -DNEON_INTRINSICS -marm {ARM}", [root, f"{root}/simd/arm"], "c")
    else:
        ninja = Ninja(out, flags, [root, f"{root}/simd/nasm"], "c")
        ninja.lines += [
            "rule asm",
            f"  command = nasm -f elf64 -DELF -DPIC -D__x86_64__ -I{root}/simd/nasm/ -I{root}/simd/x86_64/ $in -o $out",
        ]
    for source in sources:
        ninja.add(f"{root}/{source}", rule="asm" if source.endswith(".asm") else "compile")
    ninja.write("libjpeg.a")


def skia(arch, out, path):
    root = path["skia"]
    text = open(f"{root}/Android.bp").read()
    library = block(text, 'name: "libskia",', "// Build libskia with PGO")
    defaults = block(text, 'name: "skia_defaults"', "libskia_renderengine")
    target = library.index("target:")
    sources = files(library[:target]) + files(library[target : library.index("linux_glibc")])
    if arch == "x86_64":
        sources += files(block(defaults, "x86_64:", "],"))
    unused = re.compile(r"src/pdf/|/vk/|Vk|Vulkan|Heif|RawCodec|AHardwareBuffer|vulkan|/mtl/|dawn")
    sources = [source for source in sources if not unused.search(source)] + ["src/pdf/SkDocument_PDF_None.cpp"]
    flags = (
        "-O2 -fPIC -std=c++17 -ffp-contract=off -w -fvisibility=hidden -fno-rtti -fexceptions -DNDEBUG -DSKIA_IMPLEMENTATION=1"
        " -DATRACE_TAG=8 -DSKIA_DLL -D__ANDROID_FRAMEWORK_SKIA -DSK_BUILD_FOR_ANDROID"
        f" -include {path['backend']}/compat/skia_fix.h {ARM if arch == 'arm' else '-mssse3'}"
    )
    includes = [path["jpeg"], f"{path['backend']}/compat"]
    includes += [f"{path['art']}/{name}" for name in ("system/core/include", "system/core/liblog/include", "libbase/include")]
    includes += [path["skia-config"], root]
    includes += [f"{root}/{name}" for name in re.findall(r'"([^"]*/)"', defaults) if "vulkanmem" not in name]
    includes += [f"{root}/include/third_party/skcms"]
    ninja = Ninja(out, flags, includes)
    cpu = {
        "avx": "-mavx",
        "hsw": "-mavx2 -mf16c -mfma -mbmi -mbmi2",
        "skx": "-march=skylake-avx512",
        "sse41": "-msse4.1",
        "sse42": "-msse4.2",
        "ssse3": "-mssse3",
    }
    for source in dict.fromkeys(sources):
        level = re.search(r"SkOpts_(\w+)\.cpp", source)
        ninja.add(f"{root}/{source}", cpu.get(level[1], "") if level else "")
    ninja.write("libskia.a")


def android_flags(arch, path):
    flags = (
        "-O2 -fPIC -std=c++20 -fvisibility=hidden -Wno-template-body -DNDEBUG -DATL_HWUI -DATRACE_TAG=8 -DSK_BUILD_FOR_ANDROID"
        f" -DU_USING_ICU_NAMESPACE=0 -include {path['backend']}/compat/hwui_fix.h"
    )
    return f"{flags} {ARM} -include {path['backend']}/compat/glibc_compat.h" if arch == "arm" else flags


def hwui(arch, out, path):
    root = f"{path['hwui']}/hwui"
    minikin = f"{path['hwui']}/minikin"
    blueprint = open(f"{root}/Android.bp").read()

    def module(name):
        text = block(blueprint, f'name: "{name}"', "\n}\n")
        return files(text[: text.index("target:")])

    sources = module("android_graphics_apex") + module("android_graphics_jni") + module("libhwui_defaults") + HWUI_DEVICE
    includes = [path["jpeg"], f"{path['backend']}/compat", root, f"{root}/jni", f"{root}/apex/include"]
    includes += [f"{path['minikin']}/include"] + skia_includes(path)
    includes += [f"{path['skia']}/src/{name}" for name in "codec effects images utils gpu shaders".split()]
    includes += [f"{path['tree']}/{name}/include" for name in ("androidfw", "utils", "math")] + native_includes(path["native"])
    includes += [f"{path['syscore']}/libsystem/include"] + art_includes(path["art"])
    includes += [
        f"{path['art']}/libnativehelper/{name}" for name in ("include_jni", "header_only_include", "platform_include")
    ]
    ninja = Ninja(out, f"{android_flags(arch, path)} -w -fno-rtti", includes)
    for source in dict.fromkeys(sources):
        ninja.add(f"{root}/{source}", "-DLOG_TAG='\"OpenGLRenderer\"'")
    library = block(open(f"{minikin}/Android.bp").read(), 'name: "libminikin"', "\n}\n")
    for source in dict.fromkeys(files(library)):
        ninja.add(f"{minikin}/{source}", "-DLOG_TAG='\"Minikin\"'")
    ninja.write("libhwui.a")


def core(arch, out, path):
    backend, tree = path["backend"], path["tree"]
    flags = f"{android_flags(arch, path)} {os.environ.get('BACKEND_FLAGS', '')}"
    includes = [path["generated"], f"{path['opensles']}/include", path["sonic"], f"{backend}/compat", backend, f"{tree}/jni", f"{tree}/jni/include", f"{tree}/sqlite"]
    includes += [f"{tree}/{name}/include" for name in ("androidfw", "input", "math", "opengl", "utils")]
    includes += [f"{path['hwui']}/hwui{name}" for name in ("", "/jni", "/apex/include")] + [f"{path['minikin']}/include"]
    includes += skia_includes(path) + native_includes(path["native"])
    includes += [f"{path['syscore']}/libsystem/include"] + art_includes(path["art"])
    ninja = Ninja(out, flags, includes)
    for source in folder(f"{tree}/jni"):
        # The header of the tone generator must come after compat, which has its own AudioTrack.h.
        ninja.add(source, f"-w -include memory -idirafter {path['av']}/media/libaudioclient/include")
    for name, sources in CORE.items():
        for source in sources.split():
            ninja.add(f"{tree}/{name}/{source}.cpp", "-w -DLOG_TAG='\"atl\"'" if name == "androidfw" else "-w -include memory")
    for name in ("ndk", "opengl", "icu", "gles", "ui", "sqlite"):
        extra = {"ndk": " -include ndk_export.h", "gles": " -DGL_GLEXT_PROTOTYPES", "sqlite": " -DSQLITE_ENABLE_ICU"}.get(name, "")
        for source in folder(f"{tree}/{name}"):
            ninja.add(source, f"-w -include memory{extra}")
    for source in folder(f"{tree}/egl"):
        version = {"android_opengl_EGL14.cpp": " -DJAVA_EGL14", "com_google_android_gles_jni_EGLImpl.cpp": " -DJAVA_EGL10"}
        ninja.add(source, f"-w -include memory -include egl/java_egl.h{version.get(os.path.basename(source), '')}")
    ninja.add(f"{path['generated']}/gl_lazy.cpp", "-w")
    ninja.add(f"{path['art']}/incfs/util/map_ptr.cpp", "-w -include memory")
    ninja.add(f"{backend}/aosp/ToneGenerator.cpp", f"-w -include memory -idirafter {path['av']}/media/libaudioclient/include")
    for source in folder(backend):
        if not source.startswith((f"{backend}/hwui/", f"{backend}/aosp/")):
            ninja.add(source, f"-fno-rtti {WARNINGS}")
    ninja.write("libcore.a")


def main():
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    part, arch, out = sys.argv[1:4]
    paths = dict(argument.split("=", 1) for argument in sys.argv[4:])
    {"jpeg": jpeg, "skia": skia, "hwui": hwui, "core": core}[part](arch, out, paths)


main()
