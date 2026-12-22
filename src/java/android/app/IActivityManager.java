package android.app;

import android.content.IIntentReceiver;
import android.content.IIntentSender;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteCallback;
import android.os.RemoteException;
import android.os.StrictMode;

public interface IActivityManager {
	void closeSystemDialogs(String reason) throws RemoteException;
	int sendIntentSender(IIntentSender target, IBinder whitelistToken, int code, Intent intent, String resolvedType,
	                     IIntentReceiver finishedReceiver, String requiredPermission, Bundle options) throws RemoteException;
	ActivityManager.PendingIntentInfo getInfoForIntentSender(IIntentSender sender) throws RemoteException;
	int checkPermission(String permission, int pid, int uid) throws RemoteException;
	void setRenderThread(int tid) throws RemoteException;
	void finishReceiver(IBinder who, int resultCode, String resultData, Bundle map, boolean abortBroadcast, int flags) throws RemoteException;
	void getProviderMimeTypeAsync(Uri uri, int userId, RemoteCallback resultCallback) throws RemoteException;
	void handleApplicationStrictModeViolation(IBinder app, int penaltyMask, StrictMode.ViolationInfo info) throws RemoteException;
	IBinder peekService(Intent service, String resolvedType, String callingPackage) throws RemoteException;
}
