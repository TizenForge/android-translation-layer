/* The input devices of Android 12: the parts of EventHub, InputReader with KeyboardInputMapper and
   JoystickInputMapper, and the key repeat counting of InputDispatcher. The host gives the evdev description
   and the evdev events of each device, as EventHub reads them from /dev/input. */

#include <map>
#include <memory>
#include <mutex>
#include <sstream>

#include <android_view_InputDevice.h>
#include <input/InputDevice.h>
#include <input/KeyCharacterMap.h>
#include <input/KeyLayoutMap.h>
#include <input/Keyboard.h>
#include <linux/input.h>
#undef LOG

#include "backend.h"

using namespace android;

namespace {

constexpr int32_t NO_BUILT_IN_KEYBOARD = -2;

enum DeviceClass : uint32_t {
	CLASS_KEYBOARD = 0x1,
	CLASS_ALPHAKEY = 0x2,
	CLASS_TOUCH = 0x4,
	CLASS_CURSOR = 0x8,
	CLASS_TOUCH_MT = 0x10,
	CLASS_DPAD = 0x20,
	CLASS_GAMEPAD = 0x40,
	CLASS_SWITCH = 0x80,
	CLASS_JOYSTICK = 0x100,
	CLASS_VIBRATOR = 0x200,
	CLASS_MIC = 0x400,
	CLASS_EXTERNAL_STYLUS = 0x800,
	CLASS_ROTARY_ENCODER = 0x1000,
	CLASS_SENSOR = 0x2000,
	CLASS_VIRTUAL = 0x40000000,
	CLASS_EXTERNAL = 0x80000000,
};

std::string sha1(const std::string &message)
{
	uint32_t h[5] = {0x67452301, 0xEFCDAB89, 0x98BADCFE, 0x10325476, 0xC3D2E1F0};
	std::string data = message;
	uint64_t bits = (uint64_t)message.size() * 8;
	data += '\x80';
	while (data.size() % 64 != 56)
		data += '\0';
	for (int i = 7; i >= 0; i--)
		data += (char)(bits >> (i * 8));
	auto rol = [](uint32_t v, int s) { return (v << s) | (v >> (32 - s)); };
	for (size_t chunk = 0; chunk < data.size(); chunk += 64) {
		uint32_t w[80];
		for (int i = 0; i < 16; i++)
			w[i] = (uint8_t)data[chunk + 4 * i] << 24 | (uint8_t)data[chunk + 4 * i + 1] << 16 | (uint8_t)data[chunk + 4 * i + 2] << 8 | (uint8_t)data[chunk + 4 * i + 3];
		for (int i = 16; i < 80; i++)
			w[i] = rol(w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16], 1);
		uint32_t a = h[0], b = h[1], c = h[2], d = h[3], e = h[4];
		for (int i = 0; i < 80; i++) {
			uint32_t f, k;
			if (i < 20)
				f = (b & c) | (~b & d), k = 0x5A827999;
			else if (i < 40)
				f = b ^ c ^ d, k = 0x6ED9EBA1;
			else if (i < 60)
				f = (b & c) | (b & d) | (c & d), k = 0x8F1BBCDC;
			else
				f = b ^ c ^ d, k = 0xCA62C1D6;
			uint32_t temp = rol(a, 5) + f + e + k + w[i];
			e = d;
			d = c;
			c = rol(b, 30);
			b = a;
			a = temp;
		}
		h[0] += a, h[1] += b, h[2] += c, h[3] += d, h[4] += e;
	}
	char out[41];
	for (int i = 0; i < 5; i++)
		snprintf(out + 8 * i, 9, "%08x", h[i]);
	return out;
}

template <size_t N> struct BitArray {
	uint8_t bytes[(N + 7) / 8] = {};
	bool test(size_t bit) const { return bit < N && (bytes[bit / 8] >> (bit % 8)) & 1; }
	bool any(size_t start, size_t end) const
	{
		for (size_t i = start; i < end && i < N; i++)
			if (test(i))
				return true;
		return false;
	}
	void load(const unsigned char *src, size_t size) { memcpy(bytes, src, std::min(size, sizeof(bytes))); }
};

struct RawAbsoluteAxisInfo {
	bool valid = false;
	int32_t minValue = 0, maxValue = 0, flat = 0, fuzz = 0, resolution = 0;
};

/* EventHub::Device. The host owns the device node and reads it; its handle stands for the file descriptor. */
struct HubDevice {
	int host_handle;
	int32_t id;
	InputDeviceIdentifier identifier;
	uint32_t classes = 0;
	BitArray<KEY_MAX + 1> keyBitmask;
	BitArray<ABS_MAX + 1> absBitmask;
	BitArray<REL_MAX + 1> relBitmask;
	BitArray<SW_MAX + 1> swBitmask;
	BitArray<LED_MAX + 1> ledBitmask;
	BitArray<FF_MAX + 1> ffBitmask;
	BitArray<MSC_MAX + 1> mscBitmask;
	BitArray<INPUT_PROP_MAX + 1> propBitmask;
	atltv_abs_info abs[ABS_MAX + 1] = {};
	std::string configurationFile;
	std::unique_ptr<PropertyMap> configuration;
	KeyMap keyMap;
	int32_t controllerNumber = 0;
	uint8_t keyState[(KEY_MAX + 1) / 8] = {};

	std::shared_ptr<KeyCharacterMap> getKeyCharacterMap() const { return keyMap.keyCharacterMap; }

	bool hasKeycodeLocked(int keycode) const
	{
		if (!keyMap.haveKeyLayout())
			return false;
		std::vector<int32_t> scanCodes;
		keyMap.keyLayoutMap->findScanCodesForKey(keycode, &scanCodes);
		for (size_t i = 0; i < scanCodes.size() && i <= KEY_MAX; i++) {
			int32_t sc = scanCodes[i];
			if (sc >= 0 && sc <= KEY_MAX && keyBitmask.test(sc))
				return true;
		}
		return false;
	}

	void loadConfigurationLocked(const char *host_configuration)
	{
		configurationFile = getInputDeviceConfigurationFilePathByDeviceIdentifier(identifier, InputDeviceConfigurationFileType::CONFIGURATION);
		if (!configurationFile.empty()) {
			if (auto loaded = PropertyMap::load(configurationFile.c_str()); loaded.ok())
				configuration = std::move(*loaded);
			else
				LOG("input: Error loading input device configuration file for device '%s'.  Using default configuration.", identifier.name.c_str());
		} else if (host_configuration && *host_configuration) {
			// A device of the TV has no file in the AOSP data; the host gives the lines that its file would have.
			configurationFile = "<host>";
			configuration = std::make_unique<PropertyMap>();
			std::istringstream lines(host_configuration);
			for (std::string key, equals, value; lines >> key >> equals >> value;)
				configuration->addProperty(String8(key.c_str()), String8(value.c_str()));
		}
	}

	bool isExternalDeviceLocked() const
	{
		if (configuration) {
			bool value;
			if (configuration->tryGetProperty(String8("device.internal"), value))
				return !value;
		}
		return identifier.bus == BUS_USB || identifier.bus == BUS_BLUETOOTH;
	}

	bool deviceHasMicLocked() const
	{
		if (configuration) {
			bool value;
			if (configuration->tryGetProperty(String8("audio.mic"), value))
				return value;
		}
		return false;
	}

	RawAbsoluteAxisInfo getAbsoluteAxisInfo(int axis) const
	{
		RawAbsoluteAxisInfo info;
		if (axis >= 0 && axis <= ABS_MAX && absBitmask.test(axis) && abs[axis].minimum != abs[axis].maximum) {
			info.valid = true;
			info.minValue = abs[axis].minimum;
			info.maxValue = abs[axis].maximum;
			info.flat = abs[axis].flat;
			info.fuzz = abs[axis].fuzz;
			info.resolution = abs[axis].resolution;
		}
		return info;
	}

	bool mapKey(int32_t scanCode, int32_t usageCode, int32_t metaState, int32_t *outKeycode, int32_t *outMetaState, uint32_t *outFlags) const
	{
		bool found = false;
		const auto &kcm = getKeyCharacterMap();
		if (kcm && kcm->mapKey(scanCode, usageCode, outKeycode) == OK) {
			*outFlags = 0;
			found = true;
		}
		if (!found && keyMap.haveKeyLayout() && keyMap.keyLayoutMap->mapKey(scanCode, usageCode, outKeycode, outFlags) == OK)
			found = true;
		if (found) {
			if (kcm)
				kcm->tryRemapKey(*outKeycode, metaState, outKeycode, outMetaState);
			else
				*outMetaState = metaState;
		} else {
			*outKeycode = 0;
			*outFlags = 0;
			*outMetaState = metaState;
		}
		return found;
	}

