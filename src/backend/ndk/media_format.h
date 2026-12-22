#pragma once

#include <cstdint>

struct AMediaFormat;

constexpr int media_error_invalid_parameter = -10004;

extern "C" {
AMediaFormat *AMediaFormat_new();
bool AMediaFormat_getInt32(AMediaFormat *format, const char *name, int32_t *out);
void AMediaFormat_setInt32(AMediaFormat *format, const char *name, int32_t value);
void AMediaFormat_setString(AMediaFormat *format, const char *name, const char *value);
}
