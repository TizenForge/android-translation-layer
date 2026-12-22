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

int Java_test_junit_AndroidBitmapTest_writeFirst(JNIEnv *env, jobject cls, jobject bitmap, int rgba)
{
	AndroidBitmapInfo info;
	void *pixels;
	if (AndroidBitmap_getInfo(env, bitmap, &info))
		return -1;
	if (AndroidBitmap_lockPixels(env, bitmap, &pixels))
		return -2;
	((unsigned *)pixels)[0] = (unsigned)rgba;
	if (AndroidBitmap_unlockPixels(env, bitmap))
		return -3;
	return info.format;
}

int Java_test_junit_AndroidBitmapTest_readFirst(JNIEnv *env, jobject cls, jobject bitmap)
{
	void *pixels;
	if (AndroidBitmap_lockPixels(env, bitmap, &pixels))
		return -2;
	int first = (int)((unsigned *)pixels)[0];
	if (AndroidBitmap_unlockPixels(env, bitmap))
		return -3;
	return first;
}

int Java_test_junit_AndroidBitmapTest_lockTwice(JNIEnv *env, jobject cls, jobject bitmap, int rgba)
{
	void *first, *second;
	if (AndroidBitmap_lockPixels(env, bitmap, &first))
		return -1;
	if (AndroidBitmap_lockPixels(env, bitmap, &second))
		return -2;
	((unsigned *)second)[0] = (unsigned)rgba;
	int a = AndroidBitmap_unlockPixels(env, bitmap);
	int b = AndroidBitmap_unlockPixels(env, bitmap);
	return (first == second ? 100 : 0) + (a == 0 ? 10 : 0) + (b == 0 ? 1 : 0);
}

int Java_test_junit_AndroidBitmapTest_lockResult(JNIEnv *env, jobject cls, jobject bitmap)
{
	void *pixels;
	int result = AndroidBitmap_lockPixels(env, bitmap, &pixels);
	if (result == 0)
		AndroidBitmap_unlockPixels(env, bitmap);
	return result;
}

int Java_test_junit_AndroidBitmapTest_unlockResult(JNIEnv *env, jobject cls, jobject bitmap)
{
	return AndroidBitmap_unlockPixels(env, bitmap);
}

int Java_test_junit_AndroidBitmapTest_lockOnly(JNIEnv *env, jobject cls, jobject bitmap)
{
	void *pixels;
	return AndroidBitmap_lockPixels(env, bitmap, &pixels);
}
