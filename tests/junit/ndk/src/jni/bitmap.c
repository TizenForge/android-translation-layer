typedef void *jobject;
typedef void **JNIEnv;

typedef struct {
	unsigned width, height, stride;
	int format;
	unsigned flags;
} AndroidBitmapInfo;

int AndroidBitmap_getInfo(JNIEnv *, jobject, AndroidBitmapInfo *);
int AndroidBitmap_lockPixels(JNIEnv *, jobject, void **);
int AndroidBitmap_unlockPixels(JNIEnv *, jobject);

int Java_test_junit_NativeBitmapTest_format(JNIEnv *env, jobject cls, jobject bitmap)
{
	AndroidBitmapInfo info;
	int result = AndroidBitmap_getInfo(env, bitmap, &info);
	return result ? result : info.format;
}

int Java_test_junit_NativeBitmapTest_stride(JNIEnv *env, jobject cls, jobject bitmap)
{
	AndroidBitmapInfo info;
	int result = AndroidBitmap_getInfo(env, bitmap, &info);
	return result ? result : (int)info.stride;
}

int Java_test_junit_NativeBitmapTest_alphaFlags(JNIEnv *env, jobject cls, jobject bitmap)
{
	AndroidBitmapInfo info;
	int result = AndroidBitmap_getInfo(env, bitmap, &info);
	return result ? result : (int)(info.flags & 7);
}

int Java_test_junit_NativeBitmapTest_writeByte(JNIEnv *env, jobject cls, jobject bitmap, int offset, int value)
{
	unsigned char *pixels;
	int result = AndroidBitmap_lockPixels(env, bitmap, (void **)&pixels);
	if (result)
		return result;
	pixels[offset] = (unsigned char)value;
	return AndroidBitmap_unlockPixels(env, bitmap);
}

int Java_test_junit_NativeBitmapTest_readByte(JNIEnv *env, jobject cls, jobject bitmap, int offset)
{
	unsigned char *pixels;
	int result = AndroidBitmap_lockPixels(env, bitmap, (void **)&pixels);
	if (result)
		return result;
	int value = pixels[offset];
	result = AndroidBitmap_unlockPixels(env, bitmap);
	return result ? result : value;
}