	bool mapAxis(int32_t scanCode, AxisInfo *outAxisInfo) const { return keyMap.haveKeyLayout() && keyMap.keyLayoutMap->mapAxis(scanCode, outAxisInfo) == OK; }

	bool markSupportedKeyCodes(size_t numCodes, const int32_t *keyCodes, uint8_t *outFlags) const
	{
		if (!keyMap.haveKeyLayout())
			return false;
		std::vector<int32_t> scanCodes;
		for (size_t codeIndex = 0; codeIndex < numCodes; codeIndex++) {
			scanCodes.clear();
			keyMap.keyLayoutMap->findScanCodesForKey(keyCodes[codeIndex], &scanCodes);
			for (int32_t sc : scanCodes) {
				if (keyBitmask.test(sc)) {
					outFlags[codeIndex] = 1;
					break;
				}
			}
		}
		return true;
	}
};

uint32_t getAbsAxisUsage(int32_t axis, uint32_t deviceClasses)
{
	if (deviceClasses & CLASS_TOUCH) {
		switch (axis) {
		case ABS_X:
		case ABS_Y:
		case ABS_PRESSURE:
		case ABS_TOOL_WIDTH:
		case ABS_DISTANCE:
		case ABS_TILT_X:
		case ABS_TILT_Y:
		case ABS_MT_SLOT:
		case ABS_MT_TOUCH_MAJOR:
		case ABS_MT_TOUCH_MINOR:
		case ABS_MT_WIDTH_MAJOR:
		case ABS_MT_WIDTH_MINOR:
		case ABS_MT_ORIENTATION:
		case ABS_MT_POSITION_X:
		case ABS_MT_POSITION_Y:
		case ABS_MT_TOOL_TYPE:
		case ABS_MT_BLOB_ID:
		case ABS_MT_TRACKING_ID:
		case ABS_MT_PRESSURE:
		case ABS_MT_DISTANCE:
			return CLASS_TOUCH;
		}
	}
	if (deviceClasses & CLASS_SENSOR) {
		switch (axis) {
		case ABS_X:
		case ABS_Y:
		case ABS_Z:
		case ABS_RX:
		case ABS_RY:
		case ABS_RZ:
			return CLASS_SENSOR;
		}
	}
	if ((deviceClasses & CLASS_EXTERNAL_STYLUS) && axis == ABS_PRESSURE)
		return CLASS_EXTERNAL_STYLUS;
	return deviceClasses & CLASS_JOYSTICK;
}

const int32_t GAMEPAD_KEYCODES[] = {
	AKEYCODE_BUTTON_A, AKEYCODE_BUTTON_B, AKEYCODE_BUTTON_C,
	AKEYCODE_BUTTON_X, AKEYCODE_BUTTON_Y, AKEYCODE_BUTTON_Z,
	AKEYCODE_BUTTON_L1, AKEYCODE_BUTTON_R1,
	AKEYCODE_BUTTON_L2, AKEYCODE_BUTTON_R2,
	AKEYCODE_BUTTON_THUMBL, AKEYCODE_BUTTON_THUMBR,
	AKEYCODE_BUTTON_START, AKEYCODE_BUTTON_SELECT, AKEYCODE_BUTTON_MODE,
};

struct RawEvent {
	int64_t when;
	int32_t type;
	int32_t code;
	int32_t value;
};

struct KeyArgs {
	int64_t when;
	int32_t deviceId;
	uint32_t source;
	uint32_t policyFlags;
	int32_t action;
	int32_t flags;
	int32_t keyCode;
	int32_t scanCode;
	int32_t metaState;
	int64_t downTime;
};

struct MotionArgs {
	int64_t when;
	int32_t deviceId;
	uint32_t source;
	int32_t metaState;
	int32_t buttonState;
	std::vector<std::pair<int32_t, float>> axes;
	int32_t action = AMOTION_EVENT_ACTION_MOVE;
};

/* A std::unordered_map<int32_t, V> with the iteration order of libc++. JoystickInputMapper::mAxes is such a map,
   and its order gives the order of the motion ranges and of the generic axis ids. */
template <typename V> class LibcxxIntMap {
	static constexpr int64_t BEFORE = INT64_MIN, NONE = INT64_MAX;
	std::map<int32_t, V> values;
	std::map<int64_t, int64_t> next{{BEFORE, NONE}};
	std::vector<int64_t> buckets;

	static size_t nextPrime(size_t n)
	{
		for (;; n++) {
			bool prime = n >= 2;
			for (size_t d = 2; d * d <= n && prime; d++)
				prime = n % d != 0;
			if (prime)
				return n;
		}
	}
	static bool isHashPower2(size_t bc) { return bc > 2 && !(bc & (bc - 1)); }
	static size_t constrainHash(int64_t key, size_t bc)
	{
		size_t h = (size_t)(int32_t)key;
		return !(bc & (bc - 1)) ? h & (bc - 1) : (h < bc ? h : h % bc);
	}

	void doRehash(size_t nbc)
	{
		buckets.assign(nbc, NONE);
		int64_t pp = BEFORE;
		int64_t cp = next[pp];
		if (cp == NONE)
			return;
		size_t chash = constrainHash(cp, nbc);
		buckets[chash] = pp;
		size_t phash = chash;
		for (pp = cp, cp = next[cp]; cp != NONE; cp = next[pp]) {
			chash = constrainHash(cp, nbc);
			if (chash == phash) {
				pp = cp;
			} else if (buckets[chash] == NONE) {
				buckets[chash] = pp;
				pp = cp;
				phash = chash;
			} else {
				next[pp] = next[cp];
				next[cp] = next[buckets[chash]];
				next[buckets[chash]] = cp;
			}
		}
	}

	void rehash(size_t n)
	{
		if (n == 1)
			n = 2;
		else if (n & (n - 1))
			n = nextPrime(n);
		if (n > buckets.size())
			doRehash(n);
	}

public:
	class iterator {
		LibcxxIntMap *map;
		int64_t key;
		friend class LibcxxIntMap;

	public:
		iterator(LibcxxIntMap *map, int64_t key) : map(map), key(key) {}
		std::pair<const int32_t, V> &operator*() const { return *map->values.find((int32_t)key); }
		std::pair<const int32_t, V> *operator->() const { return &**this; }
		iterator &operator++()
		{
			key = map->next[key];
			return *this;
		}
		iterator operator++(int)
		{
			iterator old = *this;
			++*this;
			return old;
		}
		bool operator==(const iterator &other) const { return key == other.key; }
		bool operator!=(const iterator &other) const { return key != other.key; }
	};

	iterator begin() { return iterator(this, next[BEFORE]); }
	iterator end() { return iterator(this, NONE); }
	size_t size() const { return values.size(); }
	iterator find(int32_t key) { return values.count(key) ? iterator(this, key) : end(); }

	void insert(std::pair<int32_t, V> entry)
	{
		if (values.count(entry.first))
			return;
		size_t bc = buckets.size();
		if (values.size() + 1 > bc || bc == 0) {
			rehash(std::max<size_t>(2 * bc + !isHashPower2(bc), values.size() + 1));
			bc = buckets.size();
		}
		int64_t key = entry.first;
		values.insert(std::move(entry));
		size_t chash = constrainHash(key, bc);
		int64_t pn = buckets[chash];
		if (pn == NONE) {
			pn = BEFORE;
			next[key] = next[pn];
			next[pn] = key;
			buckets[chash] = pn;
			if (next[key] != NONE)
				buckets[constrainHash(next[key], bc)] = key;
		} else {
			next[key] = next[pn];
			next[pn] = key;
		}
	}

	iterator erase(iterator it)
	{
		int64_t cn = it.key;
		size_t bc = buckets.size();
		size_t chash = constrainHash(cn, bc);
		int64_t pn = buckets[chash];
		while (next[pn] != cn)
			pn = next[pn];
		if (pn == BEFORE || constrainHash(pn, bc) != chash) {
			if (next[cn] == NONE || constrainHash(next[cn], bc) != chash)
				buckets[chash] = NONE;
		}
		if (next[cn] != NONE) {
			size_t nhash = constrainHash(next[cn], bc);
			if (nhash != chash)
				buckets[nhash] = pn;
		}
		int64_t following = next[cn];
		next[pn] = following;
		next.erase(cn);
		values.erase((int32_t)cn);
		return iterator(this, following);
	}
};

class Reader;
struct ReaderDevice;

