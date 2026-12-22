typedef void *jobject;
typedef void **JNIEnv;

struct ANativeWindow;

struct ANativeWindow_Buffer {
	int width, height, stride, format;
	void *bits;
	unsigned reserved[6];
};

struct ANativeWindow *ANativeWindow_fromSurface(JNIEnv *, jobject);
void ANativeWindow_release(struct ANativeWindow *);
int ANativeWindow_getFormat(struct ANativeWindow *);
int ANativeWindow_setBuffersGeometry(struct ANativeWindow *, int, int, int);
int ANativeWindow_lock(struct ANativeWindow *, struct ANativeWindow_Buffer *, void *);
int ANativeWindow_unlockAndPost(struct ANativeWindow *);

static struct ANativeWindow *window;
static struct ANativeWindow_Buffer buffer;

void Java_test_junit_NativeWindowTest_open(JNIEnv *env, jobject cls, jobject surface) { window = ANativeWindow_fromSurface(env, surface); }

void Java_test_junit_NativeWindowTest_release(JNIEnv *env, jobject cls)
{
	if (window)
		ANativeWindow_release(window);
	window = 0;
}

int Java_test_junit_NativeWindowTest_format(JNIEnv *env, jobject cls) { return ANativeWindow_getFormat(window); }
int Java_test_junit_NativeWindowTest_setFormat(JNIEnv *env, jobject cls, int format) { return ANativeWindow_setBuffersGeometry(window, 0, 0, format); }
int Java_test_junit_NativeWindowTest_lock(JNIEnv *env, jobject cls) { return ANativeWindow_lock(window, &buffer, 0); }
int Java_test_junit_NativeWindowTest_post(JNIEnv *env, jobject cls) { return ANativeWindow_unlockAndPost(window); }

int Java_test_junit_NativeWindowTest_buffer(JNIEnv *env, jobject cls, int field)
{
	return field == 0 ? buffer.width : field == 1 ? buffer.height : field == 2 ? buffer.stride : buffer.format;
}

void Java_test_junit_NativeWindowTest_fillRgba(JNIEnv *env, jobject cls, unsigned abgr)
{
	for (int y = 0; y < buffer.height; y++)
		for (int x = 0; x < buffer.width; x++)
			((unsigned *)buffer.bits)[y * buffer.stride + x] = abgr;
}

void Java_test_junit_NativeWindowTest_fillYv12(JNIEnv *env, jobject cls)
{
	static const unsigned char quad[4][3] = {{235, 128, 128}, {16, 128, 128}, {81, 90, 240}, {145, 54, 34}};
	int stride = buffer.stride, chroma = (stride / 2 + 15) & ~15;
	unsigned char *y = buffer.bits, *v = y + stride * buffer.height, *u = v + chroma * (buffer.height / 2);
	for (int row = 0; row < buffer.height; row++)
		for (int x = 0; x < buffer.width; x++)
			y[row * stride + x] = quad[(row >= buffer.height / 2) * 2 + (x >= buffer.width / 2)][0];
	for (int row = 0; row < buffer.height / 2; row++)
		for (int x = 0; x < buffer.width / 2; x++) {
			const unsigned char *q = quad[(row >= buffer.height / 4) * 2 + (x >= buffer.width / 4)];
			u[row * chroma + x] = q[1];
			v[row * chroma + x] = q[2];
		}
}
