package com.android.server.am;

import android.app.ActivityManager;
import android.app.IActivityManager;
import android.app.PendingIntent;
import android.atl.AtlBroadcasts;
import android.atl.AtlLoadedApp;
import android.content.IIntentReceiver;
import android.content.IIntentSender;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.StrictMode;

public final class AtlActivityManagerService implements IActivityManager {
	@Override
	public void closeSystemDialogs(String reason) {}

	// There is no drop box and no dialog. The log and the listeners get the violation in the process.
	@Override
	public void handleApplicationStrictModeViolation(IBinder app, int penaltyMask, StrictMode.ViolationInfo info) {}

	@Override
	public int sendIntentSender(IIntentSender target, IBinder whitelistToken, int code, Intent intent, String resolvedType,
	                            IIntentReceiver finishedReceiver, String requiredPermission, Bundle options) throws RemoteException {
		if (target instanceof PendingIntent.Target)
			return ((PendingIntent.Target)target).sendInner(code, intent, finishedReceiver, requiredPermission, options);
		target.send(code, intent, resolvedType, whitelistToken, finishedReceiver, requiredPermission, options);
		return 0;
	}

	@Override
	public ActivityManager.PendingIntentInfo getInfoForIntentSender(IIntentSender sender) {
		return ((PendingIntent.Target)sender).getInfo();
	}

	@Override
	public int checkPermission(String permission, int pid, int uid) {
		return AtlLoadedApp.getPrimaryApplication().getApplication().checkPermission(permission, pid, uid);
	}

	@Override
	public void setRenderThread(int tid) {}

	@Override
	public void finishReceiver(IBinder who, int resultCode, String resultData, Bundle map, boolean abortBroadcast, int flags) {
		AtlBroadcasts.finish(who, resultCode, resultData, map, abortBroadcast);
	}

	@Override
	public IBinder peekService(Intent service, String resolvedType, String callingPackage) {
		return AtlLoadedApp.getPrimaryApplication().peekService(service);
	}

	// The resolver already asked the providers of this process, and there are no others.
	@Override
	public void getProviderMimeTypeAsync(android.net.Uri uri, int userId, android.os.RemoteCallback resultCallback) {
		resultCallback.sendResult(android.os.Bundle.EMPTY);
	}
}
