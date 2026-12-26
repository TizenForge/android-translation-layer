// Starts ART and loads the native code of ATL, as the host does. The TizenForge loader starts this library in qemu.
// Tizen 4 and newer load it with libtfloader.so, which provides tizenforge_add_search_dir. Tizen 3 loads it with the
// native host tfhost, which has no search dirs, so this test opens the libraries by their absolute paths.
#include <dlfcn.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

typedef void (*AddSearchDir)(const char *dir);

static void *load_flags(const char *path, int flags) {
    void *library = dlopen(path, flags);
    if (!library) {
        printf("FAIL %s: %s\n", path, dlerror());
        exit(1);
    }
    printf("loaded %s\n", path);
    return library;
}

static void *load(const char *name) {
    return load_flags(name, RTLD_NOW | RTLD_GLOBAL);
}

static void *load_root(const char *root, const char *relative) {
    char path[512];
    snprintf(path, sizeof path, "%s/%s", root, relative);
    return load_flags(path, RTLD_LAZY | RTLD_GLOBAL);
}

__attribute__((visibility("default"))) int tizenforge_app_main(const void *host) {
    (void)host;
    setvbuf(stdout, NULL, _IONBF, 0);
    AddSearchDir add_search_dir = (AddSearchDir)dlsym(RTLD_DEFAULT, "tizenforge_add_search_dir");
    static const char *const dirs[] = {"art/lib/art", "art/lib/java/dex/art/natives", "art/lib", "atl/lib", "."};
    const char *root = getenv("ATL_ROOT");
    char path[512];
    void *art;
    if (add_search_dir) {
        for (size_t i = 0; i < sizeof dirs / sizeof *dirs; i++) {
            snprintf(path, sizeof path, "%s/%s", root, dirs[i]);
            add_search_dir(path);
        }
        load("libsigchain.so");
        art = load("libart.so");
    } else {
        if (!root) {
            printf("FAIL: ATL_ROOT is not set\n");
            return 1;
        }
        load_root(root, "art/lib/art/libsigchain.so");
        art = load_root(root, "art/lib/art/libart.so");
    }
    jint (*create)(JavaVM **, JNIEnv **, void *) = (jint(*)(JavaVM **, JNIEnv **, void *))dlsym(art, "JNI_CreateJavaVM");
    JavaVMOption options[] = {{"-Xusejit:true", NULL}, {"-Xnoimage-dex2oat", NULL}, {"-Xmx256m", NULL}, {"-Xuse-stderr-logger", NULL}, {"-Xnodex2oat", NULL}};
    JavaVMInitArgs args = {JNI_VERSION_1_6, sizeof options / sizeof *options, options, JNI_TRUE};
    JavaVM *vm;
    JNIEnv *env;
    jint status = create(&vm, &env, &args);
    if (status) {
        printf("FAIL JNI_CreateJavaVM: %d\n", status);
        return 1;
    }
    jclass system = (*env)->FindClass(env, "java/lang/System");
    jmethodID get = (*env)->GetStaticMethodID(env, system, "getProperty", "(Ljava/lang/String;)Ljava/lang/String;");
    jstring version = (*env)->CallStaticObjectMethod(env, system, get, (*env)->NewStringUTF(env, "java.vm.version"));
    printf("java.vm.version %s\n", (*env)->GetStringUTFChars(env, version, NULL));
    // A regular expression uses ICU, and a digest uses the BoringSSL of Conscrypt.
    jclass string = (*env)->FindClass(env, "java/lang/String");
    jmethodID replace = (*env)->GetMethodID(env, string, "replaceAll", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
    jstring text = (*env)->CallObjectMethod(env, (*env)->NewStringUTF(env, "a1b22"), replace, (*env)->NewStringUTF(env, "[0-9]+"), (*env)->NewStringUTF(env, "-"));
    const char *result = text ? (*env)->GetStringUTFChars(env, text, NULL) : "null";
    jclass digest = (*env)->FindClass(env, "java/security/MessageDigest");
    jmethodID instance = (*env)->GetStaticMethodID(env, digest, "getInstance", "(Ljava/lang/String;)Ljava/security/MessageDigest;");
    jobject sha = (*env)->CallStaticObjectMethod(env, digest, instance, (*env)->NewStringUTF(env, "SHA-256"));
    if ((*env)->ExceptionCheck(env))
        (*env)->ExceptionDescribe(env);
    if (strcmp(result, "a-b-") || !sha) {
        printf("FAIL java: %s, digest %d\n", result, sha != NULL);
        return 1;
    }
    if (add_search_dir) {
        load("libtranslation_layer_main.so");
        load("libatl_ffmpeg.so");
        load("libatl_host.so");
    } else {
        load_root(root, "atl/lib/libtranslation_layer_main.so");
        load_root(root, "atl/lib/libatl_ffmpeg.so");
        load_root(root, "libatl_host.so");
    }
    printf("PASS\n");
    _exit(0);
}