/* InputMapper. */
struct Mapper {
	ReaderDevice &device;
	HubDevice &hub;
	Mapper(ReaderDevice &device, HubDevice &hub) : device(device), hub(hub) {}
	virtual ~Mapper() {}
	virtual uint32_t getSources() = 0;
	virtual void populateDeviceInfo(InputDeviceInfo *info) { info->addSource(getSources()); }
	virtual void configure() {}
	virtual void reset(int64_t) {}
	virtual void updateLedState(bool) {}
	virtual void process(const RawEvent &event) = 0;
	virtual bool markSupportedKeyCodes(uint32_t, size_t, const int32_t *, uint8_t *) { return false; }
	virtual int32_t getMetaState() { return 0; }
	virtual struct KeyboardMapper *asKeyboard() { return nullptr; }
};

void notify_key(const KeyArgs &args);
void notify_device_reset(int64_t when, int32_t deviceId);
void notify_motion(const MotionArgs &args);
int32_t global_meta_state();
void update_global_meta_state();
int32_t led_meta_state();
void update_led_meta_state(int32_t metaState);

/* InputDevice of InputReader. */
struct ReaderDevice {
	int32_t id;
	int32_t generation;
	InputDeviceIdentifier identifier;
	uint32_t classes = 0;
	bool isExternal = false;
	bool hasMic = false;
	bool enabled = true;
	int32_t controllerNumber = 0;
	struct Sub {
		HubDevice *hub;
		std::vector<std::unique_ptr<Mapper>> mappers;
	};
	std::vector<Sub> subs;

	bool isEnabled() const { return enabled; }

	bool isIgnored() const
	{
		for (const Sub &sub : subs)
			if (!sub.mappers.empty())
				return false;
		return true;
	}

	void getDeviceInfo(InputDeviceInfo *info)
	{
		info->initialize(id, generation, controllerNumber, identifier, "", isExternal, hasMic);
		info->setHasBattery(battery(nullptr, nullptr));
		for (Sub &sub : subs)
			for (auto &mapper : sub.mappers)
				mapper->populateDeviceInfo(info);
	}

	// The first device node of the host that has a battery.
	bool battery(int *capacity, int *status) const
	{
		for (const Sub &sub : subs)
			if (!(sub.hub->classes & CLASS_VIRTUAL) && atltv_input_battery(sub.hub->host_handle, capacity, status))
				return true;
		return false;
	}

	void updateLedState(bool reset)
	{
		for (Sub &sub : subs)
			for (auto &mapper : sub.mappers)
				mapper->updateLedState(reset);
	}

	int32_t getMetaState()
	{
		int32_t result = 0;
		for (Sub &sub : subs)
			for (auto &mapper : sub.mappers)
				result |= mapper->getMetaState();
		return result;
	}

	bool markSupportedKeyCodes(uint32_t sourceMask, size_t numCodes, const int32_t *keyCodes, uint8_t *outFlags)
	{
		bool result = false;
		for (Sub &sub : subs)
			for (auto &mapper : sub.mappers)
				if (mapper->getSources() & sourceMask)
					result |= mapper->markSupportedKeyCodes(sourceMask, numCodes, keyCodes, outFlags);
		return result;
	}
};

/* KeyboardInputMapper, for a display without rotation. */
struct KeyboardMapper : Mapper {
	uint32_t source;
	int32_t keyboardType;
	int32_t metaState = AMETA_NONE;
	int64_t downTime = 0;
	int32_t currentHidUsage = 0;
	struct KeyDown {
		int32_t keyCode;
		int32_t scanCode;
	};
	std::vector<KeyDown> keyDowns;
	bool handlesKeyRepeat = false;
	bool doNotWakeByDefault = false;

	KeyboardMapper(ReaderDevice &device, HubDevice &hub, uint32_t source, int32_t keyboardType) : Mapper(device, hub), source(source), keyboardType(keyboardType) {}

	uint32_t getSources() override { return source; }

	void populateDeviceInfo(InputDeviceInfo *info) override
	{
		Mapper::populateDeviceInfo(info);
		info->setKeyboardType(keyboardType);
		info->setKeyCharacterMap(hub.getKeyCharacterMap());
	}

	void configure() override
	{
		if (hub.configuration) {
			hub.configuration->tryGetProperty(String8("keyboard.handlesKeyRepeat"), handlesKeyRepeat);
			hub.configuration->tryGetProperty(String8("keyboard.doNotWakeByDefault"), doNotWakeByDefault);
		}
	}

	void reset(int64_t) override
	{
		metaState = AMETA_NONE;
		downTime = 0;
		keyDowns.clear();
		currentHidUsage = 0;
		updateLedState(true);
	}

	// The host sets no keyboard LED, so the LED part of updateLedStateForModifier is missing.
	void updateLedState(bool) override
	{
		metaState |= led_meta_state();
		const int32_t keyCodes[] = {AKEYCODE_CAPS_LOCK, AKEYCODE_NUM_LOCK, AKEYCODE_SCROLL_LOCK};
		const int32_t metaCodes[] = {AMETA_CAPS_LOCK_ON, AMETA_NUM_LOCK_ON, AMETA_SCROLL_LOCK_ON};
		uint8_t flags[3] = {};
		if (hub.markSupportedKeyCodes(3, keyCodes, flags))
			for (int i = 0; i < 3; i++)
				if (!flags[i])
					metaState &= ~metaCodes[i];
	}

	static bool isKeyboardOrGamepadKey(int32_t scanCode)
	{
		return scanCode < BTN_MOUSE || scanCode >= BTN_WHEEL || (scanCode >= BTN_MISC && scanCode < BTN_MOUSE) || (scanCode >= BTN_JOYSTICK && scanCode < BTN_DIGI);
	}

	static bool isMediaKey(int32_t keyCode)
	{
		switch (keyCode) {
		case 126: case 127: case 85: case 91: case 79: case 86: case 87: case 88: case 89: case 130: case 90: case 272: case 273: case 274: case 275: case 222: case 24: case 25: case 164: case 252: case 253: case 254:
			return true;
		}
		return false;
	}

	void process(const RawEvent &event) override
	{
		switch (event.type) {
		case EV_KEY: {
			int32_t scanCode = event.code;
			int32_t usageCode = currentHidUsage;
			currentHidUsage = 0;
			if (isKeyboardOrGamepadKey(scanCode))
				processKey(event.when, event.value != 0, scanCode, usageCode);
			break;
		}
		case EV_MSC:
			if (event.code == MSC_SCAN)
				currentHidUsage = event.value;
			break;
		case EV_SYN:
			if (event.code == SYN_REPORT)
				currentHidUsage = 0;
			break;
		}
	}

	ssize_t findKeyDown(int32_t scanCode)
	{
		for (size_t i = 0; i < keyDowns.size(); i++)
			if (keyDowns[i].scanCode == scanCode)
				return i;
		return -1;
	}

	void processKey(int64_t when, bool down, int32_t scanCode, int32_t usageCode)
	{
		int32_t keyCode, keyMetaState;
		uint32_t policyFlags;
		if (!hub.mapKey(scanCode, usageCode, metaState, &keyCode, &keyMetaState, &policyFlags)) {
			keyCode = AKEYCODE_UNKNOWN;
			keyMetaState = metaState;
			policyFlags = 0;
		}
		processMappedKey(when, down, scanCode, keyCode, keyMetaState, policyFlags);
	}

	void processMappedKey(int64_t when, bool down, int32_t scanCode, int32_t keyCode, int32_t keyMetaState, uint32_t policyFlags)
	{
		if (down) {
			ssize_t keyDownIndex = findKeyDown(scanCode);
			if (keyDownIndex >= 0)
				keyCode = keyDowns[keyDownIndex].keyCode;
			else
				keyDowns.push_back({keyCode, scanCode});
			downTime = when;
		} else {
			ssize_t keyDownIndex = findKeyDown(scanCode);
			if (keyDownIndex < 0) {
				LOG("input: Dropping key up from device %s because the key was not down.  keyCode=%d, scanCode=%d", hub.identifier.name.c_str(), keyCode, scanCode);
				return;
			}
			keyCode = keyDowns[keyDownIndex].keyCode;
			keyDowns.erase(keyDowns.begin() + keyDownIndex);
		}
		if (updateMetaStateIfNeeded(keyCode, down))
			keyMetaState = metaState;
		if (down && device.isExternal && !doNotWakeByDefault && !isMediaKey(keyCode))
			policyFlags |= POLICY_FLAG_WAKE;
		if (handlesKeyRepeat)
			policyFlags |= POLICY_FLAG_DISABLE_KEY_REPEAT;
		notify_key({when, device.id, source, policyFlags, down ? 0 : 1, AKEY_EVENT_FLAG_FROM_SYSTEM, keyCode, scanCode, keyMetaState, downTime});
	}

