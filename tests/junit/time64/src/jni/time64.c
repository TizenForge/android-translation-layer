typedef void *jobject;
typedef void **JNIEnv;

struct tm {
	int tm_sec, tm_min, tm_hour, tm_mday, tm_mon, tm_year, tm_wday, tm_yday, tm_isdst;
	long tm_gmtoff;
	const char *tm_zone;
};

void *dlsym(void *, const char *);
long timegm(struct tm *);

#ifdef __LP64__
#define RTLD_DEFAULT ((void *)0)
#else
#define RTLD_DEFAULT ((void *)0xffffffff)
#endif

unsigned char Java_test_junit_Time64Test_hasTimegm64(JNIEnv *env, jobject cls) { return dlsym(RTLD_DEFAULT, "timegm64") != 0; }

long long Java_test_junit_Time64Test_timegm(JNIEnv *env, jobject cls, int year, int month, int day, int hour, int minute, int second)
{
	struct tm tm = {second, minute, hour, day, month - 1, year - 1900, 0, 0, 0, 0, 0};
	long long (*timegm64)(const struct tm *) = dlsym(RTLD_DEFAULT, "timegm64");
	// Bionic has timegm64 only for 32-bit, where time_t has 32 bits. A 64-bit ABI without bionic-translation uses timegm.
	return timegm64 ? timegm64(&tm) : timegm(&tm);
}

struct tm *localtime_r(const long *, struct tm *);
long mktime(struct tm *);

static int local_time(long long time, struct tm *tm)
{
	struct tm *(*localtime64_r)(const long long *, struct tm *) = dlsym(RTLD_DEFAULT, "localtime64_r");
	long host = time;
	return localtime64_r ? localtime64_r(&time, tm) != 0 : localtime_r(&host, tm) != 0;
}

int Java_test_junit_Time64Test_localYear(JNIEnv *env, jobject cls, long long time)
{
	struct tm tm;
	return local_time(time, &tm) ? tm.tm_year + 1900 : -1;
}

long long Java_test_junit_Time64Test_localOffsetCheck(JNIEnv *env, jobject cls, long long time)
{
	struct tm tm;
	if (!local_time(time, &tm))
		return -1;
	return Java_test_junit_Time64Test_timegm(env, cls, tm.tm_year + 1900, tm.tm_mon + 1, tm.tm_mday, tm.tm_hour, tm.tm_min, tm.tm_sec) - tm.tm_gmtoff;
}

long long Java_test_junit_Time64Test_mktimeRoundTrip(JNIEnv *env, jobject cls, long long time)
{
	struct tm tm;
	if (!local_time(time, &tm))
		return -1;
	tm.tm_isdst = -1;
	long long (*mktime64)(struct tm *) = dlsym(RTLD_DEFAULT, "mktime64");
	return mktime64 ? mktime64(&tm) : mktime(&tm);
}
