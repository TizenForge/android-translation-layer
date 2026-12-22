package android.renderscript;

import android.compat.annotation.UnsupportedAppUsage;

import dalvik.system.CloseGuard;

import java.util.concurrent.locks.ReentrantReadWriteLock;

@Deprecated
public class BaseObj {
	BaseObj(long id, RenderScript rs) {
		rs.validate();
		mRS = rs;
		mID = id;
		mDestroyed = false;
	}

	void setID(long id) {
		if (mID != 0) {
			throw new RSRuntimeException("Internal Error, reset of object ID.");
		}
		mID = id;
	}

	long getID(RenderScript rs) {
		mRS.validate();
		if (mDestroyed) {
			throw new RSInvalidStateException("using a destroyed object.");
		}
		if (mID == 0) {
			throw new RSRuntimeException("Internal error: Object id 0.");
		}
		if ((rs != null) && (rs != mRS)) {
			throw new RSInvalidStateException("using object with mismatched context.");
		}
		return mID;
	}

	void checkValid() {
		if (mID == 0) {
			throw new RSIllegalArgumentException("Invalid object.");
		}
	}

	private long mID;
	final CloseGuard guard = CloseGuard.get();
	private boolean mDestroyed;
	private String mName;
	@UnsupportedAppUsage
	RenderScript mRS;

	public void setName(String name) {
		if (name == null) {
			throw new RSIllegalArgumentException(
				"setName requires a string of non-zero length.");
		}
		if(name.length() < 1) {
			throw new RSIllegalArgumentException(
				"setName does not accept a zero length string.");
		}
		if(mName != null) {
			throw new RSIllegalArgumentException(
				"setName object already has a name.");
		}

		try {
			byte[] bytes = name.getBytes("UTF-8");
			mRS.nAssignName(mID, bytes);
			mName = name;
		} catch (java.io.UnsupportedEncodingException e) {
			throw new RuntimeException(e);
		}
	}

	public String getName() {
		return mName;
	}

	private void helpDestroy() {
		boolean shouldDestroy = false;
		synchronized(this) {
			if (!mDestroyed) {
				shouldDestroy = true;
				mDestroyed = true;
			}
		}

		if (shouldDestroy) {
			guard.close();
			ReentrantReadWriteLock.ReadLock rlock = mRS.mRWLock.readLock();
			rlock.lock();
			if(mRS.isAlive() && mID != 0) {
				mRS.nObjDestroy(mID);
			}
			rlock.unlock();
			mRS = null;
			mID = 0;
		}
	}

	protected void finalize() throws Throwable {
		try {
			if (guard != null) {
				guard.warnIfOpen();
			}
			helpDestroy();
		} finally {
			super.finalize();
		}
	}

	public void destroy() {
		if(mDestroyed) {
			throw new RSInvalidStateException("Object already destroyed.");
		}
		helpDestroy();
	}

	void updateFromNative() {
		mRS.validate();
		mName = mRS.nGetName(getID(mRS));
	}

	@Override
	public int hashCode() {
		return (int)((mID & 0xfffffff) ^ (mID >> 32));
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj)
			return true;

		if (obj == null) {
			return false;
		}

		if (getClass() != obj.getClass()) {
			return false;
		}

		BaseObj b = (BaseObj) obj;
		return mID == b.mID;
	}
}