	bool updateMetaStateIfNeeded(int32_t keyCode, bool down)
	{
		int32_t oldMetaState = metaState;
		int32_t newMetaState = updateMetaState(keyCode, down, oldMetaState);
		int32_t metaStateChanged = oldMetaState ^ newMetaState;
		if (!metaStateChanged)
			return false;
		metaState = newMetaState;
		constexpr int32_t allLedMetaState = AMETA_CAPS_LOCK_ON | AMETA_NUM_LOCK_ON | AMETA_SCROLL_LOCK_ON;
		if (metaStateChanged & allLedMetaState)
			update_led_meta_state(newMetaState & allLedMetaState);
		update_global_meta_state();
		return true;
	}

	bool markSupportedKeyCodes(uint32_t, size_t numCodes, const int32_t *keyCodes, uint8_t *outFlags) override { return hub.markSupportedKeyCodes(numCodes, keyCodes, outFlags); }
	int32_t getMetaState() override { return metaState; }
	KeyboardMapper *asKeyboard() override { return this; }
};

/* JoystickInputMapper. */
struct JoystickMapper : Mapper {
	struct Axis {
		RawAbsoluteAxisInfo rawAxisInfo;
		AxisInfo axisInfo;
		bool explicitlyMapped;
		float scale, offset, highScale, highOffset;
		float min, max, flat, fuzz, resolution, filter;
		float currentValue = 0, newValue = 0, highCurrentValue = 0, highNewValue = 0;
		void resetValue() { currentValue = newValue = highCurrentValue = highNewValue = 0; }
	};
	LibcxxIntMap<Axis> axes;

	using Mapper::Mapper;

	uint32_t getSources() override { return AINPUT_SOURCE_JOYSTICK; }

	static int32_t getCompatAxis(int32_t axis)
	{
		switch (axis) {
		case AMOTION_EVENT_AXIS_LTRIGGER: return AMOTION_EVENT_AXIS_BRAKE;
		case AMOTION_EVENT_AXIS_RTRIGGER: return AMOTION_EVENT_AXIS_GAS;
		}
		return -1;
	}

	static void addMotionRange(int32_t axisId, const Axis &axis, InputDeviceInfo *info)
	{
		info->addMotionRange(axisId, AINPUT_SOURCE_JOYSTICK, axis.min, axis.max, axis.flat, axis.fuzz, axis.resolution);
		int32_t compatAxis = getCompatAxis(axisId);
		if (compatAxis >= 0)
			info->addMotionRange(compatAxis, AINPUT_SOURCE_JOYSTICK, axis.min, axis.max, axis.flat, axis.fuzz, axis.resolution);
	}

	void populateDeviceInfo(InputDeviceInfo *info) override
	{
		Mapper::populateDeviceInfo(info);
		for (auto &[raw, axis] : axes) {
			addMotionRange(axis.axisInfo.axis, axis, info);
			if (axis.axisInfo.mode == AxisInfo::MODE_SPLIT)
				addMotionRange(axis.axisInfo.highAxis, axis, info);
		}
	}

	static bool isCenteredAxis(int32_t axis)
	{
		switch (axis) {
		case AMOTION_EVENT_AXIS_X:
		case AMOTION_EVENT_AXIS_Y:
		case AMOTION_EVENT_AXIS_Z:
		case AMOTION_EVENT_AXIS_RX:
		case AMOTION_EVENT_AXIS_RY:
		case AMOTION_EVENT_AXIS_RZ:
		case AMOTION_EVENT_AXIS_HAT_X:
		case AMOTION_EVENT_AXIS_HAT_Y:
		case AMOTION_EVENT_AXIS_ORIENTATION:
		case AMOTION_EVENT_AXIS_RUDDER:
		case AMOTION_EVENT_AXIS_WHEEL:
			return true;
		default:
			return false;
		}
	}

	static Axis createAxis(const AxisInfo &axisInfo, const RawAbsoluteAxisInfo &rawAxisInfo, bool explicitlyMapped)
	{
		int32_t rawFlat = axisInfo.flatOverride < 0 ? rawAxisInfo.flat : axisInfo.flatOverride;
		float scale = std::numeric_limits<float>::signaling_NaN();
		float highScale = std::numeric_limits<float>::signaling_NaN();
		float highOffset = 0, offset = 0, min = 0;
		if (axisInfo.mode == AxisInfo::MODE_SPLIT) {
			scale = 1.0f / (axisInfo.splitValue - rawAxisInfo.minValue);
			highScale = 1.0f / (rawAxisInfo.maxValue - axisInfo.splitValue);
		} else if (isCenteredAxis(axisInfo.axis)) {
			scale = 2.0f / (rawAxisInfo.maxValue - rawAxisInfo.minValue);
			offset = (rawAxisInfo.minValue + rawAxisInfo.maxValue) * 0.5f * -scale;
			highOffset = offset;
			highScale = scale;
			min = -1.0f;
		} else {
			scale = 1.0f / (rawAxisInfo.maxValue - rawAxisInfo.minValue);
			highScale = scale;
		}
		constexpr float max = 1.0;
		const float flat = rawFlat * scale;
		const float fuzz = rawAxisInfo.fuzz * scale;
		const float resolution = rawAxisInfo.resolution * scale;
		const float filter = fuzz ? fuzz : flat * 0.25f;
		Axis axis{rawAxisInfo, axisInfo, explicitlyMapped, scale, offset, highScale, highOffset, min, max, flat, fuzz, resolution, filter};
		return axis;
	}

	bool haveAxis(int32_t axisId)
	{
		for (auto &[raw, axis] : axes)
			if (axis.axisInfo.axis == axisId || (axis.axisInfo.mode == AxisInfo::MODE_SPLIT && axis.axisInfo.highAxis == axisId))
				return true;
		return false;
	}

	void pruneAxes(bool ignoreExplicitlyMappedAxes)
	{
		while (axes.size() > PointerCoords::MAX_AXES) {
			auto it = axes.begin();
			if (ignoreExplicitlyMappedAxes && it->second.explicitlyMapped)
				continue;
			LOG("input: Discarding joystick '%s' axis %d because there are too many axes.", hub.identifier.name.c_str(), it->first);
			axes.erase(it);
		}
	}

	void configure() override
	{
		for (int32_t abs = 0; abs <= ABS_MAX; abs++) {
			if (!(getAbsAxisUsage(abs, device.classes) & CLASS_JOYSTICK))
				continue;
			RawAbsoluteAxisInfo rawAxisInfo = hub.getAbsoluteAxisInfo(abs);
			if (rawAxisInfo.valid) {
				AxisInfo axisInfo;
				bool explicitlyMapped = hub.mapAxis(abs, &axisInfo);
				if (!explicitlyMapped) {
					axisInfo.mode = AxisInfo::MODE_NORMAL;
					axisInfo.axis = -1;
				}
				axes.insert({abs, createAxis(axisInfo, rawAxisInfo, explicitlyMapped)});
			}
		}
		if (axes.size() > PointerCoords::MAX_AXES) {
			LOG("input: Joystick '%s' has %zu axes but the framework only supports a maximum of %d.", hub.identifier.name.c_str(), axes.size(), int(PointerCoords::MAX_AXES));
			pruneAxes(true);
			pruneAxes(false);
		}
		int32_t nextGenericAxisId = AMOTION_EVENT_AXIS_GENERIC_1;
		for (auto it = axes.begin(); it != axes.end();) {
			Axis &axis = it->second;
			if (axis.axisInfo.axis < 0) {
				while (nextGenericAxisId <= AMOTION_EVENT_AXIS_GENERIC_16 && haveAxis(nextGenericAxisId))
					nextGenericAxisId += 1;
				if (nextGenericAxisId <= AMOTION_EVENT_AXIS_GENERIC_16) {
					axis.axisInfo.axis = nextGenericAxisId;
					nextGenericAxisId += 1;
				} else {
					LOG("input: Ignoring joystick '%s' axis %d because all of the generic axis ids have already been assigned to other axes.", hub.identifier.name.c_str(), it->first);
					it = axes.erase(it);
					continue;
				}
			}
			it++;
		}
	}

	void reset(int64_t) override
	{
		for (auto &[raw, axis] : axes)
			axis.resetValue();
	}

