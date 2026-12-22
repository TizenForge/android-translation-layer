typedef unsigned long size_t;
typedef long off_t;
typedef void *jobject;
typedef void **JNIEnv;

enum { get_object_class = 31, get_method_id = 33, call_void_method = 61, new_string_utf = 167 };
enum { no_window = -1000 };

struct ARect {
	int left, top, right, bottom;
};

struct ANativeActivity;
struct ANativeWindow;
struct AInputQueue;
struct AInputEvent;
struct ALooper;

struct ANativeWindow_Buffer {
	int width, height, stride, format;
	void *bits;
	unsigned reserved[6];
};

struct ANativeActivityCallbacks {
	void (*onStart)(struct ANativeActivity *);
	void (*onResume)(struct ANativeActivity *);
	void *(*onSaveInstanceState)(struct ANativeActivity *, size_t *);
	void (*onPause)(struct ANativeActivity *);
	void (*onStop)(struct ANativeActivity *);
	void (*onDestroy)(struct ANativeActivity *);
	void (*onWindowFocusChanged)(struct ANativeActivity *, int);
	void (*onNativeWindowCreated)(struct ANativeActivity *, struct ANativeWindow *);
	void (*onNativeWindowResized)(struct ANativeActivity *, struct ANativeWindow *);
	void (*onNativeWindowRedrawNeeded)(struct ANativeActivity *, struct ANativeWindow *);
	void (*onNativeWindowDestroyed)(struct ANativeActivity *, struct ANativeWindow *);
	void (*onInputQueueCreated)(struct ANativeActivity *, struct AInputQueue *);
	void (*onInputQueueDestroyed)(struct ANativeActivity *, struct AInputQueue *);
	void (*onContentRectChanged)(struct ANativeActivity *, const struct ARect *);
	void (*onConfigurationChanged)(struct ANativeActivity *);
	void (*onLowMemory)(struct ANativeActivity *);
};

struct ANativeActivity {
	struct ANativeActivityCallbacks *callbacks;
	void *vm;
	JNIEnv *env;
	jobject clazz;
	const char *internalDataPath;
	const char *externalDataPath;
	int sdkVersion;
	void *instance;
	void *assetManager;
	const char *obbPath;
};

typedef int (*ALooper_callbackFunc)(int fd, int events, void *data);

void *AAssetManager_open(void *, const char *, int);
off_t AAsset_getLength(void *);
int AAsset_read(void *, void *, size_t);
void AAsset_close(void *);
int ANativeWindow_getFormat(struct ANativeWindow *);
int ANativeWindow_setBuffersGeometry(struct ANativeWindow *, int, int, int);
int ANativeWindow_lock(struct ANativeWindow *, struct ANativeWindow_Buffer *, void *);
int ANativeWindow_unlockAndPost(struct ANativeWindow *);
struct ALooper *ALooper_prepare(int);
int ALooper_pollOnce(int, int *, int *, void **);
void AInputQueue_attachLooper(struct AInputQueue *, struct ALooper *, int, ALooper_callbackFunc, void *);
void AInputQueue_detachLooper(struct AInputQueue *);
int AInputQueue_getEvent(struct AInputQueue *, struct AInputEvent **);
int AInputQueue_preDispatchEvent(struct AInputQueue *, struct AInputEvent *);
void AInputQueue_finishEvent(struct AInputQueue *, struct AInputEvent *, int);
int AInputEvent_getType(const struct AInputEvent *);
int AInputEvent_getDeviceId(const struct AInputEvent *);
int AInputEvent_getSource(const struct AInputEvent *);
int AKeyEvent_getAction(const struct AInputEvent *);
int AKeyEvent_getKeyCode(const struct AInputEvent *);
int AKeyEvent_getRepeatCount(const struct AInputEvent *);
int AKeyEvent_getFlags(const struct AInputEvent *);
int AKeyEvent_getMetaState(const struct AInputEvent *);
int AKeyEvent_getScanCode(const struct AInputEvent *);
void ANativeActivity_finish(struct ANativeActivity *);
void ANativeActivity_setWindowFlags(struct ANativeActivity *, unsigned, unsigned);
void ANativeActivity_setWindowFormat(struct ANativeActivity *, int);
int usleep(unsigned);

