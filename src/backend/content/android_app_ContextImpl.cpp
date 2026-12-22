#include "backend.h"

EXPORT void Java_android_app_ContextImpl_native_1updateConfig(JNIEnv *env, jclass, jobject config)
{
	jclass c = env->GetObjectClass(config);
	static const struct {
		const char *name;
		jint value;
	} fields[] = {
		{"screenWidthDp", 960},
		{"screenHeightDp", 540},
		{"smallestScreenWidthDp", 540},
		{"densityDpi", 320},
		{"screenLayout", 0x03 | 0x20},
		{"uiMode", 0x04 | 0x20},
		{"orientation", 2},
		{"touchscreen", 1},
		{"keyboard", 1},
		{"navigation", 2},
		{"navigationHidden", 1},
	};
	for (const auto &f : fields)
		env->SetIntField(config, env->GetFieldID(c, f.name, "I"), f.value);
	// COLOR_MODE_HDR_YES or _NO, with COLOR_MODE_WIDE_COLOR_GAMUT_NO because the windows are sRGB
	jint color_mode = (display_hdr() ? 0x08 : 0x04) | 0x01;
	env->SetIntField(config, env->GetFieldID(c, "colorMode", "I"), color_mode);
	env->DeleteLocalRef(c);
}