	void process(const RawEvent &event) override
	{
		switch (event.type) {
		case EV_ABS: {
			auto it = axes.find(event.code);
			if (it == axes.end())
				break;
			Axis &axis = it->second;
			float newValue, highNewValue;
			switch (axis.axisInfo.mode) {
			case AxisInfo::MODE_INVERT:
				newValue = (axis.rawAxisInfo.maxValue - event.value) * axis.scale + axis.offset;
				highNewValue = 0.0f;
				break;
			case AxisInfo::MODE_SPLIT:
				if (event.value < axis.axisInfo.splitValue) {
					newValue = (axis.axisInfo.splitValue - event.value) * axis.scale + axis.offset;
					highNewValue = 0.0f;
				} else if (event.value > axis.axisInfo.splitValue) {
					newValue = 0.0f;
					highNewValue = (event.value - axis.axisInfo.splitValue) * axis.highScale + axis.highOffset;
				} else {
					newValue = 0.0f;
					highNewValue = 0.0f;
				}
				break;
			default:
				newValue = event.value * axis.scale + axis.offset;
				highNewValue = 0.0f;
				break;
			}
			axis.newValue = newValue;
			axis.highNewValue = highNewValue;
			break;
		}
		case EV_SYN:
			if (event.code == SYN_REPORT)
				sync(event.when, false);
			break;
		}
	}

	static void setPointerCoordsAxisValue(std::vector<std::pair<int32_t, float>> &coords, int32_t axis, float value)
	{
		auto set = [&](int32_t a) {
			for (auto &entry : coords)
				if (entry.first == a) {
					entry.second = value;
					return;
				}
			if (value != 0)
				coords.push_back({a, value});
		};
		set(axis);
		int32_t compatAxis = getCompatAxis(axis);
		if (compatAxis >= 0)
			set(compatAxis);
	}

	void sync(int64_t when, bool force)
	{
		if (!filterAxes(force))
			return;
		MotionArgs args{when, device.id, AINPUT_SOURCE_JOYSTICK, global_meta_state(), 0, {}};
		for (auto &[raw, axis] : axes) {
			setPointerCoordsAxisValue(args.axes, axis.axisInfo.axis, axis.currentValue);
			if (axis.axisInfo.mode == AxisInfo::MODE_SPLIT)
				setPointerCoordsAxisValue(args.axes, axis.axisInfo.highAxis, axis.highCurrentValue);
		}
		notify_motion(args);
	}

	static bool hasMovedNearerToValueWithinFilteredRange(float filter, float newValue, float currentValue, float thresholdValue)
	{
		float newDistance = fabs(newValue - thresholdValue);
		if (newDistance < filter) {
			float oldDistance = fabs(currentValue - thresholdValue);
			if (newDistance < oldDistance)
				return true;
		}
		return false;
	}

	static bool hasValueChangedSignificantly(float filter, float newValue, float currentValue, float min, float max)
	{
		if (newValue != currentValue) {
			if (fabs(newValue - currentValue) > filter || hasMovedNearerToValueWithinFilteredRange(filter, newValue, currentValue, min) || hasMovedNearerToValueWithinFilteredRange(filter, newValue, currentValue, max) || hasMovedNearerToValueWithinFilteredRange(filter, newValue, currentValue, 0))
				return true;
		}
		return false;
	}

	bool filterAxes(bool force)
	{
		bool atLeastOneSignificantChange = force;
		for (auto &[raw, axis] : axes) {
			if (force || hasValueChangedSignificantly(axis.filter, axis.newValue, axis.currentValue, axis.min, axis.max)) {
				axis.currentValue = axis.newValue;
				atLeastOneSignificantChange = true;
			}
			if (axis.axisInfo.mode == AxisInfo::MODE_SPLIT) {
				if (force || hasValueChangedSignificantly(axis.filter, axis.highNewValue, axis.highCurrentValue, axis.min, axis.max)) {
					axis.highCurrentValue = axis.highNewValue;
					atLeastOneSignificantChange = true;
				}
			}
		}
		return atLeastOneSignificantChange;
	}
};

/* EventHub and InputReader. All of it runs on the main thread, in the host dispatch. */
struct Input {
	std::map<int32_t, std::unique_ptr<HubDevice>> hubDevices;
	std::map<int, int32_t> hubIdByHostHandle;
	int32_t builtInKeyboardId = NO_BUILT_IN_KEYBOARD;
	int32_t nextDeviceId = 1;
	uint32_t controllerNumbers = 0;
	std::map<int32_t, std::shared_ptr<ReaderDevice>> readerDevices;
	int32_t nextInputDeviceId = END_RESERVED_ID;
	int32_t generation = 1;
	int32_t globalMetaState = 0;
	int32_t ledMetaState = AMETA_NUM_LOCK_ON;
	struct KeyMemento {
		int32_t deviceId;
		uint32_t source;
		int32_t keyCode, scanCode, metaState, flags;
		int64_t downTime;
	};
	std::vector<KeyMemento> keyMementos;
	std::vector<MotionArgs> motionMementos;
	struct LastKey {
		bool valid = false;
		int32_t deviceId, keyCode, repeatCount;
		uint32_t source;
		int32_t scanCode, metaState, flags;
		int64_t downTime;
	} lastKey;
};

Input &input()
{
	static auto *state = new Input;
	return *state;
}

// InputReader::mLock: the host thread changes the devices, and any app thread reads them.
std::recursive_mutex &input_lock()
{
	static auto *lock = new std::recursive_mutex;
	return *lock;
}

// QueuedInputListener: the reader gives its events to the dispatcher after it releases its lock.
std::vector<std::function<void()>> &queued_events()
{
	static auto *events = new std::vector<std::function<void()>>;
	return *events;
}

void flush_queued_events()
{
	std::vector<std::function<void()>> events;
	{
		std::lock_guard<std::recursive_mutex> lock(input_lock());
		events.swap(queued_events());
	}
	for (auto &event : events)
		event();
}

int32_t global_meta_state() { return input().globalMetaState; }

int32_t led_meta_state() { return input().ledMetaState; }

void update_led_meta_state(int32_t metaState)
{
	input().ledMetaState = metaState;
	for (auto &[id, device] : input().readerDevices)
		device->updateLedState(false);
}

void update_global_meta_state()
{
	int32_t state = 0;
	for (auto &[id, device] : input().readerDevices)
		state |= device->getMetaState();
	input().globalMetaState = state;
}

std::string generateDescriptor(InputDeviceIdentifier &identifier)
{
	char buf[64];
	snprintf(buf, sizeof(buf), ":%04x:%04x:", identifier.vendor, identifier.product);
	std::string raw = buf;
	if (!identifier.uniqueId.empty()) {
		raw += "uniqueId:";
		raw += identifier.uniqueId;
	} else if (identifier.nonce != 0) {
		snprintf(buf, sizeof(buf), "nonce:%04x", identifier.nonce);
		raw += buf;
	}
	if (identifier.vendor == 0 && identifier.product == 0) {
		if (!identifier.name.empty()) {
			raw += "name:";
			raw += identifier.name;
		} else if (!identifier.location.empty()) {
			raw += "location:";
			raw += identifier.location;
		}
	}
	identifier.descriptor = sha1(raw);
	return raw;
}

void assignDescriptorLocked(InputDeviceIdentifier &identifier)
{
	identifier.nonce = 0;
	generateDescriptor(identifier);
	if (identifier.uniqueId.empty()) {
		auto taken = [&]() {
			for (auto &[id, device] : input().hubDevices)
				if (device->identifier.descriptor == identifier.descriptor)
					return true;
			return false;
		};
		while (taken()) {
			identifier.nonce++;
			generateDescriptor(identifier);
		}
	}
}

int32_t getNextControllerNumberLocked(const std::string &name)
{
	uint32_t &numbers = input().controllerNumbers;
	if (numbers == 0xffffffffu) {
		LOG("input: Maximum number of controllers reached, assigning controller number 0 to device %s", name.c_str());
		return 0;
	}
	int bit = __builtin_ctz(~numbers);
	numbers |= 1u << bit;
	return bit + 1;
}

void releaseControllerNumberLocked(int32_t num)
{
	if (num > 0)
		input().controllerNumbers &= ~(1u << (num - 1));
}

