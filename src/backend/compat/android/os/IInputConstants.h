#pragma once

#include <cstdint>

// The constants of IInputConstants.aidl that libinput uses.
namespace android::os::IInputConstants {

constexpr int32_t UNMULTIPLIED_DEFAULT_DISPATCHING_TIMEOUT_MILLIS = 5000;
constexpr int32_t INVALID_INPUT_EVENT_ID = 0;
constexpr int32_t POLICY_FLAG_INJECTED_FROM_ACCESSIBILITY = 0x20000;
constexpr int32_t INPUT_EVENT_FLAG_IS_ACCESSIBILITY_EVENT = 0x800;

}
