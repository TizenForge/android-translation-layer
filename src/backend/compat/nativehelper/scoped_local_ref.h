#pragma once

#include_next <nativehelper/scoped_local_ref.h>

template <typename T> bool operator!=(const ScopedLocalRef<T> &ref, std::nullptr_t) { return ref.get() != nullptr; }