/* InputReader::addDeviceLocked with InputDevice::addEventHubDevice and InputDevice::configure. */
void reader_add_device(int32_t eventHubId, HubDevice *hub)
{
	Input &in = input();
	std::shared_ptr<ReaderDevice> device;
	for (auto &[id, existing] : in.readerDevices) {
		if (!existing->identifier.descriptor.empty() && existing->identifier.descriptor == hub->identifier.descriptor) {
			device = existing;
			break;
		}
	}
	if (!device) {
		device = std::make_shared<ReaderDevice>();
		device->id = eventHubId < END_RESERVED_ID ? eventHubId : ++in.nextInputDeviceId;
		device->generation = ++in.generation;
		device->identifier = hub->identifier;
	}
	ReaderDevice::Sub sub{hub, {}};
	uint32_t classes = hub->classes;
	uint32_t keyboardSource = 0;
	int32_t keyboardType = AINPUT_KEYBOARD_TYPE_NON_ALPHABETIC;
	if (classes & CLASS_KEYBOARD)
		keyboardSource |= AINPUT_SOURCE_KEYBOARD;
	if (classes & CLASS_ALPHAKEY)
		keyboardType = AINPUT_KEYBOARD_TYPE_ALPHABETIC;
	if (classes & CLASS_DPAD)
		keyboardSource |= AINPUT_SOURCE_DPAD;
	if (classes & CLASS_GAMEPAD)
		keyboardSource |= AINPUT_SOURCE_GAMEPAD;
	if (keyboardSource != 0)
		sub.mappers.push_back(std::make_unique<KeyboardMapper>(*device, *hub, keyboardSource, keyboardType));
	if (classes & CLASS_JOYSTICK)
		sub.mappers.push_back(std::make_unique<JoystickMapper>(*device, *hub));
	device->subs.push_back(std::move(sub));
	in.readerDevices[eventHubId] = device;
	device->classes = 0;
	for (auto &s : device->subs)
		device->classes |= s.hub->classes;
	device->isExternal = device->classes & CLASS_EXTERNAL;
	device->hasMic = device->classes & CLASS_MIC;
	device->controllerNumber = 0;
	for (auto &s : device->subs)
		if (s.hub->controllerNumber)
			device->controllerNumber = s.hub->controllerNumber;
	for (auto &mapper : device->subs.back().mappers)
		mapper->configure();
	for (auto &s : device->subs)
		for (auto &mapper : s.mappers)
			mapper->reset(now_us() * 1000);
	update_global_meta_state();
	if (device->isIgnored())
		LOG("input: Device added: id=%d, eventHubId=%d, name='%s', descriptor='%s' (ignored non-input device)", device->id, eventHubId, hub->identifier.name.c_str(), hub->identifier.descriptor.c_str());
	else {
		InputDeviceInfo info;
		device->getDeviceInfo(&info);
		LOG("input: Device added: id=%d, eventHubId=%d, name='%s', descriptor='%s', sources=0x%08x, keyLayout='%s', keyCharacterMap='%s'", device->id, eventHubId, hub->identifier.name.c_str(), hub->identifier.descriptor.c_str(), info.getSources(), hub->keyMap.keyLayoutFile.c_str(), hub->keyMap.keyCharacterMapFile.c_str());
	}
}

/* EventHub::openDeviceLocked, with the ioctls answered by the description of the host. */
void open_device(const atltv_input_device &desc)
{
	Input &in = input();
	InputDeviceIdentifier identifier;
	identifier.name = desc.name ? desc.name : "";
	identifier.location = desc.location ? desc.location : "";
	identifier.uniqueId = desc.unique_id ? desc.unique_id : "";
	identifier.bus = desc.bus;
	identifier.vendor = desc.vendor;
	identifier.product = desc.product;
	identifier.version = desc.version;
	assignDescriptorLocked(identifier);

	auto device = std::make_unique<HubDevice>();
	device->host_handle = desc.id;
	device->id = in.nextDeviceId++;
	device->identifier = identifier;
	device->loadConfigurationLocked(desc.configuration);
	device->keyBitmask.load(desc.key_bits, sizeof(desc.key_bits));
	device->absBitmask.load(desc.abs_bits, sizeof(desc.abs_bits));
	device->relBitmask.load(desc.rel_bits, sizeof(desc.rel_bits));
	device->swBitmask.load(desc.sw_bits, sizeof(desc.sw_bits));
	device->ledBitmask.load(desc.led_bits, sizeof(desc.led_bits));
	device->ffBitmask.load(desc.ff_bits, sizeof(desc.ff_bits));
	device->mscBitmask.load(desc.msc_bits, sizeof(desc.msc_bits));
	device->propBitmask.load(desc.prop_bits, sizeof(desc.prop_bits));
	memcpy(device->abs, desc.abs, sizeof(device->abs));

	bool haveKeyboardKeys = device->keyBitmask.any(0, BTN_MISC) || device->keyBitmask.any(BTN_WHEEL, KEY_MAX + 1);
	bool haveGamepadButtons = device->keyBitmask.any(BTN_MISC, BTN_MOUSE) || device->keyBitmask.any(BTN_JOYSTICK, BTN_DIGI);
	if (haveKeyboardKeys || haveGamepadButtons)
		device->classes |= CLASS_KEYBOARD;
	if (device->keyBitmask.test(BTN_MOUSE) && device->relBitmask.test(REL_X) && device->relBitmask.test(REL_Y))
		device->classes |= CLASS_CURSOR;
	String8 deviceType;
	if (device->configuration && device->configuration->tryGetProperty(String8("device.type"), deviceType) && deviceType == "rotaryEncoder")
		device->classes |= CLASS_ROTARY_ENCODER;
	if (device->absBitmask.test(ABS_MT_POSITION_X) && device->absBitmask.test(ABS_MT_POSITION_Y)) {
		if (device->keyBitmask.test(BTN_TOUCH) || !haveGamepadButtons)
			device->classes |= CLASS_TOUCH | CLASS_TOUCH_MT;
	} else if (device->keyBitmask.test(BTN_TOUCH) && device->absBitmask.test(ABS_X) && device->absBitmask.test(ABS_Y)) {
		device->classes |= CLASS_TOUCH;
	} else if ((device->absBitmask.test(ABS_PRESSURE) || device->keyBitmask.test(BTN_TOUCH)) && !device->absBitmask.test(ABS_X) && !device->absBitmask.test(ABS_Y)) {
		device->classes |= CLASS_EXTERNAL_STYLUS;
		device->classes &= ~CLASS_KEYBOARD;
	}
	if (haveGamepadButtons) {
		uint32_t assumedClasses = device->classes | CLASS_JOYSTICK;
		for (int i = 0; i <= ABS_MAX; i++) {
			if (device->absBitmask.test(i) && (getAbsAxisUsage(i, assumedClasses) & CLASS_JOYSTICK)) {
				device->classes = assumedClasses;
				break;
			}
		}
	}
	if (device->propBitmask.test(INPUT_PROP_ACCELEROMETER))
		device->classes |= CLASS_SENSOR;
	if (device->swBitmask.any(0, SW_MAX + 1))
		device->classes |= CLASS_SWITCH;
	if (device->ffBitmask.test(FF_RUMBLE))
		device->classes |= CLASS_VIBRATOR;

	bool keyMapLoaded = false;
	if (device->classes & (CLASS_KEYBOARD | CLASS_JOYSTICK | CLASS_SENSOR))
		keyMapLoaded = device->keyMap.load(device->identifier, device->configuration.get()) == OK;
	if (device->classes & CLASS_KEYBOARD) {
		if (keyMapLoaded && in.builtInKeyboardId == NO_BUILT_IN_KEYBOARD && isEligibleBuiltInKeyboard(device->identifier, device->configuration.get(), &device->keyMap))
			in.builtInKeyboardId = device->id;
		if (device->hasKeycodeLocked(AKEYCODE_Q))
			device->classes |= CLASS_ALPHAKEY;
		if (device->hasKeycodeLocked(AKEYCODE_DPAD_UP) && device->hasKeycodeLocked(AKEYCODE_DPAD_DOWN) && device->hasKeycodeLocked(AKEYCODE_DPAD_LEFT) && device->hasKeycodeLocked(AKEYCODE_DPAD_RIGHT) && device->hasKeycodeLocked(AKEYCODE_DPAD_CENTER))
			device->classes |= CLASS_DPAD;
		for (int32_t keyCode : GAMEPAD_KEYCODES) {
			if (device->hasKeycodeLocked(keyCode)) {
				device->classes |= CLASS_GAMEPAD;
				break;
			}
		}
	}
	if (device->classes == 0) {
		LOG("input: Dropping device: id=%d, name='%s'", device->id, device->identifier.name.c_str());
		return;
	}
	if (device->deviceHasMicLocked())
		device->classes |= CLASS_MIC;
	if (device->isExternalDeviceLocked())
		device->classes |= CLASS_EXTERNAL;
	if ((device->classes & (CLASS_JOYSTICK | CLASS_DPAD)) && (device->classes & CLASS_GAMEPAD))
		device->controllerNumber = getNextControllerNumberLocked(device->identifier.name);
	LOG("input: New device: id=%d, name='%s', classes=0x%08x, configuration='%s', keyLayout='%s', keyCharacterMap='%s', builtinKeyboard=%s", device->id, device->identifier.name.c_str(), device->classes, device->configurationFile.c_str(), device->keyMap.keyLayoutFile.c_str(), device->keyMap.keyCharacterMapFile.c_str(), in.builtInKeyboardId == device->id ? "true" : "false");
	int32_t eventHubId = device->id == in.builtInKeyboardId ? BUILT_IN_KEYBOARD_ID : device->id;
	HubDevice *hub = device.get();
	in.hubIdByHostHandle[desc.id] = eventHubId;
	in.hubDevices[eventHubId] = std::move(device);
	reader_add_device(eventHubId, hub);
}

