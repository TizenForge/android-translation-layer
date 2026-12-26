package android.app;

import android.content.Context;
import android.content.ComponentCallbacks2;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.os.IBinder;

public abstract class Service extends ContextWrapper implements ComponentCallbacks2 {
	public static final int START_STICKY_COMPATIBILITY = 0;
	public static final int START_STICKY = 1;
	public static final int START_NOT_STICKY = 2;
	public static final int START_REDELIVER_INTENT = 3;

	public static final int START_CONTINUATION_MASK = 0xf;
	public static final int START_TASK_REMOVED_COMPLETE = 1000;

	public static final int START_FLAG_REDELIVERY = 1;
	public static final int START_FLAG_RETRY = 2;

	public static final int STOP_FOREGROUND_REMOVE = 1 << 0;
	public static final int STOP_FOREGROUND_DETACH = 1 << 1;

	int foregroundId;
	Notification foregroundNoti;
	int foregroundServiceType;
	boolean isForeground;
	long createTime;
	long fgDisplayTime;
	boolean mFgsNotificationDeferred;
	boolean mFgsNotificationWasDeferred;
	boolean mFgsNotificationShown;

	public Service() {
		super(null);
	}

	public void onCreate() {
		System.out.println("Service.onCreate() called");
	}

	public void onDestroy() {
		System.out.println("Service.onDestroy() called");
	}

	public void onConfigurationChanged(Configuration newConfig) {}

	public void onLowMemory() {}

	public void onTrimMemory(int level) {}

	public abstract IBinder onBind(Intent intent);

	public int onStartCommand(Intent intent, int flags, int startId) {
		System.out.println("Service.onStartCommand(" + intent + ", " + flags + ", " + startId + ") called");
		onStart(intent, startId);
		return START_STICKY;
	}

	public final void startForeground(int id, Notification notification) {
		ActiveServices.setServiceForeground(this, id, notification.clone(), 0, ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST);
	}

	public final void startForeground(int id, Notification notification, int foregroundServiceType) {
		ActiveServices.setServiceForeground(this, id, notification.clone(), 0, foregroundServiceType);
	}

	@Deprecated
	public final void stopForeground(boolean removeNotification) {
		stopForeground(removeNotification ? STOP_FOREGROUND_REMOVE : 0);
	}

	public final void stopForeground(int flags) {
		ActiveServices.setServiceForeground(this, 0, null, flags, 0);
	}

	public final int getForegroundServiceType() {
		return foregroundServiceType;
	}

	public Application getApplication() {
		return ContextImpl.appOf(this).getApplication();
	}

	public final void stopSelf(int startId) {
		stopSelfResult(startId);
	}

	public final void stopSelf() {
		stopSelf(-1);
	}

	public final boolean stopSelfResult(int startId) {
		return ContextImpl.appOf(this).stopServiceToken(this, startId);
	}

	@Override
	protected void attachBaseContext(Context newBase) {
		super.attachBaseContext(newBase);
	}

	public final void attachContext(Context context) {
		attachBaseContext(context);
	}

	@Deprecated
	public void onStart(Intent intent, int startId) {}

	// generated stubs
	public void onTaskRemoved(android.content.Intent a0) {}
	public boolean onUnbind(android.content.Intent a0) { return false; }
	public void onRebind(Intent intent) {}

	// generated stubs
	protected void dump(java.io.FileDescriptor fd, java.io.PrintWriter writer, java.lang.String[] args) {
		writer.println("nothing to dump");
	}
}
