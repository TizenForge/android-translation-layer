#include "backend.h"

float display_density(JNIEnv *env)
{
	static float density = 0;
	if (density > 0)
		return density;
	jclass resources = find_class(env, "android/content/res/Resources");
	jobject system = env->CallStaticObjectMethod(resources, env->GetStaticMethodID(resources, "getSystem", "()Landroid/content/res/Resources;"));
	jobject metrics = system ? env->CallObjectMethod(system, env->GetMethodID(resources, "getDisplayMetrics", "()Landroid/util/DisplayMetrics;")) : nullptr;
	check(env, "Resources.getDisplayMetrics");
	density = metrics ? float_field(env, metrics, "density") : 1;
	if (density <= 0)
		density = 1;
	env->DeleteLocalRef(metrics);
	env->DeleteLocalRef(system);
	return density;
}
