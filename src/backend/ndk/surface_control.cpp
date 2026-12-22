#include <android/surface_control.h>

#include "backend.h"

// No SurfaceFlinger composes the surfaces of native code, so no surface control exists. An app then draws in its window.
struct ASurfaceTransaction {};

EXPORT ASurfaceControl *ASurfaceControl_createFromWindow(ANativeWindow *, const char *) { return nullptr; }
EXPORT ASurfaceControl *ASurfaceControl_create(ASurfaceControl *, const char *) { return nullptr; }
EXPORT void ASurfaceControl_acquire(ASurfaceControl *) {}
EXPORT void ASurfaceControl_release(ASurfaceControl *) {}

EXPORT ASurfaceTransaction *ASurfaceTransaction_create() { return new ASurfaceTransaction; }
EXPORT void ASurfaceTransaction_delete(ASurfaceTransaction *transaction) { delete transaction; }
EXPORT void ASurfaceTransaction_apply(ASurfaceTransaction *) {}
EXPORT void ASurfaceTransaction_setOnComplete(ASurfaceTransaction *, void *, ASurfaceTransaction_OnComplete) {}
EXPORT void ASurfaceTransaction_setOnCommit(ASurfaceTransaction *, void *, ASurfaceTransaction_OnCommit) {}
EXPORT void ASurfaceTransaction_reparent(ASurfaceTransaction *, ASurfaceControl *, ASurfaceControl *) {}
EXPORT void ASurfaceTransaction_setVisibility(ASurfaceTransaction *, ASurfaceControl *, int8_t) {}
EXPORT void ASurfaceTransaction_setZOrder(ASurfaceTransaction *, ASurfaceControl *, int32_t) {}
EXPORT void ASurfaceTransaction_setBuffer(ASurfaceTransaction *, ASurfaceControl *, AHardwareBuffer *, int) {}
EXPORT void ASurfaceTransaction_setColor(ASurfaceTransaction *, ASurfaceControl *, float, float, float, float, ADataSpace) {}
EXPORT void ASurfaceTransaction_setGeometry(ASurfaceTransaction *, ASurfaceControl *, const ARect &, const ARect &, int32_t) {}
EXPORT void ASurfaceTransaction_setCrop(ASurfaceTransaction *, ASurfaceControl *, const ARect &) {}
EXPORT void ASurfaceTransaction_setPosition(ASurfaceTransaction *, ASurfaceControl *, int32_t, int32_t) {}
EXPORT void ASurfaceTransaction_setBufferTransform(ASurfaceTransaction *, ASurfaceControl *, int32_t) {}
EXPORT void ASurfaceTransaction_setScale(ASurfaceTransaction *, ASurfaceControl *, float, float) {}
EXPORT void ASurfaceTransaction_setBufferTransparency(ASurfaceTransaction *, ASurfaceControl *, int8_t) {}
EXPORT void ASurfaceTransaction_setDamageRegion(ASurfaceTransaction *, ASurfaceControl *, const ARect *, uint32_t) {}
EXPORT void ASurfaceTransaction_setDesiredPresentTime(ASurfaceTransaction *, int64_t) {}
EXPORT void ASurfaceTransaction_setBufferAlpha(ASurfaceTransaction *, ASurfaceControl *, float) {}
EXPORT void ASurfaceTransaction_setBufferDataSpace(ASurfaceTransaction *, ASurfaceControl *, ADataSpace) {}
EXPORT void ASurfaceTransaction_setHdrMetadata_smpte2086(ASurfaceTransaction *, ASurfaceControl *, AHdrMetadata_smpte2086 *) {}
EXPORT void ASurfaceTransaction_setHdrMetadata_cta861_3(ASurfaceTransaction *, ASurfaceControl *, AHdrMetadata_cta861_3 *) {}
EXPORT void ASurfaceTransaction_setFrameRate(ASurfaceTransaction *, ASurfaceControl *, float, int8_t) {}
EXPORT void ASurfaceTransaction_setFrameRateWithChangeStrategy(ASurfaceTransaction *, ASurfaceControl *, float, int8_t, int8_t) {}
EXPORT void ASurfaceTransaction_setEnableBackPressure(ASurfaceTransaction *, ASurfaceControl *, bool) {}

EXPORT int64_t ASurfaceTransactionStats_getLatchTime(ASurfaceTransactionStats *) { return -1; }
EXPORT int ASurfaceTransactionStats_getPresentFenceFd(ASurfaceTransactionStats *) { return -1; }
EXPORT int64_t ASurfaceTransactionStats_getAcquireTime(ASurfaceTransactionStats *, ASurfaceControl *) { return -1; }
EXPORT int ASurfaceTransactionStats_getPreviousReleaseFenceFd(ASurfaceTransactionStats *, ASurfaceControl *) { return -1; }
EXPORT void ASurfaceTransactionStats_releaseASurfaceControls(ASurfaceControl **) {}
EXPORT void ASurfaceTransactionStats_getASurfaceControls(ASurfaceTransactionStats *, ASurfaceControl ***controls, size_t *count)
{
	*controls = nullptr;
	*count = 0;
}