static struct ANativeActivity *current;
static struct ANativeWindow *window;
static int created_format, flags_on_create;
static struct ARect content;
static struct AInputQueue *queue, *attached;
static int keys[64][8], key_count, unhandled = 29;

static void report(struct ANativeActivity *a, const char *event)
{
	JNIEnv *env = a->env;
	void **fn = *env;
	jobject cls = ((jobject (*)(JNIEnv *, jobject))fn[get_object_class])(env, a->clazz);
	jobject method = ((jobject (*)(JNIEnv *, jobject, const char *, const char *))fn[get_method_id])(env, cls, "report", "(Ljava/lang/String;)V");
	jobject string = ((jobject (*)(JNIEnv *, const char *))fn[new_string_utf])(env, event);
	((void (*)(JNIEnv *, jobject, jobject, ...))fn[call_void_method])(env, a->clazz, method, string);
}

static void on_start(struct ANativeActivity *a) { report(a, "start"); }
static void on_resume(struct ANativeActivity *a) { report(a, "resume"); }
static void on_window_resized(struct ANativeActivity *a, struct ANativeWindow *w) { report(a, "window resized"); }

static void on_window_created(struct ANativeActivity *a, struct ANativeWindow *w)
{
	window = w;
	created_format = ANativeWindow_getFormat(w);
	report(a, "window created");
}

static void on_window_destroyed(struct ANativeActivity *a, struct ANativeWindow *w)
{
	if (window == w)
		window = 0;
	report(a, "window destroyed");
}

static void on_rect(struct ANativeActivity *a, const struct ARect *r)
{
	content = *r;
	report(a, "rect");
}

static void on_queue_created(struct ANativeActivity *a, struct AInputQueue *q)
{
	__atomic_store_n(&queue, q, __ATOMIC_SEQ_CST);
	report(a, "queue created");
}

static void on_queue_destroyed(struct ANativeActivity *a, struct AInputQueue *q)
{
	__atomic_store_n(&queue, 0, __ATOMIC_SEQ_CST);
	while (__atomic_load_n(&attached, __ATOMIC_SEQ_CST))
		usleep(1000);
}

static int on_input(int fd, int ev, void *data)
{
	struct AInputQueue *q = data;
	struct AInputEvent *event;
	while (AInputQueue_getEvent(q, &event) >= 0) {
		if (AInputQueue_preDispatchEvent(q, event))
			continue;
		int handled = 0;
		if (AInputEvent_getType(event) == 1 && key_count < 64) {
			int *key = keys[key_count];
			key[0] = AKeyEvent_getKeyCode(event);
			key[1] = AKeyEvent_getAction(event);
			key[2] = AKeyEvent_getRepeatCount(event);
			key[3] = AKeyEvent_getFlags(event);
			key[4] = AInputEvent_getDeviceId(event);
			key[5] = AInputEvent_getSource(event);
			key[6] = AKeyEvent_getMetaState(event);
			key[7] = AKeyEvent_getScanCode(event);
			handled = key[0] != unhandled;
			__atomic_store_n(&key_count, key_count + 1, __ATOMIC_SEQ_CST);
		}
		AInputQueue_finishEvent(q, event, handled);
	}
	return 1;
}

void Java_test_junit_NativeActivityTest_readQueue(JNIEnv *env, jobject cls)
{
	struct AInputQueue *q = __atomic_load_n(&queue, __ATOMIC_SEQ_CST);
	if (!q)
		return;
	AInputQueue_attachLooper(q, ALooper_prepare(0), 1, on_input, q);
	__atomic_store_n(&attached, q, __ATOMIC_SEQ_CST);
	while (__atomic_load_n(&queue, __ATOMIC_SEQ_CST) == q)
		ALooper_pollOnce(50, 0, 0, 0);
	AInputQueue_detachLooper(q);
	__atomic_store_n(&attached, 0, __ATOMIC_SEQ_CST);
}

