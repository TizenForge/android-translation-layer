#!/usr/bin/env python3
"""Lists the silent JNI stubs of a backend library: the weak Java_ symbols of nix/tools/jnistubs.py, without the
classes that RegisterNatives binds. Use: devtools/stubs.py $(nix build --print-out-paths .#backend)/lib/libtranslation_layer_main.so"""
import collections
import re
import subprocess
import sys

so = sys.argv[1]
out = subprocess.run(["nm", "-D", "--defined-only", so], capture_output=True, text=True).stdout
weak = sorted({l.split()[-1] for l in out.splitlines() if " W Java_" in l or " V Java_" in l})
# The classes that natives.cpp, the graphics registration and the i18n code bind with RegisterNatives.
registered_prefixes = [
    "android_util_CharsetUtils", "android_os_SystemClock", "android_content_res_AssetManager", "android_content_res_StringBlock",
    "android_content_res_XmlBlock", "android_content_res_ApkAssets", "android_text_AndroidCharacter", "android_view_KeyCharacterMap",
    "android_view_InputDevice", "android_os_Parcel", "android_database_sqlite_SQLiteDebug", "android_os_MessageQueue", "android_os_Trace",
    "android_os_SharedMemory", "com_android_internal_util_VirtualRefBasePtr", "android_view_InputChannel", "android_view_InputEventReceiver",
    "android_view_InputEventSender", "android_view_InputQueue", "android_view_KeyEvent", "android_view_MotionEvent",
    "android_view_VelocityTracker", "android_animation_PropertyValuesHolder", "android_opengl_", "com_google_android_gles_1jni_",
    "android_os_Process", "android_app_NativeActivity", "android_graphics_", "android_util_PathParser",
    "com_android_i18n_", "android_hardware_HardwareBuffer",
]
real = [w for w in weak if not any(w.startswith("Java_" + p) for p in registered_prefixes)]
by = collections.Counter()
for w in real:
    m = re.match(r"Java_((?:[a-z0-9]+_)+)([A-Z][A-Za-z0-9]*(?:_00024[A-Za-z0-9]+)*)_", w)
    by[(m.group(1) + m.group(2)) if m else w] += 1
print(len(weak), "weak", len(real), "after registered classes", file=sys.stderr)
for k, n in by.most_common():
    print(f"{n:4} {k}")
