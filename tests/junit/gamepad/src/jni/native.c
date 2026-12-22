typedef unsigned long size_t;
typedef void *jobject;
typedef void **JNIEnv;

enum { new_string_utf = 167, button_b = 97 };

struct AInputQueue;
struct AInputEvent;
struct ALooper;

struct ANativeActivity {
	void **callbacks;
};

enum { on_input_queue_created = 11, on_input_queue_destroyed = 12 };

struct ALooper *ALooper_forThread(void);
void AInputQueue_attachLooper(struct AInputQueue *, struct ALooper *, int, int (*)(int, int, void *), void *);
void AInputQueue_detachLooper(struct AInputQueue *);
int AInputQueue_getEvent(struct AInputQueue *, struct AInputEvent **);
int AInputQueue_preDispatchEvent(struct AInputQueue *, struct AInputEvent *);
void AInputQueue_finishEvent(struct AInputQueue *, struct AInputEvent *, int);
int AInputEvent_getType(const struct AInputEvent *);
int AKeyEvent_getAction(const struct AInputEvent *);
int AKeyEvent_getKeyCode(const struct AInputEvent *);

static char keys[256];
static int length;

static void add(int action, int code)
{
	keys[length++] = action ? '-' : '+';
	if (code > 99)
		keys[length++] = '0' + code / 100;
	if (code > 9)
		keys[length++] = '0' + code / 10 % 10;
	keys[length++] = '0' + code % 10;
	keys[length++] = ' ';
}

static int on_input(int fd, int events, void *data)
{
	struct AInputQueue *queue = data;
	struct AInputEvent *event;
	while (AInputQueue_getEvent(queue, &event) >= 0) {
		if (AInputQueue_preDispatchEvent(queue, event))
			continue;
		int code = 0;
		if (AInputEvent_getType(event) == 1 && length < 240) {
			code = AKeyEvent_getKeyCode(event);
			add(AKeyEvent_getAction(event), code);
		}
		AInputQueue_finishEvent(queue, event, code != 0 && code != button_b);
	}
	return 1;
}

static void on_queue_created(struct ANativeActivity *activity, struct AInputQueue *queue)
{
	AInputQueue_attachLooper(queue, ALooper_forThread(), 1, on_input, queue);
}

static void on_queue_destroyed(struct ANativeActivity *activity, struct AInputQueue *queue) { AInputQueue_detachLooper(queue); }

void ANativeActivity_onCreate(struct ANativeActivity *activity, void *saved, size_t size)
{
	activity->callbacks[on_input_queue_created] = on_queue_created;
	activity->callbacks[on_input_queue_destroyed] = on_queue_destroyed;
}

jobject Java_test_junit_GamepadTest_nativeKeys(JNIEnv *env, jobject cls)
{
	return ((jobject (*)(JNIEnv *, const char *))(*env)[new_string_utf])(env, keys);
}
