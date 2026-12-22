typedef void *jobject;
typedef void **JNIEnv;

struct AConfiguration;
struct AAssetManager;
struct AAssetManager *AAssetManager_fromJava(JNIEnv *, jobject);
struct AConfiguration *AConfiguration_new(void);
void AConfiguration_delete(struct AConfiguration *);
void AConfiguration_fromAssetManager(struct AConfiguration *, struct AAssetManager *);
void AConfiguration_getLanguage(struct AConfiguration *, char *);
void AConfiguration_getCountry(struct AConfiguration *, char *);
void AConfiguration_setLanguage(struct AConfiguration *, const char *);
void AConfiguration_setCountry(struct AConfiguration *, const char *);
void AConfiguration_copy(struct AConfiguration *, struct AConfiguration *);
int AConfiguration_diff(struct AConfiguration *, struct AConfiguration *);
int AConfiguration_match(struct AConfiguration *, struct AConfiguration *);
int AConfiguration_isBetterThan(struct AConfiguration *, struct AConfiguration *, struct AConfiguration *);

#define FIELDS(F) F(Density) F(SdkVersion) F(Orientation) F(UiModeType) F(UiModeNight) F(Touchscreen) F(Keyboard) F(Navigation) \
	F(KeysHidden) F(NavHidden) F(ScreenSize) F(ScreenLong) F(ScreenWidthDp) F(ScreenHeightDp) F(SmallestScreenWidthDp) \
	F(LayoutDirection) F(Mcc) F(Mnc)
#define DECLARE(name) \
	int AConfiguration_get##name(struct AConfiguration *); \
	void AConfiguration_set##name(struct AConfiguration *, int);
#define ENTRY(name) {AConfiguration_get##name, AConfiguration_set##name},

FIELDS(DECLARE)
int AConfiguration_getScreenRound(struct AConfiguration *);

static const struct {
	int (*get)(struct AConfiguration *);
	void (*set)(struct AConfiguration *, int);
} fields[] = {FIELDS(ENTRY)};

#define CONFIG(handle) ((struct AConfiguration *)(long)(handle))

long long Java_test_junit_NativeConfigurationTest_create(JNIEnv *env, jobject cls) { return (long)AConfiguration_new(); }
void Java_test_junit_NativeConfigurationTest_delete(JNIEnv *env, jobject cls, long long c) { AConfiguration_delete(CONFIG(c)); }

void Java_test_junit_NativeConfigurationTest_load(JNIEnv *env, jobject cls, long long c, jobject assets)
{
	AConfiguration_fromAssetManager(CONFIG(c), AAssetManager_fromJava(env, assets));
}

int Java_test_junit_NativeConfigurationTest_get(JNIEnv *env, jobject cls, long long c, int field) { return fields[field].get(CONFIG(c)); }
void Java_test_junit_NativeConfigurationTest_set(JNIEnv *env, jobject cls, long long c, int field, int value) { fields[field].set(CONFIG(c), value); }
int Java_test_junit_NativeConfigurationTest_screenRound(JNIEnv *env, jobject cls, long long c) { return AConfiguration_getScreenRound(CONFIG(c)); }

int Java_test_junit_NativeConfigurationTest_code(JNIEnv *env, jobject cls, long long c, unsigned char country)
{
	char out[2];
	if (country)
		AConfiguration_getCountry(CONFIG(c), out);
	else
		AConfiguration_getLanguage(CONFIG(c), out);
	return (unsigned char)out[0] << 8 | (unsigned char)out[1];
}

void Java_test_junit_NativeConfigurationTest_setCode(JNIEnv *env, jobject cls, long long c, unsigned char country, int code)
{
	char in[4] = {(char)(code >> 16), (char)(code >> 8), (char)code, 0};
	if (country)
		AConfiguration_setCountry(CONFIG(c), in[0] ? in : in + 1);
	else
		AConfiguration_setLanguage(CONFIG(c), in[0] ? in : in + 1);
}

void Java_test_junit_NativeConfigurationTest_copy(JNIEnv *env, jobject cls, long long to, long long from) { AConfiguration_copy(CONFIG(to), CONFIG(from)); }
int Java_test_junit_NativeConfigurationTest_diff(JNIEnv *env, jobject cls, long long a, long long b) { return AConfiguration_diff(CONFIG(a), CONFIG(b)); }
int Java_test_junit_NativeConfigurationTest_match(JNIEnv *env, jobject cls, long long base, long long wanted) { return AConfiguration_match(CONFIG(base), CONFIG(wanted)); }

int Java_test_junit_NativeConfigurationTest_isBetter(JNIEnv *env, jobject cls, long long a, long long b, long long wanted)
{
	return AConfiguration_isBetterThan(CONFIG(a), CONFIG(b), CONFIG(wanted));
}
