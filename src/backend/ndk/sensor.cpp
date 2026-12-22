#include <android/looper.h>

#include <cerrno>

#include "backend.h"

// The TV has no sensors, so the manager gives no sensor and the event queues stay empty.
struct ASensorManager;
struct ASensorEventQueue;
struct ASensor;
EXPORT ASensorManager *ASensorManager_getInstance()
{
	static int manager;
	return reinterpret_cast<ASensorManager *>(&manager);
}
EXPORT const ASensor *ASensorManager_getDefaultSensor(ASensorManager *, int) { return nullptr; }
EXPORT ASensorEventQueue *ASensorManager_createEventQueue(ASensorManager *, ALooper *, int, ALooper_callbackFunc, void *)
{
	static int queue;
	return reinterpret_cast<ASensorEventQueue *>(&queue);
}
EXPORT int ASensorManager_destroyEventQueue(ASensorManager *, ASensorEventQueue *) { return 0; }
EXPORT int ASensorEventQueue_enableSensor(ASensorEventQueue *, const ASensor *) { return -EINVAL; }
EXPORT int ASensorEventQueue_disableSensor(ASensorEventQueue *, const ASensor *) { return 0; }
EXPORT int ASensorEventQueue_setEventRate(ASensorEventQueue *, const ASensor *, int32_t) { return -EINVAL; }
EXPORT ssize_t ASensorEventQueue_getEvents(ASensorEventQueue *, void *, size_t) { return 0; }
