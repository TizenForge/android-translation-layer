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
int usleep(unsigned);
int __cxa_atexit(void (*)(void *), void *, void *);
void exit(int);

enum { GET_STATIC_METHOD_ID = 113, CALL_STATIC_VOID_METHOD = 141 };

static void *app_env, *app_class;
static volatile int app_thread, destroying, destroyed_on_main;

static void report(void *unused)
{
	void **jni = *(void ***)app_env;
	void *(*method)(void *, void *, const char *, const char *) = jni[GET_STATIC_METHOD_ID];
	void (*call)(void *, void *, void *, ...) = jni[CALL_STATIC_VOID_METHOD];
	if (gettid() == app_thread)
		call(app_env, app_class, method(app_env, app_class, "report", "(Z)V"), destroyed_on_main);
}

static void on_destroy(struct ANativeActivity *activity)
{
	destroyed_on_main = gettid() == getpid();
	destroying = 1;
	for (;;)
		usleep(1000);
}

void ANativeActivity_onCreate(struct ANativeActivity *activity, void *saved, unsigned long size)
{
	activity->callbacks->onDestroy = on_destroy;
}

void Java_test_junit_NativeExitTest_exitOnDestroy(void *env, void *cls)
{
	app_env = env;
	app_class = cls;
	app_thread = gettid();
	__cxa_atexit(report, 0, 0);
	while (!destroying)
		usleep(1000);
	exit(0);
}
