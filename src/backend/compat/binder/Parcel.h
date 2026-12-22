#pragma once

#include <cstdint>
#include <cstring>
#include <map>
#include <memory>
#include <string>
#include <type_traits>
#include <vector>

#include <SkRefCnt.h>
#include <android-base/unique_fd.h>
#include <binder/IBinder.h>
#include <binder/Parcelable.h>
#include <utils/String16.h>
#include <utils/String8.h>

namespace android {

class IPCThreadState;

// The interface of libbinder's Parcel for a parcel that does not leave the process.
class Parcel {
public:
	struct WritableBlob {
		void *data() { return mData; }
		void release() {}
		void *mData = nullptr;
	};
	struct ReadableBlob {
		const void *data() const { return mData; }
		void release() {}
		const void *mData = nullptr;
	};

	const uint8_t *data() const { return mData.data(); }
	size_t dataSize() const { return mData.size(); }
	size_t dataAvail() const { return mPos < mData.size() ? mData.size() - mPos : 0; }
	size_t dataPosition() const { return mPos; }
	size_t dataCapacity() const { return mData.capacity(); }
	status_t setDataSize(size_t size);
	void setDataPosition(size_t pos) const { mPos = pos; }
	status_t setDataCapacity(size_t size);
	void freeData();
	void markSensitive() {}
	status_t errorCheck() const { return NO_ERROR; }
	status_t appendFrom(const Parcel *parcel, size_t start, size_t len);
	int compareData(const Parcel &other) const;
	bool pushAllowFds(bool allow);
	void restoreAllowFds(bool last) { mAllowFds = last; }
	bool hasFileDescriptors() const;
	size_t objectsCount() const { return mObjects.size(); }
	size_t getOpenAshmemSize() const { return 0; }
	size_t getBlobAshmemSize() const { return 0; }
	static size_t getGlobalAllocSize();
	static size_t getGlobalAllocCount();

	status_t writeInterfaceToken(const char16_t *name, size_t len);
	bool enforceInterface(const char16_t *name, size_t len, IPCThreadState *state) const;
	int32_t readCallingWorkSourceUid() const;
	bool replaceCallingWorkSourceUid(int32_t uid);

	void *writeInplace(size_t len);
	const void *readInplace(size_t len) const;
	status_t write(const void *data, size_t len);
	status_t read(void *out, size_t len) const;

	status_t writeInt32(int32_t value) { return writeValue(value); }
	status_t writeUint32(uint32_t value) { return writeValue(value); }
	status_t writeInt64(int64_t value) { return writeValue(value); }
	status_t writeUint64(uint64_t value) { return writeValue(value); }
	status_t writeFloat(float value) { return writeValue(value); }
	status_t writeDouble(double value) { return writeValue(value); }
	status_t writeBool(bool value) { return writeInt32(value); }
	status_t writeByte(int8_t value) { return writeInt32(value); }
	int32_t readInt32() const { return readValue<int32_t>(); }
	uint32_t readUint32() const { return readValue<uint32_t>(); }
	int64_t readInt64() const { return readValue<int64_t>(); }
	uint64_t readUint64() const { return readValue<uint64_t>(); }
	float readFloat() const { return readValue<float>(); }
	double readDouble() const { return readValue<double>(); }
	bool readBool() const { return readInt32() != 0; }
	int8_t readByte() const { return int8_t(readInt32()); }
	status_t readInt32(int32_t *out) const { return read(out, sizeof(*out)); }
	status_t readUint32(uint32_t *out) const { return read(out, sizeof(*out)); }
	status_t readInt64(int64_t *out) const { return read(out, sizeof(*out)); }
	status_t readUint64(uint64_t *out) const { return read(out, sizeof(*out)); }
	status_t readBool(bool *out) const;
	status_t readFloat(float *out) const { return read(out, sizeof(*out)); }
	status_t readByteVector(std::vector<uint8_t> *out) const;
	status_t writeByteVector(const std::vector<uint8_t> &value);

	status_t writeCString(const char *text) { return write(text, strlen(text) + 1); }
	const char *readCString() const;
	status_t writeString8(const String8 &text) { return writeString8(text.string(), text.size()); }
	status_t writeString8(const char *text, size_t len);
	String8 readString8() const;
	status_t readString8(String8 *out) const;
	const char *readString8Inplace(size_t *len) const;
	status_t writeString16(const String16 &text) { return writeString16(text.string(), text.size()); }
	status_t writeString16(const char16_t *text, size_t len);
	const char16_t *readString16Inplace(size_t *len) const;

	status_t writeUtf8AsUtf16(const std::string &text);
	status_t readUtf8FromUtf16(std::string *out) const;

	status_t writeBlob(size_t len, bool mutable_copy, WritableBlob *out);
	status_t readBlob(size_t len, ReadableBlob *out) const;
	status_t writeStrongBinder(const sp<IBinder> &binder);
	sp<IBinder> readStrongBinder() const;
	status_t writeDupFileDescriptor(int fd);
	int readFileDescriptor() const;
	status_t writeUniqueFileDescriptor(const base::unique_fd &fd) { return writeDupFileDescriptor(fd.get()); }
	status_t readUniqueFileDescriptor(base::unique_fd *out) const;
	// A native object of the backend that the other side shares.
	status_t writeRef(sk_sp<SkRefCnt> ref);
	sk_sp<SkRefCnt> readRef() const;

private:
	struct Object {
		sp<IBinder> binder;
		std::shared_ptr<int> fd;
		sk_sp<SkRefCnt> ref;
	};

	template <typename T> status_t writeValue(T value) { return write(&value, sizeof(value)); }
	template <typename T> T readValue() const
	{
		T value{};
		read(&value, sizeof(value));
		return value;
	}
	status_t writeObject(uint32_t type, Object object, bool present);
	const Object *readObject(uint32_t type) const;

	std::vector<uint8_t> mData;
	mutable size_t mPos = 0;
	std::map<size_t, Object> mObjects;
	bool mAllowFds = true;
	mutable bool mRequestHeaderPresent = false;
	mutable size_t mWorkSourceRequestHeaderPosition = 0;
};

}
