#include <GraphicsJNI.h>
#include <hwui/Bitmap.h>
#undef LOG

#include <cstdarg>

#include "backend.h"

/* The WebView runs on the Chromium engine of the TV (EWK) in src/host/src/web. These are its JNI natives and the calls
   into Java, which run on the thread of atltv_main. */

namespace {

std::string system_property(JNIEnv *env, const char *key)
{
	jclass system = find_class(env, "java/lang/System");
	jstring name = env->NewStringUTF(key);
	auto value = static_cast<jstring>(env->CallStaticObjectMethod(system, env->GetStaticMethodID(system, "getProperty", "(Ljava/lang/String;)Ljava/lang/String;"), name));
	env->DeleteLocalRef(name);
	std::string out = value ? utf8_of(env, value) : std::string();
	if (value)
		env->DeleteLocalRef(value);
	return out;
}

bool available(JNIEnv *env)
{
	static int state = 0;
	if (!state) {
		std::string proxy, host = system_property(env, "https.proxyHost");
		if (!host.empty()) {
			std::string port = system_property(env, "https.proxyPort");
			proxy = "http://" + host + ":" + (port.empty() ? "80" : port);
		}
		std::string arguments = system_property(env, "atltv.ewk_args"), hidden = system_property(env, "atltv.ewk_hide");
		state = atltv_web_start(arguments.c_str(), display_density(env), hidden.c_str(), proxy.c_str()) ? 1 : -1;
	}
	return state > 0;
}

atltv_web *web_of(jlong widget) { return ptr<atltv_web>(widget); }

std::u16string utf16_of(JNIEnv *env, jstring value)
{
	if (!value)
		return {};
	std::u16string out(env->GetStringLength(value), u'\0');
	env->GetStringRegion(value, 0, jsize(out.size()), reinterpret_cast<jchar *>(out.data()));
	return out;
}

// Escapes every code unit outside ASCII, so U+0000 and unpaired surrogates reach the script unchanged.
std::string js_quote(const std::u16string &s)
{
	std::string out = "\"";
	for (char16_t c : s) {
		if (c == '"' || c == '\\') {
			out += '\\';
			out += char(c);
		} else if (c < 0x20 || c >= 0x7f) {
			char buf[8];
			snprintf(buf, sizeof(buf), "\\u%04x", unsigned(c));
			out += buf;
		} else
			out += char(c);
	}
	return out + "\"";
}

// NewStringUTF takes modified UTF-8, so a character outside the BMP needs a surrogate pair.
jstring java_string(JNIEnv *env, const std::string &utf8)
{
	std::u16string out;
	for (size_t i = 0; i < utf8.size();) {
		auto byte = uint8_t(utf8[i]);
		int extra = byte >= 0xf0 ? 3 : byte >= 0xe0 ? 2 : byte >= 0xc0 ? 1 : 0;
		uint32_t c = extra ? byte & (0x3f >> extra) : byte;
		size_t end = i + 1 + extra;
		if (end > utf8.size()) {
			out += u'�';
			break;
		}
		for (size_t j = i + 1; j < end; j++)
			c = (c << 6) | (uint8_t(utf8[j]) & 0x3f);
		i = end;
		if (c >= 0x10000) {
			out += char16_t(0xd800 + ((c - 0x10000) >> 10));
			out += char16_t(0xdc00 + ((c - 0x10000) & 0x3ff));
		} else {
			out += char16_t(c);
		}
	}
	return env->NewString(reinterpret_cast<const jchar *>(out.data()), jsize(out.size()));
}

// Runs task with a local reference of the WebView, if Java still has the WebView.
void on_view(void *java, std::function<void(JNIEnv *, jobject)> task)
{
	run_on_main([java, task](JNIEnv *env) {
		jobject view = env->NewLocalRef(static_cast<jweak>(java));
		if (!view)
			return;
		task(env, view);
		env->DeleteLocalRef(view);
	});
}

// An exception stays pending, because it leaves the main loop after the task.
void call_void(JNIEnv *env, jobject view, const char *name, const char *signature, ...)
{
	va_list args;
	va_start(args, signature);
	env->CallVoidMethodV(view, env->GetMethodID(env->GetObjectClass(view), name, signature), args);
	va_end(args);
}

std::vector<std::string> strings_of(JNIEnv *env, jobjectArray array)
{
	std::vector<std::string> values;
	for (jsize i = 0, n = array ? env->GetArrayLength(array) : 0; i < n; i++) {
		auto value = static_cast<jstring>(env->GetObjectArrayElement(array, i));
		values.push_back(value ? utf8_of(env, value) : std::string());
		env->DeleteLocalRef(value);
	}
	return values;
}

std::vector<const char *> pointers_of(const std::vector<std::string> &values)
{
	std::vector<const char *> pointers;
	for (auto &value : values)
		pointers.push_back(value.c_str());
	return pointers;
}

std::vector<uint8_t> bytes_of(JNIEnv *env, jbyteArray array)
{
	std::vector<uint8_t> bytes(array ? env->GetArrayLength(array) : 0);
	if (array)
		env->GetByteArrayRegion(array, 0, jsize(bytes.size()), reinterpret_cast<jbyte *>(bytes.data()));
	return bytes;
}

void copy_pixels(void *target, const uint8_t *pixels, int width, int height)
{
	SkImageInfo info = SkImageInfo::Make(width, height, kBGRA_8888_SkColorType, kPremul_SkAlphaType);
	static_cast<SkBitmap *>(target)->writePixels(SkPixmap(info, pixels, size_t(width) * 4));
}

}

