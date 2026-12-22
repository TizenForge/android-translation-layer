/* Copyright (C) 2007 The Android Open Source Project */
package com.android.server.notification;

import android.app.ActiveServices;
import android.app.ActivityThread;
import android.app.AtlNotificationPopups;
import android.app.AutomaticZenRule;
import android.app.INotificationManager;
import android.app.ITransientNotification;
import android.app.ITransientNotificationCallback;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.atl.AtlServiceAccess;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ParceledListSlice;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.service.notification.Condition;
import android.service.notification.INotificationListener;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.service.notification.ZenModeConfig;
import android.util.ArrayMap;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.WindowManager;
import android.widget.Toast;
import android.widget.ToastPresenter;
import com.android.server.wm.AtlWindowManagerService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/** NotificationManagerService for this app: the toast queue, the notifications, their channels and their listeners. */
public final class AtlNotificationManagerService extends INotificationManager.Default {
	private static final String TAG = "NotificationService";
	private static final int MAX_PACKAGE_TOASTS = 5;
	private static final int LONG_DELAY = 3500;
	private static final int SHORT_DELAY = 2000;
	private static final int FINISH_TOKEN_TIMEOUT = 11 * 1000;

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final ArrayList<ToastRecord> queue = new ArrayList<ToastRecord>();
	private boolean currentToastShown;

	private static final AtlNotificationManagerService instance = new AtlNotificationManagerService();
	private final Binder binder = new Binder();

	private AtlNotificationManagerService() {
		binder.attachInterface(this, INotificationManager.Stub.DESCRIPTOR);
	}

	private volatile boolean policyAccess = true;