/* EventHub::createVirtualKeyboardLocked. */
void create_virtual_keyboard()
{
	Input &in = input();
	auto device = std::make_unique<HubDevice>();
	device->host_handle = 0;
	device->id = VIRTUAL_KEYBOARD_ID;
	device->identifier.name = "Virtual";
	device->identifier.uniqueId = "<virtual>";
	assignDescriptorLocked(device->identifier);
	device->classes = CLASS_KEYBOARD | CLASS_ALPHAKEY | CLASS_DPAD | CLASS_VIRTUAL;
	device->keyMap.load(device->identifier, nullptr);
	HubDevice *hub = device.get();
	in.hubDevices[VIRTUAL_KEYBOARD_ID] = std::move(device);
	reader_add_device(VIRTUAL_KEYBOARD_ID, hub);
}

/* EventHub::closeDeviceLocked and InputReader::removeDeviceLocked. */
void close_device(int host_handle)
{
	Input &in = input();
	auto it = in.hubIdByHostHandle.find(host_handle);
	if (it == in.hubIdByHostHandle.end())
		return;
	int32_t eventHubId = it->second;
	in.hubIdByHostHandle.erase(it);
	auto hub = std::move(in.hubDevices[eventHubId]);
	in.hubDevices.erase(eventHubId);
	if (hub->id == in.builtInKeyboardId)
		in.builtInKeyboardId = NO_BUILT_IN_KEYBOARD;
	releaseControllerNumberLocked(hub->controllerNumber);
	auto device = in.readerDevices[eventHubId];
	in.readerDevices.erase(eventHubId);
	auto &subs = device->subs;
	subs.erase(std::remove_if(subs.begin(), subs.end(), [&](const ReaderDevice::Sub &s) { return s.hub == hub.get(); }), subs.end());
	LOG("input: Device removed: id=%d, eventHubId=%d, name='%s'", device->id, eventHubId, hub->identifier.name.c_str());
	if (in.lastKey.valid && in.lastKey.deviceId == device->id)
		in.lastKey.valid = false;
	notify_device_reset(now_us() * 1000, device->id);
	update_global_meta_state();
}

ReaderDevice *find_device(int32_t deviceId)
{
	for (auto &[hubId, device] : input().readerDevices)
		if (device->id == deviceId)
			return device.get();
	return nullptr;
}

std::vector<int32_t> device_ids()
{
	std::vector<int32_t> ids;
	for (auto &[hubId, device] : input().readerDevices)
		if (!device->isIgnored() && std::find(ids.begin(), ids.end(), device->id) == ids.end())
			ids.push_back(device->id);
	return ids;
}

void process_events(int host_handle, const RawEvent &event)
{
	Input &in = input();
	auto it = in.hubIdByHostHandle.find(host_handle);
	if (it == in.hubIdByHostHandle.end())
		return;
	auto device = in.readerDevices[it->second];
	if (device->isIgnored())
		return;
	HubDevice *hub = in.hubDevices[it->second].get();
	for (auto &sub : device->subs)
		if (sub.hub == hub)
			for (auto &mapper : sub.mappers)
				mapper->process(event);
}

/* The repeat count and the long press flag of InputDispatcher::dispatchKeyLocked. */
/* InputState::trackKey of InputDispatcher. */
void track_key(const KeyArgs &args, int32_t flags)
{
	auto &mementos = input().keyMementos;
	auto it = std::find_if(mementos.begin(), mementos.end(), [&](const Input::KeyMemento &m) { return m.deviceId == args.deviceId && m.source == args.source && m.keyCode == args.keyCode && m.scanCode == args.scanCode; });
	if (it != mementos.end())
		mementos.erase(it);
	if (args.action == 0)
		mementos.push_back({args.deviceId, args.source, args.keyCode, args.scanCode, args.metaState, flags, args.downTime});
}

/* InputState::trackMotion of InputDispatcher, for a joystick that sends moves without a down. */
void track_motion(const MotionArgs &args)
{
	auto &mementos = input().motionMementos;
	auto it = std::find_if(mementos.begin(), mementos.end(), [&](const MotionArgs &m) { return m.deviceId == args.deviceId && m.source == args.source; });
	if (args.action == AMOTION_EVENT_ACTION_CANCEL) {
		if (it != mementos.end())
			mementos.erase(it);
	} else if (it != mementos.end()) {
		*it = args;
	} else {
		mementos.push_back(args);
	}
}

/* InputDispatcher::notifyDeviceReset: synthesizeCancelationEventsForAllConnectionsLocked with CANCEL_ALL_EVENTS for the device. */
void notify_device_reset(int64_t when, int32_t deviceId)
{
	Input &in = input();
	std::vector<Input::KeyMemento> keys;
	for (auto it = in.keyMementos.begin(); it != in.keyMementos.end();)
		if (it->deviceId == deviceId) {
			keys.push_back(*it);
			it = in.keyMementos.erase(it);
		} else {
			it++;
		}
	for (const Input::KeyMemento &m : keys)
		queued_events().push_back([m, when] { dispatch_input_key(m.deviceId, m.source, m.keyCode, m.scanCode, false, 0, m.metaState, m.flags | AKEY_EVENT_FLAG_CANCELED, m.downTime / 1000000, when / 1000000); });
	std::vector<MotionArgs> motions;
	for (auto it = in.motionMementos.begin(); it != in.motionMementos.end();)
		if (it->deviceId == deviceId) {
			motions.push_back(*it);
			it = in.motionMementos.erase(it);
		} else {
			it++;
		}
	for (MotionArgs m : motions) {
		m.when = when;
		m.action = AMOTION_EVENT_ACTION_CANCEL;
		m.metaState = 0;
		m.buttonState = 0;
		notify_motion(m);
	}
}

void notify_key(const KeyArgs &args)
{
	Input &in = input();
	int32_t repeatCount = 0;
	int32_t flags = args.flags;
	if (args.action == 0) {
		if (!(args.policyFlags & POLICY_FLAG_DISABLE_KEY_REPEAT)) {
			if (in.lastKey.valid && in.lastKey.keyCode == args.keyCode && in.lastKey.deviceId == args.deviceId)
				repeatCount = in.lastKey.repeatCount + 1;
			in.lastKey = {true, args.deviceId, args.keyCode, repeatCount, args.source, args.scanCode, args.metaState, args.flags, args.downTime};
		}
	} else if (!(in.lastKey.valid && in.lastKey.deviceId != args.deviceId)) {
		in.lastKey.valid = false;
	}
	if (repeatCount == 1)
		flags |= AKEY_EVENT_FLAG_LONG_PRESS;
	else
		flags &= ~AKEY_EVENT_FLAG_LONG_PRESS;
	track_key(args, flags);
	queued_events().push_back([args, repeatCount, flags] { dispatch_input_key(args.deviceId, args.source, args.keyCode, args.scanCode, args.action == 0, repeatCount, args.metaState, flags, args.downTime / 1000000, args.when / 1000000); });
}

void notify_motion(const MotionArgs &args)
{
	track_motion(args);
	std::vector<int> axes;
	std::vector<float> values;
	for (auto &[axis, value] : args.axes) {
		axes.push_back(axis);
		values.push_back(value);
	}
	queued_events().push_back([args, axes, values] { dispatch_input_motion(args.deviceId, args.source, args.action, args.metaState, args.buttonState, args.when / 1000000, axes, values); });
}