void web_load_changed(void *java, int state, const char *url)
{
	std::string u = url;
	on_view(java, [state, u](JNIEnv *env, jobject view) {
		jstring jurl = java_string(env, u);
		call_void(env, view, "internalLoadChanged", "(ILjava/lang/String;)V", state, jurl);
		env->DeleteLocalRef(jurl);
	});
}

void web_invalidate(void *java)
{
	on_view(java, [](JNIEnv *env, jobject view) { call_void(env, view, "invalidate", "()V"); });
}

void web_unhandled_key(void *java, int code)
{
	on_view(java, [code](JNIEnv *env, jobject view) { call_void(env, view, "internalUnhandledKey", "(I)V", code); });
}

void web_progress(void *java, int percent)
{
	on_view(java, [percent](JNIEnv *env, jobject view) { call_void(env, view, "internalProgress", "(I)V", percent); });
}

void web_text_found(void *java, int count)
{
	on_view(java, [count](JNIEnv *env, jobject view) { call_void(env, view, "internalTextFound", "(I)V", count); });
}

void web_download(void *java, const char *url)
{
	std::string u = url;
	on_view(java, [u](JNIEnv *env, jobject view) {
		jstring jurl = java_string(env, u);
		call_void(env, view, "internalDownload", "(Ljava/lang/String;)V", jurl);
		env->DeleteLocalRef(jurl);
	});
}

void web_history(void *java, const char *const *items, size_t count, int current, bool reload)
{
	std::vector<std::string> values(items, items + count);
	on_view(java, [values, current, reload](JNIEnv *env, jobject view) {
		jobjectArray pages = env->NewObjectArray(jsize(values.size()), find_class(env, "java/lang/String"), nullptr);
		for (size_t i = 0; i < values.size(); i++) {
			jstring value = java_string(env, values[i]);
			env->SetObjectArrayElement(pages, jsize(i), value);
			env->DeleteLocalRef(value);
		}
		call_void(env, view, "internalHistoryChanged", "([Ljava/lang/String;IZ)V", pages, current, (jboolean)reload);
		env->DeleteLocalRef(pages);
	});
}

