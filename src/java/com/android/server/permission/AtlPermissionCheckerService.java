package com.android.server.permission;

import android.app.ActivityThread;
import android.content.AttributionSourceState;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.IBinder;
import android.permission.IPermissionChecker;

public final class AtlPermissionCheckerService implements IPermissionChecker {
	private final Binder binder = new Binder();

	public AtlPermissionCheckerService() {
		binder.attachInterface(this, Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	@Override
	public int checkPermission(String permission, AttributionSourceState source, String message, boolean forDataDelivery, boolean startDataDelivery, boolean fromDatasource, int attributedOp) {
		return ActivityThread.currentApplication().checkPermission(permission, source.pid, source.uid) == PackageManager.PERMISSION_GRANTED
		    ? PERMISSION_GRANTED
		    : PERMISSION_HARD_DENIED;
	}

	@Override
	public void finishDataDelivery(int op, AttributionSourceState source, boolean fromDatasource) {}

	@Override
	public int checkOp(int op, AttributionSourceState source, String message, boolean forDataDelivery, boolean startDataDelivery) {
		return PERMISSION_GRANTED;
	}
}
