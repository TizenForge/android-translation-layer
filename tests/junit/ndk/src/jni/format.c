typedef unsigned long size_t;
typedef long long int64_t;
typedef int int32_t;
typedef void *jobject;
typedef void **JNIEnv;
typedef __builtin_va_list va_list;

enum { new_string_utf = 167 };

struct AMediaFormat;

struct AMediaFormat *AMediaFormat_new(void);
int AMediaFormat_delete(struct AMediaFormat *);
void AMediaFormat_clear(struct AMediaFormat *);
int AMediaFormat_copy(struct AMediaFormat *, struct AMediaFormat *);
const char *AMediaFormat_toString(struct AMediaFormat *);
_Bool AMediaFormat_getInt32(struct AMediaFormat *, const char *, int32_t *);
_Bool AMediaFormat_getInt64(struct AMediaFormat *, const char *, int64_t *);
_Bool AMediaFormat_getSize(struct AMediaFormat *, const char *, size_t *);
_Bool AMediaFormat_getFloat(struct AMediaFormat *, const char *, float *);
_Bool AMediaFormat_getDouble(struct AMediaFormat *, const char *, double *);
_Bool AMediaFormat_getRect(struct AMediaFormat *, const char *, int32_t *, int32_t *, int32_t *, int32_t *);
_Bool AMediaFormat_getBuffer(struct AMediaFormat *, const char *, void **, size_t *);
_Bool AMediaFormat_getString(struct AMediaFormat *, const char *, const char **);
void AMediaFormat_setInt32(struct AMediaFormat *, const char *, int32_t);
void AMediaFormat_setInt64(struct AMediaFormat *, const char *, int64_t);
void AMediaFormat_setSize(struct AMediaFormat *, const char *, size_t);
void AMediaFormat_setFloat(struct AMediaFormat *, const char *, float);
void AMediaFormat_setDouble(struct AMediaFormat *, const char *, double);
void AMediaFormat_setRect(struct AMediaFormat *, const char *, int32_t, int32_t, int32_t, int32_t);
void AMediaFormat_setString(struct AMediaFormat *, const char *, const char *);
void AMediaFormat_setBuffer(struct AMediaFormat *, const char *, const void *, size_t);
int vsnprintf(char *, size_t, const char *, va_list);
int strcmp(const char *, const char *);
int memcmp(const void *, const void *, size_t);

static char text[1024];
static int length;

static void add(const char *format, ...)
{
	va_list args;
	__builtin_va_start(args, format);
	if (length > 0 && length < (int)sizeof text - 1)
		text[length++] = ' ';
	length += vsnprintf(text + length, sizeof text - length, format, args);
	__builtin_va_end(args);
}

static jobject result(JNIEnv *env)
{
	length = 0;
	return ((jobject (*)(JNIEnv *, const char *))(*env)[new_string_utf])(env, text);
}

static void start(void)
{
	length = 0;
	text[0] = 0;
}

