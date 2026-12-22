int __system_property_get(const char *name, char *value);

int Java_test_junit_BuildTest_nativeSdk(void *env, void *cls)
{
	char value[92];
	int n = 0;
	value[0] = 0;
	__system_property_get("ro.build.version.sdk", value);
	for (char *p = value; *p >= '0' && *p <= '9'; p++)
		n = n * 10 + *p - '0';
	return n;
}

struct AConfiguration;
struct AAssetManager;
struct AAssetManager *AAssetManager_fromJava(void *, void *);
struct AConfiguration *AConfiguration_new(void);
void AConfiguration_delete(struct AConfiguration *);
void AConfiguration_fromAssetManager(struct AConfiguration *, struct AAssetManager *);
void AConfiguration_getLanguage(struct AConfiguration *, char *);
void AConfiguration_getCountry(struct AConfiguration *, char *);

int Java_test_junit_LocaleTest_configurationCode(void *env, void *cls, void *assets, unsigned char country)
{
	struct AConfiguration *config = AConfiguration_new();
	char code[2] = {0, 0};
	AConfiguration_fromAssetManager(config, AAssetManager_fromJava(env, assets));
	if (country)
		AConfiguration_getCountry(config, code);
	else
		AConfiguration_getLanguage(config, code);
	AConfiguration_delete(config);
	return (code[0] << 8) | code[1];
}
