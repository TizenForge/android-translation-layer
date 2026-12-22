# Makes the source tree of the parcels, the resources and the input events: the C++ code of Android 12 with core.patch.
# Usage: core-tree.sh <frameworks/base> <frameworks/native> <system/core> <external/icu> <external/sqlite> <packages/modules/Connectivity> <src/backend/core.patch> <output folder>
set -e
base=$1 native=$2 core=$3 icu=$4 sqlite=$5 connectivity=$6 patch=$7 out=$8
rm -rf "$out"
mkdir -p "$out/egl" "$out/gles" "$out/jni" "$out/androidfw" "$out/input/include" "$out/utils" "$out/math" "$out/ndk" "$out/opengl/include" "$out/icu" "$out/ui" "$out/sqlite"
for file in "$base"/core/jni/*.h; do
	# One header is a link to media/jni.
	[ ! -e "$file" ] || cp "$file" "$out/jni"
done
cp -r "$base/core/jni/include" "$out/jni"
for name in \
	android_animation_PropertyValuesHolder android_app_NativeActivity android_content_res_ApkAssets android_database_CursorWindow \
	android_database_SQLiteCommon android_database_SQLiteConnection android_database_SQLiteDebug android_database_SQLiteGlobal \
	android_media_ToneGenerator android_net_LocalSocketImpl \
	android_os_MessageQueue android_os_Parcel android_os_SharedMemory android_os_SystemClock android_os_Trace android_text_AndroidCharacter \
	android_util_AssetManager android_util_CharsetUtils android_util_FileObserver android_util_Process android_util_StringBlock android_util_XmlBlock android_view_InputChannel \
	android_view_InputDevice android_view_InputEventReceiver android_view_InputEventSender android_view_InputQueue android_view_KeyCharacterMap \
	android_view_KeyEvent android_view_MotionEvent android_view_VelocityTracker com_android_internal_util_VirtualRefBasePtr; do
	cp "$base/core/jni/$name.cpp" "$out/jni"
done
cp "$connectivity/framework/jni/android_net_NetworkUtils.cpp" "$out/jni/android_net_NetworkUtils.cpp"
for name in asset_manager configuration input looper native_activity sharedmem system_fonts; do
	cp "$base/native/android/$name.cpp" "$out/ndk"
done
cp "$base"/native/graphics/jni/*.cpp "$base/native/graphics/jni/aassetstreamadaptor.h" "$out/ndk"
cp "$base"/core/jni/android_opengl_GLES*.cpp "$base/core/jni/com_google_android_gles_jni_GLImpl.cpp" "$out/gles"
cp "$base"/core/jni/android_opengl_EGL*.cpp "$base/core/jni/com_google_android_gles_jni_EGLImpl.cpp" "$out/egl"
cp "$base"/core/jni/android/opengl/* "$native/opengl/libs/ETC1/etc1.cpp" "$out/opengl"
cp -r "$native/opengl/include/ETC1" "$out/opengl/include"
for name in JniConstants.h com_android_i18n_timezone_internal_Memory.cpp com_android_i18n_util_Log.cpp; do
	cp "$icu/android_icu4j/libcore_bridge/src/native/$name" "$out/icu"
done
for name in OldPhoneNumberUtils PhoneNumberUtils sqlite3_android; do
	cp "$sqlite/android/$name.cpp" "$out/sqlite"
done
cp "$sqlite"/android/*.h "$out/sqlite"
cp "$base"/libs/androidfw/*.cpp "$out/androidfw"
cp -r "$base/libs/androidfw/include" "$out/androidfw"
cp "$native"/libs/input/*.cpp "$out/input"
cp -r "$native/include/input" "$out/input/include"
cp "$core"/libutils/*.cpp "$core"/libutils/*.h "$out/utils"
cp -rL "$core/libutils/include" "$out/utils"
cp -r "$native/libs/math/include" "$out/math"
cp "$native/libs/ui/Rect.cpp" "$native/libs/ui/Transform.cpp" "$out/ui"
chmod -R u+w "$out"
[ -z "$PRISTINE" ] || exit 0
patch -s -d "$out" -p1 < "$patch"