/* InputDispatcher::synthesizeKeyRepeatLocked: a repeat of the last key down that the host timed. */
void synthesize_key_repeat(int64_t when)
{
	Input &in = input();
	if (!in.lastKey.valid)
		return;
	in.lastKey.repeatCount++;
	int32_t flags = in.lastKey.flags;
	if (in.lastKey.repeatCount == 1)
		flags |= AKEY_EVENT_FLAG_LONG_PRESS;
	else
		flags &= ~AKEY_EVENT_FLAG_LONG_PRESS;
	Input::LastKey key = in.lastKey;
	queued_events().push_back([key, flags, when] { dispatch_input_key(key.deviceId, key.source, key.keyCode, key.scanCode, true, key.repeatCount, key.metaState, flags, key.downTime / 1000000, when / 1000000); });
}

}

namespace {

void report_devices_changed()
{
	std::vector<jint> idsAndGenerations;
	for (int32_t id : device_ids()) {
		idsAndGenerations.push_back(id);
		idsAndGenerations.push_back(find_device(id)->generation);
	}
	run_on_main([idsAndGenerations](JNIEnv *env) {
		jintArray array = env->NewIntArray(idsAndGenerations.size());
		env->SetIntArrayRegion(array, 0, idsAndGenerations.size(), idsAndGenerations.data());
		jclass cls = find_class(env, "android/hardware/input/InputManager");
		static jmethodID changed = env->GetStaticMethodID(cls, "atlInputDevicesChanged", "([I)V");
		env->CallStaticVoidMethod(cls, changed, array);
		check_uncaught(env, "InputManager.atlInputDevicesChanged");
		env->DeleteLocalRef(array);
	});
}

bool key_held;

void on_device_added(void *, const atltv_input_device *device)
{
	{
		std::lock_guard<std::recursive_mutex> lock(input_lock());
		open_device(*device);
		report_devices_changed();
	}
	flush_queued_events();
}

void on_device_removed(void *, int handle)
{
	{
		std::lock_guard<std::recursive_mutex> lock(input_lock());
		close_device(handle);
		report_devices_changed();
	}
	flush_queued_events();
}

// The host times the key repeats, as InputDispatcher times them, and gives each due repeat as an EV_KEY event of value 2.
void process_device_event(int handle, long long when_us, int type, int code, int value)
{
	Input &in = input();
	int64_t when = (when_us ? (int64_t)when_us : now_us()) * 1000;
	if (type == EV_KEY) {
		key_held = value != 0;
		if (value == 2) {
			auto it = in.hubIdByHostHandle.find(handle);
			if (it != in.hubIdByHostHandle.end() && in.lastKey.valid && in.lastKey.scanCode == code && find_device(in.lastKey.deviceId) == in.readerDevices[it->second].get())
				synthesize_key_repeat(when);
			return;
		}
	}
	process_events(handle, {when, type, code, value});
}

void on_device_event(void *, int handle, long long when_us, int type, int code, int value)
{
	{
		std::lock_guard<std::recursive_mutex> lock(input_lock());
		process_device_event(handle, when_us, type, code, value);
	}
	flush_queued_events();
}

}

/* A key that the host replays by key code: a key of the built-in keyboard, or of the virtual keyboard when there is none. */
static void replay_key(int keyCode, bool pressed)
{
	Input &in = input();
	int64_t when = now_us() * 1000;
	key_held = pressed;
	auto hubIt = in.hubDevices.find(BUILT_IN_KEYBOARD_ID);
	HubDevice *hub = hubIt != in.hubDevices.end() ? hubIt->second.get() : in.hubDevices[VIRTUAL_KEYBOARD_ID].get();
	ReaderDevice *device = in.readerDevices[hub == in.hubDevices[VIRTUAL_KEYBOARD_ID].get() ? VIRTUAL_KEYBOARD_ID : BUILT_IN_KEYBOARD_ID].get();
	KeyboardMapper *mapper = nullptr;
	for (auto &sub : device->subs)
		for (auto &m : sub.mappers)
			if (KeyboardMapper *keyboard = m->asKeyboard())
				mapper = keyboard;
	if (!mapper)
		return;
	if (pressed && in.lastKey.valid && in.lastKey.deviceId == device->id && in.lastKey.keyCode == keyCode) {
		synthesize_key_repeat(when);
		return;
	}
	int32_t scanCode = 0;
	if (hub->keyMap.haveKeyLayout()) {
		std::vector<int32_t> scanCodes;
		hub->keyMap.keyLayoutMap->findScanCodesForKey(keyCode, &scanCodes);
		for (int32_t sc : scanCodes)
			if (hub->keyBitmask.test(sc)) {
				scanCode = sc;
				break;
			}
	}
	if (scanCode) {
		mapper->processKey(when, pressed, scanCode, 0);
		return;
	}
	if (pressed)
		mapper->downTime = when;
	mapper->updateMetaStateIfNeeded(keyCode, pressed);
	notify_key({when, device->id, mapper->source, 0, pressed ? 0 : 1, device->id == VIRTUAL_KEYBOARD_ID ? 0 : AKEY_EVENT_FLAG_FROM_SYSTEM, keyCode, 0, mapper->metaState, mapper->downTime});
}

void input_replay_key(int keyCode, bool pressed)
{
	{
		std::lock_guard<std::recursive_mutex> lock(input_lock());
		replay_key(keyCode, pressed);
	}
	flush_queued_events();
}

bool input_key_held() { return key_held; }

void input_start(atltv_host *host)
{
	host->input.device_added = on_device_added;
	host->input.device_removed = on_device_removed;
	host->input.device_event = on_device_event;
	{
		std::lock_guard<std::recursive_mutex> lock(input_lock());
		create_virtual_keyboard();
	}
	if (host->input_devices)
		host->input_devices(host->ctx);
}

EXPORT jintArray Java_android_hardware_input_InputManager_nativeGetInputDeviceIds(JNIEnv *env, jclass)
{
	std::lock_guard<std::recursive_mutex> lock(input_lock());
	std::vector<int32_t> ids = device_ids();
	jintArray array = env->NewIntArray(ids.size());
	env->SetIntArrayRegion(array, 0, ids.size(), ids.data());
	return array;
}

EXPORT jobject Java_android_hardware_input_InputManager_nativeGetInputDevice(JNIEnv *env, jclass, jint id)
{
	std::lock_guard<std::recursive_mutex> lock(input_lock());
	ReaderDevice *device = find_device(id);
	if (!device || device->isIgnored())
		return nullptr;
	InputDeviceInfo info;
	device->getDeviceInfo(&info);
	return android_view_InputDevice_create(env, info);
}

/* InputManagerService.getBatteryCapacity and getBatteryStatus: {capacity, status}, or null without a battery. */
EXPORT jintArray Java_android_hardware_input_InputManager_nativeGetBattery(JNIEnv *env, jclass, jint id)
{
	std::lock_guard<std::recursive_mutex> lock(input_lock());
	ReaderDevice *device = find_device(id);
	jint values[2] = {-1, 1};
	if (!device || !device->battery(&values[0], &values[1]))
		return nullptr;
	jintArray array = env->NewIntArray(2);
	env->SetIntArrayRegion(array, 0, 2, values);
	return array;
}

/* InputReader::hasKeys. */
EXPORT jboolean Java_android_hardware_input_InputManager_nativeHasKeys(JNIEnv *env, jclass, jint deviceId, jint sourceMask, jintArray keyCodes, jbooleanArray keyExists)
{
	std::lock_guard<std::recursive_mutex> lock(input_lock());
	jsize count = env->GetArrayLength(keyCodes);
	std::vector<int32_t> codes(count);
	env->GetIntArrayRegion(keyCodes, 0, count, codes.data());
	std::vector<uint8_t> flags(count);
	env->GetBooleanArrayRegion(keyExists, 0, count, flags.data());
	bool result = false;
	if (deviceId >= 0) {
		if (ReaderDevice *device = find_device(deviceId); device && !device->isIgnored())
			result = device->markSupportedKeyCodes(sourceMask, count, codes.data(), flags.data());
	} else {
		for (int32_t id : device_ids())
			result |= find_device(id)->markSupportedKeyCodes(sourceMask, count, codes.data(), flags.data());
	}
	env->SetBooleanArrayRegion(keyExists, 0, count, flags.data());
	return result;
}

/* InputReader::isInputDeviceEnabled. */
EXPORT jboolean Java_android_hardware_input_InputManager_nativeIsInputDeviceEnabled(JNIEnv *, jclass, jint deviceId)
{
	std::lock_guard<std::recursive_mutex> lock(input_lock());
	ReaderDevice *device = find_device(deviceId);
	if (!device)
		LOG("input: Ignoring invalid device id %d.", deviceId);
	return device && device->isEnabled();
}
