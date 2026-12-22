struct ANativeActivity;

struct ANativeActivityCallbacks {
	void (*onStart)(struct ANativeActivity *);
	void (*onResume)(struct ANativeActivity *);
	void *(*onSaveInstanceState)(struct ANativeActivity *, unsigned long *);
	void (*onPause)(struct ANativeActivity *);
	void (*onStop)(struct ANativeActivity *);
	void (*onDestroy)(struct ANativeActivity *);
};

struct ANativeActivity {
	struct ANativeActivityCallbacks *callbacks;
};

int gettid(void);
int getpid(void);

enum { START, RESUME, PAUSE, STOP, DESTROY };

static volatile int calls[5], on_main[5];

static void count(int event)
{
	on_main[event] = gettid() == getpid();
	calls[event]++;
}

static void on_start(struct ANativeActivity *activity) { count(START); }
static void on_resume(struct ANativeActivity *activity) { count(RESUME); }
static void on_pause(struct ANativeActivity *activity) { count(PAUSE); }
static void on_stop(struct ANativeActivity *activity) { count(STOP); }
static void on_destroy(struct ANativeActivity *activity) { count(DESTROY); }

void ANativeActivity_onCreate(struct ANativeActivity *activity, void *saved, unsigned long size)
{
	activity->callbacks->onStart = on_start;
	activity->callbacks->onResume = on_resume;
	activity->callbacks->onPause = on_pause;
	activity->callbacks->onStop = on_stop;
	activity->callbacks->onDestroy = on_destroy;
}

int Java_test_junit_NativeCallbacksTest_calls(void *env, void *cls, int event) { return calls[event]; }
unsigned char Java_test_junit_NativeCallbacksTest_onMain(void *env, void *cls, int event) { return on_main[event]; }
