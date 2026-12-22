#include <binder/Parcel.h>

#include <fcntl.h>
#include <unistd.h>

#include <algorithm>
#include <cstring>
#include <limits>

#include <binder/IPCThreadState.h>
#include <utils/Unicode.h>

#include "android_os_Parcel.h"
#include "compat/parcel.h"

namespace android {

namespace {

constexpr uint32_t header = 'S' << 24 | 'Y' << 16 | 'S' << 8 | 'T';
constexpr uint32_t type_binder = 's' << 24 | 'b' << 16 | '*' << 8 | 0x85, type_fd = 'f' << 24 | 'd' << 16 | '*' << 8 | 0x85, type_ref = 'r' << 24 | 'f' << 16 | '*' << 8 | 0x85;
// The size of a flat_binder_object. Android 12 also writes an integer with the stability after a binder.
constexpr size_t object_size = 24;

size_t padded(size_t len) { return (len + 3) & ~size_t(3); }

std::shared_ptr<int> share_fd(int fd)
{
	return std::shared_ptr<int>(new int(fd), [](int *value) {
		close(*value);
		delete value;
	});
}

}

status_t Parcel::setDataSize(size_t size)
{
	if (size > size_t(std::numeric_limits<int32_t>::max()))
		return BAD_VALUE;
	mData.resize(size);
	mPos = std::min(mPos, size);
	for (auto it = mObjects.begin(); it != mObjects.end();)
		it = it->first + object_size > size ? mObjects.erase(it) : std::next(it);
	return NO_ERROR;
}

status_t Parcel::setDataCapacity(size_t size)
{
	if (size > size_t(std::numeric_limits<int32_t>::max()))
		return BAD_VALUE;
	mData.reserve(size);
	return NO_ERROR;
}

void Parcel::freeData()
{
	std::vector<uint8_t>().swap(mData);
	mObjects.clear();
	mPos = 0;
	mAllowFds = true;
	mRequestHeaderPresent = false;
	mWorkSourceRequestHeaderPosition = 0;
}

status_t Parcel::appendFrom(const Parcel *parcel, size_t start, size_t len)
{
	constexpr size_t max = std::numeric_limits<int32_t>::max();
	if (start > max || len > max || start > parcel->dataSize() || len > parcel->dataSize() - start)
		return BAD_VALUE;
	if (!len)
		return NO_ERROR;
	std::vector<uint8_t> bytes(parcel->data() + start, parcel->data() + start + len);
	std::map<size_t, Object> objects;
	for (const auto &[position, object] : parcel->mObjects) {
		if (position < start || position + object_size > start + len)
			continue;
		if (object.fd && !mAllowFds)
			return FDS_NOT_ALLOWED;
		objects[position - start + mPos] = object;
	}
	if (mPos + len > mData.size())
		mData.resize(mPos + len);
	memcpy(mData.data() + mPos, bytes.data(), len);
	mPos += len;
	mObjects.insert(objects.begin(), objects.end());
	return NO_ERROR;
}

int Parcel::compareData(const Parcel &other) const
{
	if (dataSize() != other.dataSize())
		return dataSize() < other.dataSize() ? -1 : 1;
	return dataSize() ? memcmp(data(), other.data(), dataSize()) : 0;
}

bool Parcel::pushAllowFds(bool allow)
{
	bool last = mAllowFds;
	if (!allow)
		mAllowFds = false;
	return last;
}

bool Parcel::hasFileDescriptors() const
{
	return std::any_of(mObjects.begin(), mObjects.end(), [](const auto &entry) { return entry.second.fd != nullptr; });
}

size_t Parcel::getGlobalAllocSize() { return 0; }
size_t Parcel::getGlobalAllocCount() { return 0; }

status_t Parcel::writeInterfaceToken(const char16_t *name, size_t len)
{
	constexpr int32_t strict_mode_penalty_gather = 1 << 31;
	writeInt32(IPCThreadState::self()->getStrictModePolicy() | strict_mode_penalty_gather);
	mWorkSourceRequestHeaderPosition = dataPosition();
	mRequestHeaderPresent = true;
	writeInt32(IPCThreadState::kUnsetWorkSource);
	writeInt32(int32_t(header));
	return writeString16(name, len);
}

bool Parcel::enforceInterface(const char16_t *name, size_t len, IPCThreadState *) const
{
	readInt32();
	mWorkSourceRequestHeaderPosition = dataPosition();
	mRequestHeaderPresent = true;
	readInt32();
	if (readUint32() != header)
		return false;
	size_t got = 0;
	const char16_t *text = readString16Inplace(&got);
	return text && got == len && !memcmp(text, name, len * sizeof(char16_t));
}

int32_t Parcel::readCallingWorkSourceUid() const
{
	if (!mRequestHeaderPresent)
		return IPCThreadState::kUnsetWorkSource;
	size_t position = mPos;
	mPos = mWorkSourceRequestHeaderPosition;
	int32_t uid = readInt32();
	mPos = position;
	return uid;
}

bool Parcel::replaceCallingWorkSourceUid(int32_t uid)
{
	if (!mRequestHeaderPresent)
		return false;
	size_t position = mPos;
	mPos = mWorkSourceRequestHeaderPosition;
	status_t error = writeInt32(uid);
	mPos = position;
	return error == NO_ERROR;
}

void *Parcel::writeInplace(size_t len)
{
	if (len > size_t(std::numeric_limits<int32_t>::max()))
		return nullptr;
	size_t start = mPos, end = start + padded(len);
	if (end > mData.size())
		mData.resize(end);
	std::fill(mData.begin() + ptrdiff_t(start + len), mData.begin() + ptrdiff_t(end), 0);
	mPos = end;
	return mData.data() + start;
}

const void *Parcel::readInplace(size_t len) const
{
	if (len > size_t(std::numeric_limits<int32_t>::max()) || padded(len) > dataAvail())
		return nullptr;
	const uint8_t *result = mData.data() + mPos;
	mPos += padded(len);
	return result;
}

status_t Parcel::write(const void *source, size_t len)
{
	void *target = writeInplace(len);
	if (!target)
		return BAD_VALUE;
	memcpy(target, source, len);
	return NO_ERROR;
}

status_t Parcel::read(void *out, size_t len) const
{
	const void *source = readInplace(len);
	if (!source)
		return NOT_ENOUGH_DATA;
	memcpy(out, source, len);
	return NO_ERROR;
}

status_t Parcel::writeByteVector(const std::vector<uint8_t> &value)
{
	writeInt32(int32_t(value.size()));
	return write(value.data(), value.size());
}

status_t Parcel::readByteVector(std::vector<uint8_t> *out) const
{
	int32_t size = readInt32();
	const void *source = size < 0 ? nullptr : readInplace(size_t(size));
	if (!source)
		return size < 0 ? UNEXPECTED_NULL : NOT_ENOUGH_DATA;
	out->assign(static_cast<const uint8_t *>(source), static_cast<const uint8_t *>(source) + size);
	return NO_ERROR;
}

const char *Parcel::readCString() const
{
	if (!dataAvail())
		return nullptr;
	auto *text = reinterpret_cast<const char *>(mData.data() + mPos);
	const void *end = memchr(text, 0, dataAvail());
	if (!end)
		return nullptr;
	mPos += padded(size_t(static_cast<const char *>(end) - text) + 1);
	return text;
}

status_t Parcel::writeString8(const char *text, size_t len)
{
	if (!text)
		return writeInt32(-1);
	writeInt32(int32_t(len));
	auto *target = static_cast<char *>(writeInplace(len + 1));
	if (!target)
		return NO_MEMORY;
	memcpy(target, text, len);
	target[len] = 0;
	return NO_ERROR;
}

const char *Parcel::readString8Inplace(size_t *len) const
{
	int32_t size = readInt32();
	*len = 0;
	if (size < 0 || size == std::numeric_limits<int32_t>::max())
		return nullptr;
	auto *text = static_cast<const char *>(readInplace(size_t(size) + 1));
	if (!text || text[size])
		return nullptr;
	*len = size_t(size);
	return text;
}

status_t Parcel::readBool(bool *out) const
{
	int32_t value;
	status_t status = readInt32(&value);
	*out = status == NO_ERROR && value != 0;
	return status;
}

status_t Parcel::readString8(String8 *out) const
{
	size_t len;
	const char *text = readString8Inplace(&len);
	if (!text) {
		out->clear();
		return UNEXPECTED_NULL;
	}
	return out->setTo(text, len);
}

String8 Parcel::readString8() const
{
	size_t len;
	const char *text = readString8Inplace(&len);
	return text ? String8(text, len) : String8();
}

status_t Parcel::writeString16(const char16_t *text, size_t len)
{
	if (!text)
		return writeInt32(-1);
	writeInt32(int32_t(len));
	auto *target = static_cast<char16_t *>(writeInplace((len + 1) * sizeof(char16_t)));
	if (!target)
		return NO_MEMORY;
	memcpy(target, text, len * sizeof(char16_t));
	target[len] = 0;
	return NO_ERROR;
}

const char16_t *Parcel::readString16Inplace(size_t *len) const
{
	int32_t size = readInt32();
	*len = 0;
	if (size < 0 || size == std::numeric_limits<int32_t>::max())
		return nullptr;
	auto *text = static_cast<const char16_t *>(readInplace((size_t(size) + 1) * sizeof(char16_t)));
	if (!text || text[size])
		return nullptr;
	*len = size_t(size);
	return text;
}

status_t Parcel::writeUtf8AsUtf16(const std::string &text)
{
	auto *bytes = reinterpret_cast<const uint8_t *>(text.data());
	ssize_t length = utf8_to_utf16_length(bytes, text.size());
	if (length < 0 || length > std::numeric_limits<int32_t>::max())
		return BAD_VALUE;
	writeInt32(int32_t(length));
	auto *target = static_cast<char16_t *>(writeInplace((size_t(length) + 1) * sizeof(char16_t)));
	if (!target)
		return NO_MEMORY;
	utf8_to_utf16(bytes, text.size(), target, size_t(length) + 1);
	return NO_ERROR;
}

status_t Parcel::readUtf8FromUtf16(std::string *out) const
{
	size_t len;
	const char16_t *text = readString16Inplace(&len);
	if (!text)
		return UNEXPECTED_NULL;
	*out = String8(text, len).string();
	return NO_ERROR;
}

// The first integer is the blob type of libbinder: the data follows in the parcel.
status_t Parcel::writeBlob(size_t len, bool, WritableBlob *out)
{
	writeInt32(0);
	out->mData = writeInplace(len);
	return out->mData ? NO_ERROR : NO_MEMORY;
}

status_t Parcel::readBlob(size_t len, ReadableBlob *out) const
{
	int32_t type = 0;
	if (status_t error = readInt32(&type); error != NO_ERROR)
		return error;
	out->mData = readInplace(len);
	return out->mData ? NO_ERROR : BAD_VALUE;
}

status_t Parcel::writeObject(uint32_t type, Object object, bool present)
{
	size_t start = mPos;
	uint32_t flat[object_size / sizeof(uint32_t)] = {type};
	status_t error = write(flat, sizeof(flat));
	if (error == NO_ERROR && present)
		mObjects[start] = std::move(object);
	return error;
}

const Parcel::Object *Parcel::readObject(uint32_t type) const
{
	size_t start = mPos;
	auto *flat = static_cast<const uint32_t *>(readInplace(object_size));
	auto it = mObjects.find(start);
	return flat && *flat == type && it != mObjects.end() ? &it->second : nullptr;
}

status_t Parcel::writeStrongBinder(const sp<IBinder> &binder)
{
	status_t error = writeObject(type_binder, {binder, nullptr, nullptr}, binder != nullptr);
	return error == NO_ERROR ? writeInt32(0) : error;
}

sp<IBinder> Parcel::readStrongBinder() const
{
	const Object *object = readObject(type_binder);
	readInt32();
	return object ? object->binder : nullptr;
}

status_t Parcel::writeDupFileDescriptor(int fd)
{
	if (!mAllowFds)
		return FDS_NOT_ALLOWED;
	int copy = fcntl(fd, F_DUPFD_CLOEXEC, 0);
	return copy < 0 ? -errno : writeObject(type_fd, {nullptr, share_fd(copy), nullptr}, true);
}

int Parcel::readFileDescriptor() const
{
	const Object *object = readObject(type_fd);
	return object && object->fd ? *object->fd : int(BAD_TYPE);
}

status_t Parcel::readUniqueFileDescriptor(base::unique_fd *out) const
{
	int fd = readFileDescriptor();
	if (fd == int(BAD_TYPE))
		return BAD_TYPE;
	out->reset(fcntl(fd, F_DUPFD_CLOEXEC, 0));
	return out->get() < 0 ? BAD_VALUE : NO_ERROR;
}

status_t Parcel::writeRef(sk_sp<SkRefCnt> ref)
{
	bool present = ref != nullptr;
	return writeObject(type_ref, {nullptr, nullptr, std::move(ref)}, present);
}

sk_sp<SkRefCnt> Parcel::readRef() const
{
	const Object *object = readObject(type_ref);
	return object ? object->ref : nullptr;
}

}

void parcel_write_ref(JNIEnv *env, jobject parcel, sk_sp<SkRefCnt> ref)
{
	if (android::Parcel *p = android::parcelForJavaObject(env, parcel))
		p->writeRef(std::move(ref));
}

sk_sp<SkRefCnt> parcel_read_ref(JNIEnv *env, jobject parcel)
{
	android::Parcel *p = android::parcelForJavaObject(env, parcel);
	return p ? p->readRef() : nullptr;
}

void parcel_write_ints(JNIEnv *env, jobject parcel, const std::vector<int32_t> &values)
{
	android::Parcel *p = android::parcelForJavaObject(env, parcel);
	if (!p)
		return;
	p->writeInt32(static_cast<int32_t>(values.size()));
	for (int32_t value : values)
		p->writeInt32(value);
}

std::vector<int32_t> parcel_read_ints(JNIEnv *env, jobject parcel)
{
	android::Parcel *p = android::parcelForJavaObject(env, parcel);
	int32_t count = p ? p->readInt32() : 0;
	std::vector<int32_t> values;
	while (p && p->dataAvail() >= sizeof(int32_t) && count-- > 0)
		values.push_back(p->readInt32());
	return values;
}
