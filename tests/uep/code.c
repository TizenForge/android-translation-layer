// A library of an app. The bionic linker loads it. The table needs relocations, and the calls need the code.
typedef int (*operation)(int);

static int twice(int x) { return 2 * x; }
static int next(int x) { return x + 1; }
static operation volatile table[] = { twice, next };

__attribute__((visibility("default"))) int Java_UepTest_compute(void *env, void *type, int x) {
    return table[1](table[0](x));
}

__attribute__((visibility("default"))) int Java_UepTest_address(void *env, void *type) {
    return (int)&twice;
}