void ANativeActivity_onCreate(struct ANativeActivity *a, void *saved, size_t size)
{
	current = a;
	created_format = no_window;
	key_count = 0;
	a->callbacks->onStart = on_start;
	a->callbacks->onResume = on_resume;
	a->callbacks->onNativeWindowCreated = on_window_created;
	a->callbacks->onNativeWindowResized = on_window_resized;
	a->callbacks->onNativeWindowDestroyed = on_window_destroyed;
	a->callbacks->onInputQueueCreated = on_queue_created;
	a->callbacks->onInputQueueDestroyed = on_queue_destroyed;
	a->callbacks->onContentRectChanged = on_rect;
	if (flags_on_create)
		ANativeActivity_setWindowFlags(a, flags_on_create, flags_on_create);
	report(a, "create");
}

void Java_test_junit_NativeActivityTest_setFlagsOnCreate(JNIEnv *env, jobject cls, int flags) { flags_on_create = flags; }
void Java_test_junit_NativeActivityTest_setWindowFlags(JNIEnv *env, jobject cls, int flags, int mask) { ANativeActivity_setWindowFlags(current, flags, mask); }
void Java_test_junit_NativeActivityTest_setWindowFormat(JNIEnv *env, jobject cls, int format) { ANativeActivity_setWindowFormat(current, format); }
void Java_test_junit_NativeActivityTest_finishActivity(JNIEnv *env, jobject cls) { ANativeActivity_finish(current); }
int Java_test_junit_NativeActivityTest_createdFormat(JNIEnv *env, jobject cls) { return created_format; }
int Java_test_junit_NativeActivityTest_windowFormat(JNIEnv *env, jobject cls) { return window ? ANativeWindow_getFormat(window) : no_window; }
int Java_test_junit_NativeActivityTest_keyCount(JNIEnv *env, jobject cls) { return __atomic_load_n(&key_count, __ATOMIC_SEQ_CST); }
unsigned char Java_test_junit_NativeActivityTest_readsQueue(JNIEnv *env, jobject cls) { return __atomic_load_n(&attached, __ATOMIC_SEQ_CST) != 0; }
int Java_test_junit_NativeActivityTest_key(JNIEnv *env, jobject cls, int i, int field) { return keys[i][field]; }

int Java_test_junit_NativeActivityTest_contentRect(JNIEnv *env, jobject cls, int edge)
{
	return edge == 0 ? content.left : edge == 1 ? content.top : edge == 2 ? content.right : content.bottom;
}

int Java_test_junit_NativeActivityTest_drawFrame(JNIEnv *env, jobject cls)
{
	struct ANativeWindow_Buffer buffer;
	if (!window)
		return no_window;
	int result = ANativeWindow_lock(window, &buffer, 0);
	if (result)
		return result;
	unsigned char *bits = buffer.bits;
	int bytes = buffer.format == 4 ? 2 : 4;
	for (int y = 0; y < buffer.height; y++)
		for (int x = 0; x < buffer.width * bytes; x++)
			bits[y * buffer.stride * bytes + x] = 0x80;
	ANativeWindow_unlockAndPost(window);
	return buffer.format;
}

jobject Java_test_junit_NativeActivityTest_readAsset(JNIEnv *env, jobject cls, unsigned char missing)
{
	char text[32];
	void *asset = AAssetManager_open(current->assetManager, missing ? "missing.txt" : "ndk.txt", 3);
	if (!asset)
		return 0;
	int n = AAsset_getLength(asset) == 17 ? AAsset_read(asset, text, 31) : 0;
	text[n > 0 ? n : 0] = 0;
	AAsset_close(asset);
	return ((jobject (*)(JNIEnv *, const char *))(*env)[new_string_utf])(env, text);
}