	public static AtlNotificationManagerService getInstance() {
		return instance;
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	private abstract class ToastRecord {
		final String pkg;
		final IBinder token;
		final Binder windowToken = new Binder();
		int duration;

		ToastRecord(String pkg, IBinder token, int duration) {
			this.pkg = pkg;
			this.token = token;
			this.duration = duration;
		}

		abstract boolean show();

		abstract void hide();
	}

	private final class CustomToastRecord extends ToastRecord {
		private final ITransientNotification callback;

		CustomToastRecord(String pkg, IBinder token, ITransientNotification callback, int duration) {
			super(pkg, token, duration);
			this.callback = callback;
		}

		@Override
		boolean show() {
			try {
				callback.show(windowToken);
				return true;
			} catch (RemoteException e) {
				Log.w(TAG, "cannot show the toast of " + pkg, e);
				return false;
			}
		}

		@Override
		void hide() {
			try {
				callback.hide();
			} catch (RemoteException e) {
				Log.w(TAG, "cannot hide the toast of " + pkg, e);
			}
		}
	}

	private final class TextToastRecord extends ToastRecord {
		private final CharSequence text;
		private final ITransientNotificationCallback callback;
		private ToastPresenter presenter;

		TextToastRecord(String pkg, IBinder token, CharSequence text, ITransientNotificationCallback callback, int duration) {
			super(pkg, token, duration);
			this.text = text;
			this.callback = callback;
		}

		@Override
		boolean show() {
			handler.post(new Runnable() {
				@Override
				public void run() {
					Context context = new ContextThemeWrapper(ActivityThread.currentApplication(), com.android.internal.R.style.Theme_DeviceDefault);
					presenter = new ToastPresenter(context, null, AtlNotificationManagerService.this, pkg);
					int gravity = context.getResources().getInteger(com.android.internal.R.integer.config_toastDefaultGravity);
					int offset = context.getResources().getDimensionPixelSize(com.android.internal.R.dimen.toast_y_offset);
					presenter.show(ToastPresenter.getTextToastView(context, text), token, windowToken, duration, gravity, 0, offset, 0, 0, callback);
				}
			});
			return true;
		}

		@Override
		void hide() {
			handler.post(new Runnable() {
				@Override
				public void run() {
					if (presenter != null && presenter.getView() != null)
						presenter.hide(callback);
				}
			});
		}
	}

	private final class DurationReached implements Runnable {
		private final ToastRecord record;

		DurationReached(ToastRecord record) {
			this.record = record;
		}

		@Override
		public void run() {
			synchronized (queue) {
				int index = indexOf(record.pkg, record.token);
				if (index >= 0)
					cancel(index);
			}
		}
	}

	private int indexOf(String pkg, IBinder token) {
		for (int i = 0; i < queue.size(); i++) {
			ToastRecord record = queue.get(i);
			if (record.pkg.equals(pkg) && record.token == token)
				return i;
		}
		return -1;
	}

	private void enqueue(ToastRecord added) {
		synchronized (queue) {
			int index = indexOf(added.pkg, added.token);
			if (index >= 0) {
				queue.get(index).duration = added.duration;
			} else {
				if (queue.size() >= MAX_PACKAGE_TOASTS) {
					Log.e(TAG, "Package has already queued " + queue.size() + " toasts. Not showing more. Package=" + added.pkg);
					return;
				}
				AtlWindowManagerService.getInstance().addWindowToken(added.windowToken, WindowManager.LayoutParams.TYPE_TOAST, Display.DEFAULT_DISPLAY, null);
				queue.add(added);
				index = queue.size() - 1;
			}
			if (index == 0)
				showNext(false);
		}
	}

	private void showNext(boolean lastWasText) {
		if (currentToastShown)
			return;
		while (!queue.isEmpty()) {
			ToastRecord record = queue.get(0);
			if (record.show()) {
				int delay = record.duration == Toast.LENGTH_LONG ? LONG_DELAY : SHORT_DELAY;
				if (lastWasText)
					delay += 250;
				if (record instanceof TextToastRecord)
					delay += 333;
				handler.postDelayed(new DurationReached(record), record, delay);
				currentToastShown = true;
				return;
			}
			queue.remove(0);
		}
	}

	private void cancel(int index) {
		ToastRecord record = queue.get(index);
		// The delayed job must not hold the record, because the record holds the activity of the toast.
		final IBinder windowToken = record.windowToken;
		record.hide();
		if (index == 0)
			currentToastShown = false;
		queue.remove(index);
		AtlWindowManagerService.getInstance().removeWindowToken(windowToken, false, Display.DEFAULT_DISPLAY);
		handler.removeCallbacksAndMessages(record);
		handler.postDelayed(new Runnable() {
			@Override
			public void run() {
				removeWindows(windowToken);
			}
		}, windowToken, FINISH_TOKEN_TIMEOUT);
		if (!queue.isEmpty())
			showNext(record instanceof TextToastRecord);
	}

	private void removeWindows(IBinder windowToken) {
		handler.removeCallbacksAndMessages(windowToken);
		AtlWindowManagerService.getInstance().removeWindowToken(windowToken, true, Display.DEFAULT_DISPLAY);
	}

	@Override
	public void enqueueTextToast(String pkg, IBinder token, CharSequence text, int duration, int displayId, ITransientNotificationCallback callback) {
		enqueue(new TextToastRecord(pkg, token, text, callback, duration));
	}

	@Override
	public void enqueueToast(String pkg, IBinder token, ITransientNotification callback, int duration, int displayId) {
		enqueue(new CustomToastRecord(pkg, token, callback, duration));
	}

	@Override
	public void cancelToast(String pkg, IBinder token) {
		synchronized (queue) {
			int index = indexOf(pkg, token);
			if (index >= 0)
				cancel(index);
		}
	}

	@Override
	public void finishToken(String pkg, IBinder token) {
		synchronized (queue) {
			int index = indexOf(pkg, token);
			if (index >= 0)
				removeWindows(queue.get(index).windowToken);
		}
	}

	private static final class NotificationRecord {
		final Context context;
		final StatusBarNotification sbn;
		final int originalFlags;

		NotificationRecord(Context context, StatusBarNotification sbn) {
			this.context = context;
			this.sbn = sbn;
			this.originalFlags = sbn.getNotification().flags;
		}

		boolean is(String pkg, String tag, int id) {
			return sbn.getId() == id && sbn.getPackageName().equals(pkg) && (tag == null ? sbn.getTag() == null : tag.equals(sbn.getTag()));
		}

		boolean hasFlag(int flag) {
			return (sbn.getNotification().flags & flag) != 0;
		}
	}

	private static final int APP_CANNOT_CANCEL = Notification.FLAG_FOREGROUND_SERVICE | Notification.FLAG_AUTOGROUP_SUMMARY;

	private final Object lock = new Object();
	private final ArrayList<NotificationRecord> posted = new ArrayList<>();
	private final ArrayList<NotificationRecord> enqueued = new ArrayList<>();
	private final ArrayMap<String, NotificationRecord> snoozed = new ArrayMap<>();
	private final AtlNotificationChannels channels = new AtlNotificationChannels();
	private final AtlZenMode zen = new AtlZenMode();
	private String delegate;

	private static NotificationRecord find(Collection<NotificationRecord> list, String pkg, String tag, int id) {
		for (NotificationRecord r : list) {
			if (r.is(pkg, tag, id))
				return r;
		}
		return null;
	}

	private static void fix(Context context, Notification notification) {
		ApplicationInfo ai = context.getApplicationInfo();
		Notification.addFieldsFromContext(ai, notification);
		PackageManager pm = context.getPackageManager();
		if (pm.checkPermission("android.permission.USE_COLORIZED_NOTIFICATIONS", ai.packageName) == PackageManager.PERMISSION_GRANTED)
			notification.flags |= Notification.FLAG_CAN_COLORIZE;
		else
			notification.flags &= ~Notification.FLAG_CAN_COLORIZE;
		if (notification.fullScreenIntent != null && ai.targetSdkVersion >= Build.VERSION_CODES.Q
				&& pm.checkPermission("android.permission.USE_FULL_SCREEN_INTENT", ai.packageName) != PackageManager.PERMISSION_GRANTED) {
			notification.fullScreenIntent = null;
			Log.w(TAG, "Package " + ai.packageName + ": Use of fullScreenIntent requires the USE_FULL_SCREEN_INTENT permission");
		}
	}

	@Override
	public void enqueueNotificationWithTag(String pkg, String opPkg, String tag, int id, Notification notification, int userId) {
		enqueue(ActivityThread.currentApplication(), pkg, tag, id, notification == null ? null : notification.clone());
	}

	public void enqueue(Context context, String pkg, String tag, int id, Notification notification) {
		if (pkg == null || notification == null)
			throw new IllegalArgumentException("null not allowed: pkg=" + pkg + " id=" + id + " notification=" + notification);
		try {
			fix(context, notification);
		} catch (Exception e) {
			if (notification.isForegroundService())
				throw new SecurityException("Invalid FGS notification", e);
			Log.e(TAG, "Cannot fix notification", e);
			return;
		}
		if (ActiveServices.applyForegroundServiceNotification(notification, tag, id, pkg) == ActiveServices.ServiceNotificationPolicy.UPDATE_ONLY) {
			synchronized (lock) {
				if (find(posted, pkg, tag, id) == null && find(enqueued, pkg, tag, id) == null) {
					reportForegroundServiceUpdate(false, notification, id, pkg);
					return;
				}
			}
		}
		if (!channels.accepts(notification, context.getApplicationInfo().targetSdkVersion)) {
			Log.e(TAG, "No Channel found for pkg=" + pkg + ", channelId=" + notification.getChannelId() + ", id=" + id + ", tag=" + tag + ", notification=" + notification);
			return;
		}
		StatusBarNotification sbn = new StatusBarNotification(pkg, pkg, id, tag, Process.myUid(), Process.myPid(), notification, Process.myUserHandle(), null, System.currentTimeMillis());
		enqueue(new NotificationRecord(context, sbn));
	}

	public boolean has(String pkg, String tag, int id) {
		synchronized (lock) {
			return find(posted, pkg, tag, id) != null || find(enqueued, pkg, tag, id) != null;
		}
	}

	private void enqueue(NotificationRecord r) {
		handler.post(() -> {
			synchronized (lock) {
				enqueued.add(r);
			}
			handler.post(() -> post(r));
		});
	}

	private void post(NotificationRecord r) {
		synchronized (lock) {
			StatusBarNotification sbn = r.sbn;
			Notification notification = sbn.getNotification();
			// A cancel can come between the two steps.
			if (!enqueued.remove(r))
				return;
			NotificationRecord old = find(posted, sbn.getPackageName(), sbn.getTag(), sbn.getId());
			if (old == null) {
				posted.add(r);
			} else {
				posted.set(posted.indexOf(old), r);
				handler.removeCallbacksAndMessages(old);
				notification.flags |= old.sbn.getNotification().flags & Notification.FLAG_FOREGROUND_SERVICE;
			}
			if (r.hasFlag(Notification.FLAG_FOREGROUND_SERVICE))
				notification.flags |= Notification.FLAG_ONGOING_EVENT | Notification.FLAG_NO_CLEAR;
			if (notification.getSmallIcon() != null) {
				NotificationChannel channel = channels.of(notification);
				int importance = zen.intercepts(notification, channel) ? NotificationManager.IMPORTANCE_LOW : channel.getImportance();
				if (importance == NotificationManager.IMPORTANCE_NONE) {
					Log.e(TAG, "Suppressing notification from package by user request: " + channel.getId());
					posted.remove(r);
					return;
				}
				AtlNotificationPopups.post(r.context, sbn, old == null ? null : old.sbn, importance);
				handler.post(() -> AtlNotificationListeners.posted(sbn));
				if (notification.getTimeoutAfter() > 0)
					handler.postDelayed(() -> timeout(r), r, notification.getTimeoutAfter());
			} else {
				Log.e(TAG, "Not posting notification without small icon: " + notification);
				if (old != null) {
					AtlNotificationPopups.cancel(sbn);
					reportRemoved(old.sbn, NotificationListenerService.REASON_ERROR);
				}
			}
			if (notification.isForegroundService())
				reportForegroundServiceUpdate(true, notification, sbn.getId(), sbn.getPackageName());
		}
	}

	private void timeout(NotificationRecord r) {
		synchronized (lock) {
			if (posted.contains(r) && !r.hasFlag(Notification.FLAG_FOREGROUND_SERVICE))
				remove(r, NotificationListenerService.REASON_TIMEOUT);
		}
	}

	private void reportForegroundServiceUpdate(boolean shown, Notification notification, int id, String pkg) {
		handler.post(() -> ActiveServices.onForegroundServiceNotificationUpdate(shown, notification, id, pkg));
	}

	private void reportRemoved(StatusBarNotification sbn, int reason) {
		handler.post(() -> AtlNotificationListeners.removed(sbn, reason));
	}

	private void remove(NotificationRecord r, int reason) {
		boolean wasPosted = posted.remove(r);
		enqueued.remove(r);
		handler.removeCallbacksAndMessages(r);
		if (!wasPosted)
			return;
		AtlNotificationPopups.cancel(r.sbn);
		reportRemoved(r.sbn, reason);
		if (!r.sbn.getNotification().isGroupSummary())
			return;
		for (NotificationRecord child : new ArrayList<>(posted)) {
			if (child.sbn.isGroup() && !child.sbn.getNotification().isGroupSummary() && child.sbn.getGroupKey().equals(r.sbn.getGroupKey())
					&& !child.hasFlag(Notification.FLAG_FOREGROUND_SERVICE))
				remove(child, NotificationListenerService.REASON_GROUP_SUMMARY_CANCELED);
		}
	}

	private void cancel(String pkg, String tag, int id, int mustNotHaveFlags) {
		handler.post(() -> {
			synchronized (lock) {
				snoozed.values().removeIf(r -> r.is(pkg, tag, id));
				NotificationRecord r = find(posted, pkg, tag, id);
				if (r == null)
					r = find(enqueued, pkg, tag, id);
				if (r != null && !r.hasFlag(mustNotHaveFlags))
					remove(r, NotificationListenerService.REASON_APP_CANCEL);
			}
		});
	}

	public void cancelFromSystem(String pkg, String tag, int id) {
		cancel(pkg, tag, id, 0);
	}

	@Override
	public void cancelNotificationWithTag(String pkg, String opPkg, String tag, int id, int userId) {
		cancel(pkg, tag, id, APP_CANNOT_CANCEL);
	}

	@Override
	public void cancelAllNotifications(String pkg, int userId) {
		handler.post(() -> cancelAll(null, pkg, Notification.FLAG_FOREGROUND_SERVICE, NotificationListenerService.REASON_APP_CANCEL_ALL));
	}

	private void cancelAll(String channel, String pkg, int mustNotHaveFlags, int reason) {
		synchronized (lock) {
			if (channel == null)
				snoozed.clear();
			ArrayList<NotificationRecord> all = new ArrayList<>(posted);
			all.addAll(enqueued);
			for (NotificationRecord r : all) {
				if (r.sbn.getPackageName().equals(pkg) && !r.hasFlag(mustNotHaveFlags) && (channel == null || channel.equals(r.sbn.getNotification().getChannelId())))
					remove(r, reason);
			}
		}
	}

	public void removeForegroundServiceFlag(String pkg, int id) {
		handler.post(() -> {
			synchronized (lock) {
				// A second post by the service shares its object with the posted record, so the posted record must be the last.
				ArrayList<NotificationRecord> all = new ArrayList<>(enqueued);
				all.addAll(posted);
				for (NotificationRecord r : all) {
					if (r.is(pkg, null, id))
						r.sbn.getNotification().flags = r.originalFlags & ~Notification.FLAG_FOREGROUND_SERVICE;
				}
				NotificationRecord shown = find(posted, pkg, null, id);
				if (shown != null)
					handler.post(() -> AtlNotificationListeners.posted(shown.sbn));
			}
		});
	}

	@Override
	public ParceledListSlice getAppActiveNotifications(String pkg, int userId) {
		ArrayList<StatusBarNotification> list = new ArrayList<>();
		synchronized (lock) {
			for (NotificationRecord r : posted) {
				if (r.sbn.getPackageName().equals(pkg))
					list.add(r.sbn.clone());
			}
		}
		return new ParceledListSlice<>(list);
	}

	/** The posted notifications with these keys, or all for null. */
	List<StatusBarNotification> active(String[] keys) {
		ArrayList<StatusBarNotification> list = new ArrayList<>();
		synchronized (lock) {
			for (NotificationRecord r : posted) {
				if (keys == null || Arrays.asList(keys).contains(r.sbn.getKey()))
					list.add(r.sbn);
			}
		}
		return list;
	}

	NotificationListenerService.Ranking[] rankings() {
		List<StatusBarNotification> active = active(null);
		NotificationListenerService.Ranking[] rankings = new NotificationListenerService.Ranking[active.size()];
		for (int i = 0; i < rankings.length; i++) {
			Notification notification = active.get(i).getNotification();
			NotificationChannel channel = channels.of(notification);
			rankings[i] = new NotificationListenerService.Ranking();
			rankings[i].populate(active.get(i).getKey(), i, !zen.intercepts(notification, channel), NotificationManager.VISIBILITY_NO_OVERRIDE, 0, channel.getImportance(),
					null, null, channel, new ArrayList<>(), new ArrayList<>(), channel.canShowBadge(), NotificationListenerService.Ranking.USER_SENTIMENT_NEUTRAL,
					false, -1, false, new ArrayList<>(), new ArrayList<>(), false, false, false, null, 0, false);
		}
		return rankings;
	}

	@Override
	public ParceledListSlice getActiveNotificationsFromListener(INotificationListener token, String[] keys, int trim) {
		ArrayList<StatusBarNotification> list = new ArrayList<>();
		if (AtlNotificationListeners.isConnected(token)) {
			for (StatusBarNotification sbn : active(keys))
				list.add(trim == NotificationListenerService.TRIM_FULL ? sbn.clone() : sbn.cloneLight());
		}
		return new ParceledListSlice<>(list);
	}

	/** A listener removes notifications as the user does, so the ongoing ones stay. */
	@Override
	public void cancelNotificationsFromListener(INotificationListener token, String[] keys) {
		handler.post(() -> {
			if (!AtlNotificationListeners.isConnected(token))
				return;
			synchronized (lock) {
				for (StatusBarNotification sbn : active(keys)) {
					NotificationRecord r = find(posted, sbn.getPackageName(), sbn.getTag(), sbn.getId());
					if (r != null && sbn.isClearable())
						remove(r, keys == null ? NotificationListenerService.REASON_LISTENER_CANCEL_ALL : NotificationListenerService.REASON_LISTENER_CANCEL);
				}
			}
		});
	}

	@Override
	public void snoozeNotificationUntilFromListener(INotificationListener token, String key, long duration) {
		if (duration <= 0 || key == null)
			return;
		handler.post(() -> {
			synchronized (lock) {
				for (StatusBarNotification sbn : active(new String[] {key})) {
					NotificationRecord r = find(posted, sbn.getPackageName(), sbn.getTag(), sbn.getId());
					remove(r, NotificationListenerService.REASON_SNOOZED);
					snoozed.put(key, r);
					handler.postDelayed(() -> {
						synchronized (lock) {
							if (snoozed.get(key) == r) {
								snoozed.remove(key);
								enqueue(r);
							}
						}
					}, duration);
				}
			}
		});
	}

	@Override
	public ParceledListSlice getSnoozedNotificationsFromListener(INotificationListener token, int trim) {
		ArrayList<StatusBarNotification> list = new ArrayList<>();
		synchronized (lock) {
			for (NotificationRecord r : snoozed.values())
				list.add(r.sbn.clone());
		}
		return new ParceledListSlice<>(list);
	}

	@Override
	public void requestBindListener(ComponentName component) {
		AtlNotificationListeners.requestRebind(ActivityThread.currentApplication(), component);
	}

	@Override
	public void requestUnbindListener(INotificationListener token) {
		AtlNotificationListeners.requestUnbind(token);
	}

	@Override
	public int getInterruptionFilterFromListener(INotificationListener token) {
		return NotificationManager.zenModeToInterruptionFilter(zen.mode());
	}

	@Override
	public void requestInterruptionFilterFromListener(INotificationListener token, int filter) {
		zen.setManual(NotificationManager.zenModeFromInterruptionFilter(filter, -1), null, ActivityThread.currentPackageName());
	}

	@Override
	public boolean isNotificationListenerAccessGranted(ComponentName listener) {
		return enabledListeners().contains(listener);
	}

	@Override
	public boolean isNotificationListenerAccessGrantedForUser(ComponentName listener, int userId) {
		return isNotificationListenerAccessGranted(listener);
	}

	@Override
	public void setNotificationListenerAccessGranted(ComponentName listener, boolean granted, boolean userSet) {
		AtlServiceAccess.setEnabled(ActivityThread.currentApplication(), AtlServiceAccess.NOTIFICATION_LISTENERS, listener, granted);
	}

	@Override
	public void setNotificationListenerAccessGrantedForUser(ComponentName listener, int userId, boolean granted, boolean userSet) {
		setNotificationListenerAccessGranted(listener, granted, userSet);
	}

	private static Collection<ComponentName> enabledListeners() {
		return AtlServiceAccess.enabled(ActivityThread.currentApplication(), AtlServiceAccess.NOTIFICATION_LISTENERS);
	}

	@Override
	public List<ComponentName> getEnabledNotificationListeners(int userId) {
		return new ArrayList<>(enabledListeners());
	}

	@Override
	public List<String> getEnabledNotificationListenerPackages() {
		ArrayList<String> packages = new ArrayList<>();
		for (ComponentName listener : enabledListeners()) {
			if (!packages.contains(listener.getPackageName()))
				packages.add(listener.getPackageName());
		}
		return packages;
	}

	@Override
	public boolean hasEnabledNotificationListener(String pkg, int userId) {
		return getEnabledNotificationListenerPackages().contains(pkg);
	}

	@Override
	public boolean areNotificationsEnabled(String pkg) {
		return true;
	}

	@Override
	public boolean areNotificationsEnabledForPackage(String pkg, int uid) {
		return true;
	}

	@Override
	public int getPackageImportance(String pkg) {
		return NotificationManager.IMPORTANCE_DEFAULT;
	}

	@Override
	public boolean canShowBadge(String pkg, int uid) {
		return true;
	}

	@Override
	public boolean isPackagePaused(String pkg) {
		return false;
	}

	@Override
	public List<String> getAllowedAssistantAdjustments(String pkg) {
		return new ArrayList<>();
	}

	@Override
	public void createNotificationChannelGroups(String pkg, ParceledListSlice list) {
		for (Object group : list.getList())
			channels.createGroup((NotificationChannelGroup)group);
	}

	@Override
	public void createNotificationChannels(String pkg, ParceledListSlice list) {
		for (Object channel : list.getList())
			channels.create((NotificationChannel)channel);
	}

	@Override
	public void createNotificationChannelsForPackage(String pkg, int uid, ParceledListSlice list) {
		createNotificationChannels(pkg, list);
	}

	@Override
	public void updateNotificationChannelForPackage(String pkg, int uid, NotificationChannel channel) {
		channels.update(channel);
	}

	@Override
	public void updateNotificationChannelGroupForPackage(String pkg, int uid, NotificationChannelGroup group) {
		channels.updateGroup(group);
	}

	@Override
	public NotificationChannel getNotificationChannel(String callingPkg, int userId, String pkg, String id) {
		return channels.get(id, false);
	}

	@Override
	public NotificationChannel getNotificationChannelForPackage(String pkg, int uid, String id, String conversationId, boolean includeDeleted) {
		return conversationId == null ? channels.get(id, includeDeleted) : channels.conversation(id, conversationId, true);
	}

	@Override
	public NotificationChannel getConversationNotificationChannel(String callingPkg, int userId, String pkg, String id, boolean orParent, String conversationId) {
		return channels.conversation(id, conversationId, orParent);
	}

	@Override
	public ParceledListSlice getNotificationChannels(String callingPkg, String pkg, int userId) {
		return new ParceledListSlice<>(channels.list(false));
	}

	@Override
	public ParceledListSlice getNotificationChannelsForPackage(String pkg, int uid, boolean includeDeleted) {
		return new ParceledListSlice<>(channels.list(includeDeleted));
	}

	@Override
	public int getNumNotificationChannelsForPackage(String pkg, int uid, boolean includeDeleted) {
		return channels.list(includeDeleted).size();
	}

	@Override
	public NotificationChannelGroup getNotificationChannelGroup(String pkg, String id) {
		return channels.group(id);
	}

	@Override
	public ParceledListSlice getNotificationChannelGroups(String pkg) {
		return new ParceledListSlice<>(channels.groups());
	}

	@Override
	public ParceledListSlice getNotificationChannelsFromPrivilegedListener(INotificationListener token, String pkg, UserHandle user) {
		return getNotificationChannels(pkg, pkg, 0);
	}

	@Override
	public ParceledListSlice getNotificationChannelGroupsFromPrivilegedListener(INotificationListener token, String pkg, UserHandle user) {
		return getNotificationChannelGroups(pkg);
	}

	@Override
	public void updateNotificationChannelFromPrivilegedListener(INotificationListener token, String pkg, UserHandle user, NotificationChannel channel) {
		channels.update(channel);
	}

	@Override
	public void updateNotificationChannelGroupFromPrivilegedListener(INotificationListener token, String pkg, UserHandle user, NotificationChannelGroup group) {
		channels.updateGroup(group);
	}

	private void checkNoForegroundService(String pkg, String channel) {
		synchronized (lock) {
			for (NotificationRecord r : posted) {
				if (r.sbn.getPackageName().equals(pkg) && r.hasFlag(Notification.FLAG_FOREGROUND_SERVICE) && channel.equals(r.sbn.getNotification().getChannelId()))
					throw new SecurityException("Not allowed to delete channel " + channel + " with a foreground service");
			}
		}
	}

	@Override
	public void deleteNotificationChannel(String pkg, String id) {
		if (NotificationChannel.DEFAULT_CHANNEL_ID.equals(id))
			throw new IllegalArgumentException("Cannot delete default channel");
		if (channels.get(id, false) == null)
			return;
		checkNoForegroundService(pkg, id);
		channels.delete(id);
		handler.post(() -> cancelAll(id, pkg, 0, NotificationListenerService.REASON_CHANNEL_BANNED));
	}

	@Override
	public void deleteNotificationChannelGroup(String pkg, String id) {
		NotificationChannelGroup group = channels.group(id);
		if (group == null)
			return;
		for (NotificationChannel channel : group.getChannels())
			checkNoForegroundService(pkg, channel.getId());
		for (NotificationChannel channel : channels.deleteGroup(id))
			handler.post(() -> cancelAll(channel.getId(), pkg, 0, NotificationListenerService.REASON_CHANNEL_BANNED));
	}

	@Override
	public void setNotificationDelegate(String pkg, String newDelegate) {
		delegate = newDelegate;
	}

	@Override
	public String getNotificationDelegate(String pkg) {
		return delegate;
	}

	@Override
	public boolean canNotifyAsPackage(String callingPkg, String targetPkg, int userId) {
		return callingPkg.equals(targetPkg);
	}

	/** The state applies to this app only, so the user does not have to give the access. */
	@Override
	public boolean isNotificationPolicyAccessGranted(String pkg) {
		return policyAccess;
	}

	@Override
	public boolean isNotificationPolicyAccessGrantedForPackage(String pkg) {
		return policyAccess;
	}

	// The shell commands `cmd notification allow_dnd` and `disallow_dnd` of tests change only the reported value.
	public void setPolicyAccess(boolean granted) {
		policyAccess = granted;
	}

	@Override
	public NotificationManager.Policy getNotificationPolicy(String pkg) {
		return zen.policy();
	}

	@Override
	public NotificationManager.Policy getConsolidatedNotificationPolicy() {
		return zen.consolidatedPolicy();
	}

	@Override
	public void setNotificationPolicy(String pkg, NotificationManager.Policy policy) {
		zen.setPolicy(policy, ActivityThread.currentApplication().getApplicationInfo().targetSdkVersion);
	}

	@Override
	public void setInterruptionFilter(String pkg, int filter) {
		int mode = NotificationManager.zenModeFromInterruptionFilter(filter, -1);
		if (mode == -1)
			throw new IllegalArgumentException("Invalid filter: " + filter);
		zen.setManual(mode, null, pkg);
	}

	@Override
	public int getZenMode() {
		return zen.mode();
	}

	@Override
	public ZenModeConfig getZenModeConfig() {
		return zen.config();
	}

	@Override
	public void setZenMode(int mode, Uri conditionId, String reason) {
		zen.setManual(mode, conditionId, ActivityThread.currentPackageName());
	}

	@Override
	public List<ZenModeConfig.ZenRule> getZenRules() {
		return zen.rules();
	}

	@Override
	public AutomaticZenRule getAutomaticZenRule(String id) {
		return zen.get(id);
	}

	@Override
	public String addAutomaticZenRule(AutomaticZenRule rule, String pkg) {
		return zen.add(rule, pkg);
	}

	@Override
	public boolean updateAutomaticZenRule(String id, AutomaticZenRule rule) {
		return zen.change(id, rule, ActivityThread.currentPackageName());
	}

	@Override
	public boolean removeAutomaticZenRule(String id) {
		return zen.remove(id);
	}

	@Override
	public boolean removeAutomaticZenRules(String pkg) {
		return zen.removeAll(pkg);
	}

	@Override
	public int getRuleInstanceCount(ComponentName owner) {
		int count = 0;
		for (ZenModeConfig.ZenRule rule : zen.rules()) {
			if (owner.equals(rule.component) || owner.equals(rule.configurationActivity))
				count++;
		}
		return count;
	}

	@Override
	public void setAutomaticZenRuleState(String id, Condition condition) {
		zen.setState(id, condition);
	}

	@Override
	public boolean matchesCallFilter(Bundle extras) {
		return zen.mode() == 0;
	}
}
