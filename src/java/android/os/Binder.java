/* Copyright (C) 2006 The Android Open Source Project */
package android.os;

import android.atl.AtlLoadedApp;
import com.android.internal.util.FastPrintWriter;
import com.android.internal.util.FunctionalUtils.ThrowingRunnable;
import com.android.internal.util.FunctionalUtils.ThrowingSupplier;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.util.concurrent.locks.LockSupport;
import android.util.ExceptionUtils;

public class Binder implements IBinder {
	/** @hide */
	public static final boolean CHECK_PARCEL_SIZE = false;
	public static final int UNSET_WORKSOURCE = -1;

	private String mDescriptor;
	private IInterface mOwner;

	public Binder() {
		this(null);
	}

	public Binder(String descriptor) {
		mDescriptor = descriptor;
	}

	public void attachInterface(IInterface owner, String descriptor) {
		mOwner = owner;
		mDescriptor = descriptor;
	}

	@Override
	public String getInterfaceDescriptor() {
		return mDescriptor;
	}

	@Override
	public IInterface queryLocalInterface(String descriptor) {
		return (mDescriptor != null && mDescriptor.equals(descriptor)) ? mOwner : null;
	}

	@Override
	public boolean pingBinder() {
		return true;
	}

	@Override
	public boolean isBinderAlive() {
		return true;
	}

	@Override
	public void linkToDeath(DeathRecipient recipient, int flags) {}

	@Override
	public boolean unlinkToDeath(DeathRecipient recipient, int flags) {
		return true;
	}

	@Override
	public final boolean transact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
		if (data != null)
			data.setDataPosition(0);
		boolean r = onTransact(code, data, reply, flags);
		if (reply != null)
			reply.setDataPosition(0);
		return r;
	}

	protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
		if (code == INTERFACE_TRANSACTION) {
			reply.writeString(getInterfaceDescriptor());
			return true;
		}
		return false;
	}

	protected void dump(FileDescriptor fd, PrintWriter fout, String[] args) {}

	@Override
	public void dump(FileDescriptor fd, String[] args) {
		PrintWriter pw = new FastPrintWriter(new FileOutputStream(fd));
		try {
			dump(fd, pw, args);
		} finally {
			pw.flush();
		}
	}

	@Override
	public void dumpAsync(FileDescriptor fd, String[] args) {
		dump(fd, args);
	}

	@Override
	public void shellCommand(FileDescriptor in, FileDescriptor out, FileDescriptor err, String[] args, ShellCallback callback, ResultReceiver resultReceiver) {
		resultReceiver.send(-1, null);
	}

	public static void setThreadStrictModePolicy(int policyMask) {}

	public static void flushPendingCommands() {}

	// No call arrives from another process, so the thread only waits.
	public static void joinThreadPool() {
		while (true)
			LockSupport.park();
	}

	// The kernel driver gives the user and the process as one token.
	public static long clearCallingIdentity() {
		return (long)getCallingUid() << 32 | getCallingPid();
	}

	private static final ThreadLocal<Integer> callingWorkSource = new ThreadLocal<>();

	public static long setCallingWorkSourceUid(int workSource) {
		int before = getCallingWorkSourceUid();
		callingWorkSource.set(workSource);
		return (before == UNSET_WORKSOURCE ? 0 : 1L << 32) | before & 0xffffffffL;
	}

	public static int getCallingWorkSourceUid() {
		Integer uid = callingWorkSource.get();
		return uid != null ? uid : UNSET_WORKSOURCE;
	}

	public static long clearCallingWorkSource() {
		return setCallingWorkSourceUid(UNSET_WORKSOURCE);
	}

	public static void restoreCallingWorkSource(long token) {
		callingWorkSource.set((int)token);
	}

	public static void restoreCallingIdentity(long token) {}

	private static final ThreadLocal<Boolean> calledBySystem = new ThreadLocal<>();

	/** Makes a call to the app that Android makes from the system server, so the app sees the system as the caller. */
	public static void callAsSystem(Runnable call) {
		calledBySystem.set(true);
		try {
			call.run();
		} finally {
			calledBySystem.remove();
		}
	}

	public static int getCallingUid() {
		if (calledBySystem.get() != null)
			return Process.SYSTEM_UID;
		return AtlLoadedApp.getPrimaryApplication().pkg.applicationInfo.uid;
	}

	public static int getCallingPid() {
		return Process.myPid();
	}

	public static UserHandle getCallingUserHandle() {
		return Process.myUserHandle();
	}

	public static IBinder allowBlocking(IBinder binder) {
		return binder;
	}

	public static void copyAllowBlocking(IBinder fromBinder, IBinder toBinder) {}

	public static IBinder defaultBlocking(IBinder binder) {
		return binder;
	}

	public static void withCleanCallingIdentity(ThrowingRunnable action) {
		try {
			action.runOrThrow();
		} catch (Throwable throwable) {
			throw ExceptionUtils.propagate(throwable);
		}
	}

	public static <T> T withCleanCallingIdentity(ThrowingSupplier<T> action) {
		try {
			return action.getOrThrow();
		} catch (Throwable throwable) {
			throw ExceptionUtils.propagate(throwable);
		}
	}

	public static void enableTracing() {}
	public static void disableTracing() {}

	void doDump(FileDescriptor fd, PrintWriter pw, String[] args) {
		dump(fd, pw, args);
	}
}
