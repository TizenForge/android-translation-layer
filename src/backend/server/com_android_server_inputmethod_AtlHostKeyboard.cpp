#include "backend_state.h"
#include <string>

namespace {

atltv_keyboard keyboard;
bool available;

std::u16string utf16_of(const char *text)
{
	std::u16string out;
	const auto *s = reinterpret_cast<const unsigned char *>(text);
	while (*s) {
		uint32_t c = *s++;
		int extra = c >= 0xf0 ? 3 : c >= 0xe0 ? 2 : c >= 0xc0 ? 1 : 0;
		if (extra)
			c &= 0x3f >> extra;
		for (; extra && (*s & 0xc0) == 0x80; extra--)
			c = c << 6 | (*s++ & 0x3f);
		if (extra || c > 0x10ffff)
			c = 0xfffd;
		if (c >= 0x10000) {
			out.push_back(char16_t(0xd7c0 + (c >> 10)));
			out.push_back(char16_t(0xdc00 | (c & 0x3ff)));
		} else {
			out.push_back(char16_t(c));
		}
	}
	return out;
}

}

extern "C" void atltv_set_keyboard(const atltv_keyboard *value)
{
	available = value && value->show && value->hide;
	if (available)
		keyboard = *value;
	LOG("keyboard: %s", available ? "the keyboard of the host" : "the input method of the runtime");
}

extern "C" void atltv_keyboard_event(int kind, const char *text, int a, int b)
{
	JNIEnv *env = jni();
	jstring string = nullptr;
	if (text) {
		std::u16string chars = utf16_of(text);
		string = env->NewString(reinterpret_cast<const jchar *>(chars.data()), chars.size());
	}
	jclass cls = find_class(env, "com/android/server/inputmethod/AtlHostKeyboard");
	env->CallStaticVoidMethod(cls, env->GetStaticMethodID(cls, "onHostEvent", "(ILjava/lang/String;II)V"), kind, string, a, b);
	check_uncaught(env, "keyboard event");
	if (string)
		env->DeleteLocalRef(string);
}

EXPORT jboolean Java_com_android_server_inputmethod_AtlHostKeyboard_nativeAvailable(JNIEnv *, jclass) { return available; }

EXPORT void Java_com_android_server_inputmethod_AtlHostKeyboard_nativeShow(JNIEnv *, jclass, jint purpose, jint hints)
{
	if (available)
		keyboard.show(keyboard.ctx, purpose, hints);
}

EXPORT void Java_com_android_server_inputmethod_AtlHostKeyboard_nativeHide(JNIEnv *, jclass)
{
	if (available)
		keyboard.hide(keyboard.ctx);
}

EXPORT void Java_com_android_server_inputmethod_AtlHostKeyboard_nativeCursor(JNIEnv *, jclass, jint x, jint y, jint width, jint height)
{
	if (available && keyboard.cursor)
		keyboard.cursor(keyboard.ctx, x, y, width, height);
}

EXPORT void Java_com_android_server_inputmethod_AtlHostKeyboard_nativeReset(JNIEnv *, jclass)
{
	if (available && keyboard.reset)
		keyboard.reset(keyboard.ctx);
}

EXPORT void Java_com_android_server_inputmethod_AtlHostKeyboard_nativeReturnKey(JNIEnv *, jclass, jint type)
{
	if (available && keyboard.return_key)
		keyboard.return_key(keyboard.ctx, type);
}

EXPORT void Java_com_android_server_inputmethod_AtlHostKeyboard_nativeSurrounding(JNIEnv *env, jclass, jbyteArray text, jint cursor)
{
	if (!available || !keyboard.surrounding)
		return;
	std::string bytes(env->GetArrayLength(text), '\0');
	env->GetByteArrayRegion(text, 0, bytes.size(), reinterpret_cast<jbyte *>(bytes.data()));
	keyboard.surrounding(keyboard.ctx, bytes.c_str(), cursor);
}
