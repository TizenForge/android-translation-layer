#include "../iids.h"
#define STUB(n) const void *SL_IID_##n;
IIDS(STUB)
void slCreateEngine(void) {}
