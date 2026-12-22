package com.android.server.appop;

import android.app.AppOpsManager;
import android.app.AsyncNotedAppOp;
import android.app.SyncNotedAppOp;
import android.content.AttributionSource;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.Log;
import android.util.SparseIntArray;
import com.android.internal.app.IAppOpsActiveCallback;
import com.android.internal.app.IAppOpsCallback;
import com.android.internal.app.IAppOpsService;
import com.android.internal.util.ArrayUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// Each operation is permitted until the app changes its mode. The operations of one process have no history.
public final class AtlAppOpsService extends IAppOpsService.Default {
	private static final String TAG = "AppOps";

	private static final class ModeWatcher {
		final int op;
		final String packageName;

		ModeWatcher(int op, String packageName) {
			this.op = op;
			this.packageName = packageName;
		}
	}

	private final Binder binder = new Binder();
	private final SparseIntArray modes = new SparseIntArray();
	private final SparseIntArray active = new SparseIntArray();
	private final ArrayMap<IBinder, ModeWatcher> modeWatchers = new ArrayMap<>();
	private final ArrayMap<IBinder, int[]> activeWatchers = new ArrayMap<>();

	public AtlAppOpsService() {
		binder.attachInterface(this, IAppOpsService.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	private synchronized int mode(int code) {
		if (code < 0 || code >= AppOpsManager._NUM_OP)
			throw new IllegalArgumentException("Bad operation #" + code);
		return modes.get(AppOpsManager.opToSwitch(code), AppOpsManager.MODE_ALLOWED);
	}

	private SyncNotedAppOp noted(int code, String packageName, String attributionTag) {
		return new SyncNotedAppOp(mode(code), code, attributionTag, packageName);
	}

	@Override
	public int checkOperation(int code, int uid, String packageName) {
		return mode(code);
	}

	@Override
	public int checkOperationRaw(int code, int uid, String packageName, String attributionTag) {
		return mode(code);
	}

	@Override
	public int checkAudioOperation(int code, int usage, int uid, String packageName) {
		return mode(code);
	}

	@Override
	public int checkPackage(int uid, String packageName) {
		return AppOpsManager.MODE_ALLOWED;
	}

	@Override
	public int permissionToOpCode(String permission) {
		return AppOpsManager.permissionToOpCode(permission);
	}

	@Override
	public SyncNotedAppOp noteOperation(int code, int uid, String packageName, String attributionTag, boolean shouldCollectAsyncNotedOp, String message, boolean shouldCollectMessage) {
		return noted(code, packageName, attributionTag);
	}

	@Override
	public SyncNotedAppOp noteProxyOperation(int code, AttributionSource source, boolean shouldCollectAsyncNotedOp, String message, boolean shouldCollectMessage, boolean skipProxyOperation) {
		return noted(code, source.getPackageName(), source.getAttributionTag());
	}

	@Override
	public SyncNotedAppOp startOperation(IBinder clientId, int code, int uid, String packageName, String attributionTag, boolean startIfModeDefault, boolean shouldCollectAsyncNotedOp, String message, boolean shouldCollectMessage, int attributionFlags, int attributionChainId) {
		SyncNotedAppOp result = noted(code, packageName, attributionTag);
		if (result.getOpMode() == AppOpsManager.MODE_ALLOWED || startIfModeDefault && result.getOpMode() == AppOpsManager.MODE_DEFAULT)
			changeActive(code, 1, uid, packageName, attributionTag);
		return result;
	}

	@Override
	public void finishOperation(IBinder clientId, int code, int uid, String packageName, String attributionTag) {
		changeActive(code, -1, uid, packageName, attributionTag);
	}

	@Override
	public SyncNotedAppOp startProxyOperation(int code, AttributionSource source, boolean startIfModeDefault, boolean shouldCollectAsyncNotedOp, String message, boolean shouldCollectMessage, boolean skipProxyOperation, int proxyAttributionFlags, int proxiedAttributionFlags, int attributionChainId) {
		return startOperation(null, code, source.getUid(), source.getPackageName(), source.getAttributionTag(), startIfModeDefault, false, null, false, 0, attributionChainId);
	}

	@Override
	public void finishProxyOperation(int code, AttributionSource source, boolean skipProxyOperation) {
		finishOperation(null, code, source.getUid(), source.getPackageName(), source.getAttributionTag());
	}

	private void changeActive(int code, int change, int uid, String packageName, String attributionTag) {
		ArrayList<IAppOpsActiveCallback> callbacks = new ArrayList<>();
		synchronized (this) {
			int before = active.get(code);
			int after = before + change;
			if (after < 0) {
				Log.w(TAG, "Operation not started: op=" + AppOpsManager.opToName(code));
				return;
			}
			active.put(code, after);
			if ((before == 0) == (after == 0))
				return;
			for (int i = 0; i < activeWatchers.size(); i++) {
				if (ArrayUtils.contains(activeWatchers.valueAt(i), code))
					callbacks.add(IAppOpsActiveCallback.Stub.asInterface(activeWatchers.keyAt(i)));
			}
		}
		for (IAppOpsActiveCallback callback : callbacks) {
			try {
				callback.opActiveChanged(code, uid, packageName, attributionTag, change > 0, AppOpsManager.ATTRIBUTION_FLAGS_NONE, AppOpsManager.ATTRIBUTION_CHAIN_ID_NONE);
			} catch (RemoteException e) {
				Log.w(TAG, "The watcher of an operation failed", e);
			}
		}
	}

	@Override
	public synchronized boolean isOperationActive(int code, int uid, String packageName) {
		return active.get(code) > 0;
	}

	@Override
	public synchronized void startWatchingActive(int[] ops, IAppOpsActiveCallback callback) {
		activeWatchers.put(callback.asBinder(), ops);
	}

	@Override
	public synchronized void stopWatchingActive(IAppOpsActiveCallback callback) {
		activeWatchers.remove(callback.asBinder());
	}

	@Override
	public void startWatchingMode(int op, String packageName, IAppOpsCallback callback) {
		startWatchingModeWithFlags(op, packageName, 0, callback);
	}

	@Override
	public synchronized void startWatchingModeWithFlags(int op, String packageName, int flags, IAppOpsCallback callback) {
		modeWatchers.put(callback.asBinder(), new ModeWatcher(op == AppOpsManager.OP_NONE ? op : AppOpsManager.opToSwitch(op), packageName));
	}

	@Override
	public synchronized void stopWatchingMode(IAppOpsCallback callback) {
		modeWatchers.remove(callback.asBinder());
	}

	@Override
	public void setUidMode(int code, int uid, int mode) {
		setMode(code, uid, null, mode);
	}

	@Override
	public void setMode(int code, int uid, String packageName, int mode) {
		int op = AppOpsManager.opToSwitch(code);
		ArrayList<IAppOpsCallback> callbacks = new ArrayList<>();
		synchronized (this) {
			if (mode(op) == mode)
				return;
			modes.put(op, mode);
			for (int i = 0; i < modeWatchers.size(); i++) {
				ModeWatcher watcher = modeWatchers.valueAt(i);
				if ((watcher.op == AppOpsManager.OP_NONE || watcher.op == op) && (watcher.packageName == null || packageName == null || watcher.packageName.equals(packageName)))
					callbacks.add(IAppOpsCallback.Stub.asInterface(modeWatchers.keyAt(i)));
			}
		}
		for (IAppOpsCallback callback : callbacks) {
			try {
				callback.opChanged(op, uid, packageName);
			} catch (RemoteException e) {
				Log.w(TAG, "The watcher of a mode failed", e);
			}
		}
	}

	@Override
	public synchronized void resetAllModes(int userId, String packageName) {
		modes.clear();
	}

	@Override
	public List<AppOpsManager.PackageOps> getPackagesForOps(int[] ops) {
		return Collections.emptyList();
	}

	@Override
	public List<AppOpsManager.PackageOps> getOpsForPackage(int uid, String packageName, int[] ops) {
		return Collections.emptyList();
	}

	@Override
	public List<AppOpsManager.PackageOps> getUidOps(int uid, int[] ops) {
		return Collections.emptyList();
	}

	@Override
	public List<AsyncNotedAppOp> extractAsyncOps(String packageName) {
		return Collections.emptyList();
	}
}
