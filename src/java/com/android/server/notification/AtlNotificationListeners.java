package com.android.server.notification;

import android.atl.AtlLoadedApp;
import android.atl.AtlServiceAccess;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.provider.Settings;
import android.service.notification.INotificationListener;
import android.service.notification.IStatusBarNotificationHolder;
import android.service.notification.NotificationListenerService;
import android.service.notification.NotificationRankingUpdate;
import android.service.notification.StatusBarNotification;
import android.util.ArrayMap;
import android.util.Log;
import java.util.ArrayList;
import java.util.Set;

/** NotificationListeners of Android for the listeners of this app. They see the notifications of this app only. Use it on the main thread. */
public final class AtlNotificationListeners {
	private static final ArrayMap<ComponentName, Connection> connections = new ArrayMap<>();

	private AtlNotificationListeners() {}

	private static final class Connection implements ServiceConnection {
		INotificationListener listener;

		@Override
		public void onServiceConnected(ComponentName name, IBinder service) {
			listener = INotificationListener.Stub.asInterface(service);
			call(() -> listener.onListenerConnected(update()));
		}

		@Override
		public void onServiceDisconnected(ComponentName name) {
			listener = null;
		}
	}

	/** Connects the enabled listeners and follows the setting. */
	public static void watch(Context context) {
		context.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(AtlServiceAccess.NOTIFICATION_LISTENERS), false, new ContentObserver(new Handler(Looper.getMainLooper())) {
			@Override
			public void onChange(boolean selfChange) {
				update(context);
			}
		});
		update(context);
	}

	private static void update(Context context) {
		Set<ComponentName> enabled = AtlServiceAccess.enabled(context, AtlServiceAccess.NOTIFICATION_LISTENERS);
		for (int i = connections.size() - 1; i >= 0; i--) {
			if (!enabled.contains(connections.keyAt(i)))
				unbind(connections.keyAt(i));
		}
		for (ResolveInfo service : AtlServiceAccess.active(context, AtlServiceAccess.NOTIFICATION_LISTENERS))
			bind(new ComponentName(service.serviceInfo.packageName, service.serviceInfo.name));
	}

	private static void bind(ComponentName component) {
		if (connections.containsKey(component))
			return;
		Connection connection = new Connection();
		synchronized (connections) {
			connections.put(component, connection);
		}
		Intent intent = new Intent(NotificationListenerService.SERVICE_INTERFACE).setComponent(component);
		AtlLoadedApp.getPrimaryApplication().startOrBindService(intent, connection, Context.BIND_AUTO_CREATE);
	}

	private static void unbind(ComponentName component) {
		Connection connection;
		synchronized (connections) {
			connection = connections.remove(component);
		}
		if (connection == null)
			return;
		AtlLoadedApp.unbindService(connection);
	}

	private interface Call {
		void run() throws RemoteException;
	}

	private static void call(Call call) {
		try {
			call.run();
		} catch (RemoteException e) {
			Log.e("NotificationListeners", "unable to notify listener", e);
		}
	}

	private static NotificationRankingUpdate update() {
		return new NotificationRankingUpdate(AtlNotificationManagerService.getInstance().rankings());
	}

	private static IStatusBarNotificationHolder holder(StatusBarNotification sbn) {
		return new IStatusBarNotificationHolder.Stub() {
			@Override
			public StatusBarNotification get() {
				return sbn.clone();
			}
		};
	}

	private static ArrayList<INotificationListener> listeners() {
		ArrayList<INotificationListener> list = new ArrayList<>();
		synchronized (connections) {
			for (Connection connection : connections.values()) {
				if (connection.listener != null)
					list.add(connection.listener);
			}
		}
		return list;
	}

	static boolean isConnected(INotificationListener token) {
		for (INotificationListener listener : listeners()) {
			if (listener.asBinder() == token.asBinder())
				return true;
		}
		return false;
	}

	static void requestUnbind(INotificationListener token) {
		new Handler(Looper.getMainLooper()).post(() -> {
			for (int i = connections.size() - 1; i >= 0; i--) {
				INotificationListener listener = connections.valueAt(i).listener;
				if (listener != null && listener.asBinder() == token.asBinder())
					unbind(connections.keyAt(i));
			}
		});
	}

	public static void requestRebind(Context context, ComponentName component) {
		new Handler(Looper.getMainLooper()).post(() -> {
			if (AtlServiceAccess.enabled(context, AtlServiceAccess.NOTIFICATION_LISTENERS).contains(component))
				bind(component);
		});
	}

	static void posted(StatusBarNotification sbn) {
		for (INotificationListener listener : listeners())
			call(() -> listener.onNotificationPosted(holder(sbn), update()));
	}

	static void removed(StatusBarNotification sbn, int reason) {
		for (INotificationListener listener : listeners())
			call(() -> listener.onNotificationRemoved(holder(sbn), update(), null, reason));
	}

	static void interruptionFilterChanged(int filter) {
		for (INotificationListener listener : listeners())
			call(() -> listener.onInterruptionFilterChanged(filter));
	}
}