void web_port_message(void *java, const char *message)
{
	std::string m = message;
	on_view(java, [m](JNIEnv *env, jobject view) {
		jstring jmessage = java_string(env, m);
		call_void(env, view, "internalPortMessage", "(Ljava/lang/String;)V", jmessage);
		env->DeleteLocalRef(jmessage);
	});
}

void web_received_error(void *java, int code, const char *description, const char *url, bool started)
{
	std::string d = description, u = url;
	on_view(java, [code, d, u, started](JNIEnv *env, jobject view) {
		jstring jdescription = java_string(env, d), jurl = java_string(env, u);
		call_void(env, view, "internalReceivedError", "(ILjava/lang/String;Ljava/lang/String;Z)V", code, jdescription, jurl, (jboolean)started);
		env->DeleteLocalRef(jurl);
		env->DeleteLocalRef(jdescription);
	});
}

void web_should_override(void *java, const char *url, const char *method, bool redirect, const atltv_web_question *question)
{
	std::string u = url, m = method;
	run_on_main([java, u, m, redirect, question](JNIEnv *env) {
		atltv_web_question_started(question);
		bool ignore = false;
		if (jobject view = env->NewLocalRef(static_cast<jweak>(java))) {
			jstring jurl = java_string(env, u), jmethod = java_string(env, m);
			ignore = env->CallBooleanMethod(view, env->GetMethodID(env->GetObjectClass(view), "internalShouldOverrideUrlLoading", "(Ljava/lang/String;ZZLjava/lang/String;)Z"), jurl, JNI_TRUE, (jboolean)redirect, jmethod);
			ignore = ignore && !env->ExceptionCheck();
			check_uncaught(env, "WebView.internalShouldOverrideUrlLoading");
			env->DeleteLocalRef(jmethod);
			env->DeleteLocalRef(jurl);
			env->DeleteLocalRef(view);
		}
		atltv_web_question_answer(question, ignore);
	});
}

void web_result(void *callback, const char *value)
{
	if (!callback)
		return;
	std::string v = value;
	run_on_main([callback, v](JNIEnv *env) {
		auto cb = static_cast<jobject>(callback);
		jstring jvalue = java_string(env, v);
		env->CallVoidMethod(cb, env->GetMethodID(find_class(env, "android/webkit/ValueCallback"), "onReceiveValue", "(Ljava/lang/Object;)V"), jvalue);
		check_uncaught(env, "ValueCallback.onReceiveValue");
		env->DeleteLocalRef(jvalue);
		env->DeleteGlobalRef(cb);
	});
}

void web_release(void *java)
{
	run_on_main([java](JNIEnv *env) { env->DeleteWeakGlobalRef(static_cast<jweak>(java)); });
}

void webview_prewarm(JNIEnv *env)
{
	if (system_property(env, "atltv.webview_prewarm") == "true" && available(env))
		atltv_web_prewarm();
}

extern "C" __attribute__((visibility("default"))) int atltv_webview_used() { return atltv_web_used(); }

EXPORT jstring Java_android_webkit_WebView_native_1engineVersion(JNIEnv *env, jclass) { return env->NewStringUTF(atltv_web_engine_version()); }

// The handle is 0 without an engine, and then each call on it does nothing.
EXPORT jlong Java_android_webkit_WebView_native_1create(JNIEnv *env, jobject self)
{
	if (!available(env))
		return 0;
	return handle(atltv_web_create(env->NewWeakGlobalRef(self)));
}

EXPORT void Java_android_webkit_WebView_native_1loadUrl(JNIEnv *env, jobject, jlong widget, jstring url, jstring method, jobjectArray headers, jbyteArray body)
{
	std::string u = utf8_of(env, url), m = utf8_of(env, method);
	std::vector<std::string> values = strings_of(env, headers);
	std::vector<const char *> pointers = pointers_of(values);
	std::vector<uint8_t> bytes = bytes_of(env, body);
	atltv_web_load_url(web_of(widget), u.c_str(), m.c_str(), pointers.data(), pointers.size(), bytes.data(), bytes.size());
}

