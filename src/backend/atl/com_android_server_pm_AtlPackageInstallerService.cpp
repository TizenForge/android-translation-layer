#include "backend.h"

#include <algorithm>
#include <string>

namespace {

struct Job {
	JNIEnv *env;
	jclass cls;
	jmethodID on_progress;
};

void report(void *data, const char *phase, int percent)
{
	auto job = static_cast<Job *>(data);
	jstring text = java_text(job->env, phase);
	job->env->CallStaticVoidMethod(job->cls, job->on_progress, text, percent);
	job->env->DeleteLocalRef(text);
	check_uncaught(job->env, "AtlPackageInstallerService.onProgress");
}

std::string text_of(JNIEnv *env, jstring text)
{
	if (!text)
		return {};
	const char *chars = env->GetStringUTFChars(text, nullptr);
	std::string copy = chars;
	env->ReleaseStringUTFChars(text, chars);
	return copy;
}

}

EXPORT jstring Java_com_android_server_pm_AtlPackageInstallerService_native_1run(JNIEnv *env, jclass cls, jstring op, jstring target, jstring sha256, jstring icon)
{
	Job job{env, cls, env->GetStaticMethodID(cls, "onProgress", "(Ljava/lang/String;I)V")};
	std::string out(4096, '\0');
	size_t length = atltv_install(text_of(env, op).c_str(), text_of(env, target).c_str(), text_of(env, sha256).c_str(), text_of(env, icon).c_str(), report, &job, out.data(), out.size());
	out.resize(std::min(length, out.size() - 1));
	return java_text(env, out);
}

EXPORT void Java_com_android_server_pm_AtlPackageInstallerService_native_1cancel(JNIEnv *, jclass)
{
	atltv_install_cancel();
}
