#include "backend.h"

EXPORT jlong Java_android_graphics_pdf_PdfDocument_nativeCreateDocument(JNIEnv *env, jobject)
{
	env->ThrowNew(env->FindClass("java/lang/UnsupportedOperationException"), "the runtime has no PDF writer");
	return 0;
}

static jlong no_reader(JNIEnv *env)
{
	env->ThrowNew(env->FindClass("java/io/IOException"), "the runtime has no PDF reader");
	return 0;
}

EXPORT jlong Java_android_graphics_pdf_PdfRenderer_nativeCreate(JNIEnv *env, jclass, jint, jlong) { return no_reader(env); }
EXPORT jlong Java_android_graphics_pdf_PdfEditor_nativeOpen(JNIEnv *env, jclass, jint, jlong) { return no_reader(env); }