EXPORT void Java_android_webkit_WebView_native_1setSettings(JNIEnv *env, jobject, jlong widget, jstring user_agent, jboolean javascript, jboolean overview)
{
	atltv_web_set_settings(web_of(widget), utf8_of(env, user_agent).c_str(), javascript, overview);
}

EXPORT void Java_android_webkit_WebView_native_1go(JNIEnv *, jobject, jlong widget, jint steps) { atltv_web_go(web_of(widget), steps); }

EXPORT void Java_android_webkit_WebView_native_1reload(JNIEnv *, jobject, jlong widget) { atltv_web_reload(web_of(widget)); }

EXPORT void Java_android_webkit_WebView_native_1stop(JNIEnv *, jobject, jlong widget) { atltv_web_stop(web_of(widget)); }

EXPORT void Java_android_webkit_WebView_native_1find(JNIEnv *env, jobject, jlong widget, jstring text, jboolean forward)
{
	atltv_web_find(web_of(widget), text ? utf8_of(env, text).c_str() : "", forward);
}

EXPORT void Java_android_webkit_WebView_native_1setCookiePolicy(JNIEnv *, jclass, jint policy)
{
	atltv_web_set_cookie_policy(policy);
}

EXPORT void Java_android_webkit_WebView_native_1clearCookies(JNIEnv *, jclass)
{
	atltv_web_clear_cookies();
}

EXPORT void Java_android_webkit_WebView_native_1clearCache(JNIEnv *, jclass) { atltv_web_clear_cache(); }

EXPORT void Java_android_webkit_WebView_native_1clearFormData(JNIEnv *, jclass) { atltv_web_clear_form_data(); }

EXPORT void Java_android_webkit_WebView_native_1clearHistory(JNIEnv *, jobject, jlong widget) { atltv_web_clear_history(web_of(widget)); }

EXPORT void Java_android_webkit_WebView_native_1pauseTimers(JNIEnv *, jclass, jboolean paused) { atltv_web_pause_timers(paused); }

EXPORT void Java_android_webkit_WebView_native_1loadDataWithBaseURL(JNIEnv *env, jobject, jlong widget, jstring base_url, jstring data, jstring mime_type, jstring)
{
	std::string base = utf8_of(env, base_url), html = utf8_of(env, data), mime = utf8_of(env, mime_type);
	atltv_web_load_data(web_of(widget), base.c_str(), reinterpret_cast<const uint8_t *>(html.data()), html.size(), mime.c_str());
}

EXPORT void Java_android_webkit_WebView_native_1setBridgeScript(JNIEnv *env, jobject, jlong widget, jstring script)
{
	atltv_web_set_bridge_script(web_of(widget), utf8_of(env, script).c_str());
}

EXPORT jlong Java_android_webkit_WebView_native_1nextBridgeCall(JNIEnv *, jclass) { return handle(atltv_web_next_bridge_call()); }

EXPORT jobject Java_android_webkit_WebView_native_1bridgeView(JNIEnv *env, jclass, jlong call)
{
	return env->NewLocalRef(static_cast<jweak>(atltv_web_bridge_view(ptr<atltv_web_bridge_call>(call))));
}

EXPORT jstring Java_android_webkit_WebView_native_1bridgeMessage(JNIEnv *env, jclass, jlong call)
{
	const char *message = atltv_web_bridge_message(ptr<atltv_web_bridge_call>(call));
	return message ? java_string(env, message) : nullptr;
}

EXPORT void Java_android_webkit_WebView_native_1bridgeReply(JNIEnv *env, jclass, jlong call, jstring reply)
{
	atltv_web_bridge_reply(ptr<atltv_web_bridge_call>(call), reply ? utf8_of(env, reply).c_str() : nullptr);
}