jobject Java_test_junit_NativeMediaFormatTest_int32(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	int32_t i32 = -1;
	int64_t i64 = -1;
	AMediaFormat_setInt32(f, "five", 5);
	add("%d", AMediaFormat_getInt32(f, "five", &i32));
	add("%d", i32);
	add("%d", AMediaFormat_getInt64(f, "five", &i64));
	add("%lld", i64);
	i32 = -1;
	add("%d", AMediaFormat_getInt32(f, "missing", &i32));
	add("%d", i32);
	AMediaFormat_setInt32(f, "five", -7);
	AMediaFormat_getInt32(f, "five", &i32);
	add("%d", i32);
	add("%d", AMediaFormat_delete(f));
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_int64(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	int64_t i64 = 0;
	int32_t i32 = -1;
	AMediaFormat_setInt64(f, "large", 0x7fffffffffffffffLL);
	add("%d", AMediaFormat_getInt64(f, "large", &i64));
	add("%lld", i64);
	i64 = -1;
	add("%d", AMediaFormat_getInt64(f, "missing", &i64));
	add("%lld", i64);
	add("%d", AMediaFormat_getInt32(f, "large", &i32));
	add("%d", i32);
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_size(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	size_t size = 15;
	int64_t i64 = -1;
	AMediaFormat_setSize(f, "small", 1);
	AMediaFormat_setSize(f, "medium", 10);
	AMediaFormat_setSize(f, "large", (size_t)-1);
	add("%d", AMediaFormat_getSize(f, "medium", &size));
	add("%lu", size);
	add("%d", AMediaFormat_getSize(f, "large", &size));
	add("%d", size == (size_t)-1);
	add("%d", AMediaFormat_getInt64(f, "small", &i64));
	add("%lld", i64);
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_floats(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	float value = -1;
	double real = -1;
	AMediaFormat_setFloat(f, "boat", 1.5f);
	AMediaFormat_setFloat(f, "ship", 0.1f);
	add("%d", AMediaFormat_getFloat(f, "boat", &value));
	add("%.2f", (double)value);
	add("%d", AMediaFormat_getFloat(f, "ship", &value));
	add("%d", value == 0.1f);
	add("%d", AMediaFormat_getDouble(f, "boat", &real));
	add("%.2f", real);
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_doubles(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	double real = -1;
	float value = -1;
	AMediaFormat_setDouble(f, "trouble", 100.5);
	AMediaFormat_setDouble(f, "small", 1e-300);
	add("%d", AMediaFormat_getDouble(f, "trouble", &real));
	add("%.2f", real);
	add("%d", AMediaFormat_getDouble(f, "small", &real));
	add("%d", real == 1e-300);
	add("%d", AMediaFormat_getFloat(f, "trouble", &value));
	add("%.2f", (double)value);
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_rect(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	int32_t l = -1, t = -1, r = -1, b = -1;
	AMediaFormat_setRect(f, "crop", 1, -2, 300, 400);
	add("%d", AMediaFormat_getRect(f, "crop", &l, &t, &r, &b));
	add("%d %d %d %d", l, t, r, b);
	l = t = r = b = -1;
	add("%d", AMediaFormat_getRect(f, "missing", &l, &t, &r, &b));
	add("%d %d %d %d", l, t, r, b);
	AMediaFormat_setInt32(f, "five", 5);
	add("%d", AMediaFormat_getRect(f, "five", &l, &t, &r, &b));
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_string(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	const char *first = 0, *second = 0, *other = 0;
	char content[] = "This is my test string";
	AMediaFormat_setString(f, "theory", content);
	content[0] = 'X';
	add("%d", AMediaFormat_getString(f, "theory", &first));
	add("%d", first != content && strcmp(first, "This is my test string") == 0);
	AMediaFormat_setString(f, "theory", "new");
	add("%s", first);
	add("%d", AMediaFormat_getString(f, "theory", &second));
	add("%s", second);
	AMediaFormat_setString(f, "other", "o");
	AMediaFormat_getString(f, "other", &other);
	AMediaFormat_clear(f);
	add("%s", other);
	other = 0;
	add("%d", AMediaFormat_getString(f, "missing", &other));
	add("%d", other == 0);
	AMediaFormat_setInt32(f, "five", 5);
	add("%d", AMediaFormat_getString(f, "five", &other));
	AMediaFormat_setString(f, "empty", "");
	add("%d", AMediaFormat_getString(f, "empty", &other));
	add("[%s]", other);
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_buffer(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	int block[102] = {1};
	block[101] = 2;
	void *data = 0;
	size_t size = 0;
	AMediaFormat_setBuffer(f, "mine", block, sizeof block);
	block[0] = 9;
	add("%d", AMediaFormat_getBuffer(f, "mine", &data, &size));
	add("%d", data != block);
	add("%lu", size);
	add("%d %d", ((int *)data)[0], ((int *)data)[101]);
	block[0] = 1;
	add("%d", memcmp(block, data, sizeof block) == 0);
	add("%d", AMediaFormat_getBuffer(f, "missing", &data, &size));
	AMediaFormat_setString(f, "text", "abc");
	add("%d", AMediaFormat_getBuffer(f, "text", &data, &size));
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_replace(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	int32_t i32 = -1;
	const char *s = 0;
	AMediaFormat_setInt32(f, "key", 1);
	AMediaFormat_setString(f, "key", "x");
	add("%d", AMediaFormat_getInt32(f, "key", &i32));
	add("%d", i32);
	add("%d", AMediaFormat_getString(f, "key", &s));
	add("%s", s);
	add("%s", AMediaFormat_toString(f));
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_describe(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	unsigned char bytes[3] = {1, 2, 3};
	add("%s", AMediaFormat_toString(f));
	AMediaFormat_setInt32(f, "a", 1);
	AMediaFormat_setInt64(f, "b", -2);
	AMediaFormat_setSize(f, "c", 3);
	AMediaFormat_setFloat(f, "d", 1.5f);
	AMediaFormat_setDouble(f, "e", 2.25);
	AMediaFormat_setRect(f, "f", 1, 2, 3, 4);
	AMediaFormat_setString(f, "g", "text");
	AMediaFormat_setBuffer(f, "h", bytes, 3);
	AMediaFormat_setInt32(f, "a", 7);
	const char *first = AMediaFormat_toString(f);
	add("%s", first);
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_clear(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *f = AMediaFormat_new();
	int32_t i32;
	size_t size;
	float value;
	AMediaFormat_setInt32(f, "five", 5);
	AMediaFormat_setSize(f, "medium", 10);
	AMediaFormat_setFloat(f, "boat", 1.5f);
	AMediaFormat_clear(f);
	add("%d", AMediaFormat_getInt32(f, "five", &i32));
	add("%d", AMediaFormat_getSize(f, "medium", &size));
	add("%d", AMediaFormat_getFloat(f, "boat", &value));
	add("%s", AMediaFormat_toString(f));
	AMediaFormat_setInt32(f, "five", 6);
	add("%d", AMediaFormat_getInt32(f, "five", &i32));
	add("%d", i32);
	AMediaFormat_delete(f);
	return result(env);
}

jobject Java_test_junit_NativeMediaFormatTest_copy(JNIEnv *env, jobject cls)
{
	start();
	struct AMediaFormat *one = AMediaFormat_new(), *two = AMediaFormat_new();
	double real = -1;
	int32_t i32 = -1;
	void *a = 0, *b = 0;
	size_t size;
	AMediaFormat_setDouble(one, "trouble", 100.5);
	AMediaFormat_setBuffer(one, "data", "xy", 2);
	add("%d", AMediaFormat_getDouble(two, "trouble", &real));
	add("%d", AMediaFormat_copy(two, one));
	add("%d", AMediaFormat_getDouble(two, "trouble", &real));
	add("%.1f", real);
	AMediaFormat_getBuffer(one, "data", &a, &size);
	AMediaFormat_getBuffer(two, "data", &b, &size);
	add("%d", a == b);
	add("%d", AMediaFormat_copy(0, one));
	add("%d", AMediaFormat_copy(one, 0));
	AMediaFormat_setInt32(two, "vanishing", 50);
	add("%d", AMediaFormat_copy(two, one));
	add("%d", AMediaFormat_getInt32(two, "vanishing", &i32));
	AMediaFormat_setDouble(one, "trouble", 1.5);
	AMediaFormat_getDouble(two, "trouble", &real);
	add("%.1f", real);
	add("%s", AMediaFormat_toString(two));
	add("%d", AMediaFormat_copy(one, one));
	add("%s", AMediaFormat_toString(one));
	AMediaFormat_delete(one);
	AMediaFormat_delete(two);
	return result(env);
}
