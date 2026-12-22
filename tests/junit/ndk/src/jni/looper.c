typedef void *jobject;
typedef void **JNIEnv;

struct ALooper;
typedef int (*ALooper_callbackFunc)(int fd, int events, void *data);

struct ALooper *ALooper_forThread(void);
int ALooper_addFd(struct ALooper *, int, int, int, ALooper_callbackFunc, void *);

static struct ALooper *added, *ran_on;
static int calls, events;

static int on_fd(int fd, int ev, void *data)
{
	ran_on = ALooper_forThread();
	events = ev;
	__atomic_add_fetch(&calls, 1, __ATOMIC_SEQ_CST);
	return 0;
}

int Java_test_junit_LooperTest_addFd(JNIEnv *env, jobject cls, int fd)
{
	added = ALooper_forThread();
	if (!added)
		return -100;
	calls = 0;
	return ALooper_addFd(added, fd, 0, 1, on_fd, 0);
}

int Java_test_junit_LooperTest_addFdWithoutCallback(JNIEnv *env, jobject cls, int fd)
{
	struct ALooper *looper = ALooper_forThread();
	if (!looper)
		return -100;
	return ALooper_addFd(looper, fd, 1, 1, 0, 0);
}

int Java_test_junit_LooperTest_calls(JNIEnv *env, jobject cls) { return __atomic_load_n(&calls, __ATOMIC_SEQ_CST); }
int Java_test_junit_LooperTest_events(JNIEnv *env, jobject cls) { return events; }
unsigned char Java_test_junit_LooperTest_ranOnSameLooper(JNIEnv *env, jobject cls) { return ran_on == added; }