EXPORT void Java_android_webkit_WebView_native_1evaluateJavascript(JNIEnv *env, jobject, jlong widget, jstring script, jobject callback)
{
	// EWK gives the result as a plain string; Android gives JSON.
	std::string wrapped = "(function(){try{var j=JSON.stringify((0,eval)(" + js_quote(utf16_of(env, script)) + "));return j===undefined?'null':j;}catch(e){return 'null';}})()";
	atltv_web_evaluate(web_of(widget), wrapped.c_str(), callback ? env->NewGlobalRef(callback) : nullptr);
}

EXPORT void Java_android_webkit_WebView_native_1setFrames(JNIEnv *, jobject, jlong widget, jboolean on) { atltv_web_set_frames(web_of(widget), on); }

EXPORT jlong Java_android_webkit_WebView_native_1frameSize(JNIEnv *, jobject, jlong widget, jint width, jint height)
{
	return atltv_web_frame_size(web_of(widget), width, height);
}

EXPORT void Java_android_webkit_WebView_native_1copyFrame(JNIEnv *env, jobject, jlong widget, jobject bitmap)
{
	SkBitmap target;
	GraphicsJNI::getNativeBitmap(env, bitmap)->getSkBitmap(&target);
	atltv_web_copy_frame(web_of(widget), copy_pixels, &target);
	GraphicsJNI::getNativeBitmap(env, bitmap)->notifyPixelsChanged();
}

EXPORT void Java_android_webkit_WebView_native_1destroy(JNIEnv *, jobject, jlong widget) { atltv_web_forget(web_of(widget)); }

EXPORT jboolean Java_android_webkit_WebView_native_1sendKey(JNIEnv *, jobject, jlong widget, jint code, jboolean down, jint unicode)
{
	return atltv_web_send_key(web_of(widget), code, down, unicode);
}

EXPORT void Java_android_webkit_WebView_native_1setOverride(JNIEnv *, jobject, jlong widget, jboolean on) { atltv_web_set_override(web_of(widget), on); }

EXPORT void Java_android_webkit_WebView_native_1setIntercept(JNIEnv *, jobject, jlong widget, jboolean on) { atltv_web_set_intercept(web_of(widget), on); }

EXPORT jlong Java_android_webkit_WebView_native_1nextIntercept(JNIEnv *, jclass) { return handle(atltv_web_next_intercept()); }

EXPORT jobject Java_android_webkit_WebView_native_1interceptView(JNIEnv *env, jclass, jlong request)
{
	return env->NewLocalRef(static_cast<jweak>(atltv_web_intercept_view(ptr<atltv_web_intercept>(request))));
}

EXPORT jstring Java_android_webkit_WebView_native_1interceptUrl(JNIEnv *env, jclass, jlong request)
{
	return java_string(env, atltv_web_intercept_url(ptr<atltv_web_intercept>(request)));
}

EXPORT jstring Java_android_webkit_WebView_native_1interceptMethod(JNIEnv *env, jclass, jlong request)
{
	return java_string(env, atltv_web_intercept_method(ptr<atltv_web_intercept>(request)));
}

EXPORT void Java_android_webkit_WebView_native_1interceptAnswer(JNIEnv *env, jclass, jlong request, jint status, jstring reason, jstring type, jobjectArray headers, jbyteArray body)
{
	auto *it = ptr<atltv_web_intercept>(request);
	if (!status) {
		atltv_web_intercept_answer(it, 0, nullptr, nullptr, nullptr, 0, nullptr, 0);
		return;
	}
	std::vector<std::string> values = strings_of(env, headers);
	std::vector<const char *> pointers = pointers_of(values);
	std::vector<uint8_t> bytes = bytes_of(env, body);
	std::string r = utf8_of(env, reason), t = utf8_of(env, type);
	atltv_web_intercept_answer(it, status, r.c_str(), t.c_str(), pointers.data(), pointers.size(), bytes.data(), bytes.size());
}
