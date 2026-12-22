#pragma once

#include <jni.h>

#include <utils/Errors.h>
#include <utils/RefBase.h>
#include <utils/String16.h>

namespace android {

// Every service is in this process, so a binder is the Java object.
class IBinder : public virtual RefBase {
public:
	IBinder(JNIEnv *env, jobject object);
	jobject object() const { return mObject; }

protected:
	~IBinder() override;

private:
	JavaVM *mVm = nullptr;
	jobject mObject;
};

// A binder that native code makes. It owns a new android.os.Binder.
class BBinder : public IBinder {
public:
	BBinder();
};

}
