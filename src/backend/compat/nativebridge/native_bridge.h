#pragma once

#include <cstdint>

void *NativeBridgeGetTrampoline(void *handle, const char *name, const char *shorty, uint32_t length);
const char *NativeBridgeGetError();
