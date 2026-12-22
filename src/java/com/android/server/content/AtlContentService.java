package com.android.server.content;

import android.accounts.Account;
import android.atl.AtlLoadedApp;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.IContentService;
import android.content.ISyncAdapter;
import android.content.ISyncContext;
import android.content.ISyncStatusObserver;
import android.content.Intent;
import android.content.PeriodicSync;
import android.content.ServiceConnection;
import android.content.SyncAdapterType;
import android.content.SyncInfo;
import android.content.SyncRequest;
import android.content.SyncResult;
import android.database.IContentObserver;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Log;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class AtlContentService extends IContentService.Default {
	private static final String TAG = "ContentService";

	private static final class ObserverEntry {
		final List<String> segments;
		final boolean notifyForDescendants;
		final IContentObserver observer;

		ObserverEntry(Uri uri, boolean notifyForDescendants, IContentObserver observer) {
			this.segments = segments(uri);
			this.notifyForDescendants = notifyForDescendants;
			this.observer = observer;
		}
	}

	private static final class Target {
		final Account account;
		final String authority;

		Target(Account account, String authority) {
			this.account = account;
			this.authority = authority;
		}

		boolean matches(Account account, String authority) {
			return (account == null || account.equals(this.account)) && (authority == null || authority.equals(this.authority));
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Target && Objects.equals(account, ((Target)other).account) && Objects.equals(authority, ((Target)other).authority);
		}

		@Override
		public int hashCode() {
			return Objects.hash(account, authority);
		}
	}

	private static final class ActiveSync {
		final SyncInfo info;
		ISyncAdapter adapter;
		ISyncContext context;

		ActiveSync(SyncInfo info) {
			this.info = info;
		}
	}

	private final Binder binder = new Binder();
	private final ArrayList<ObserverEntry> observers = new ArrayList<>();
	private final ArrayMap<IBinder, Integer> statusObservers = new ArrayMap<>();
	private final ArrayMap<Target, Integer> syncable = new ArrayMap<>();
	private final ArrayMap<Target, Boolean> automatic = new ArrayMap<>();
	private final ArrayMap<Target, ArrayList<PeriodicSync>> periodic = new ArrayMap<>();
	private final ArrayMap<Target, ActiveSync> active = new ArrayMap<>();
	private boolean masterAutomatic = true;

	public AtlContentService() {
		binder.attachInterface(this, IContentService.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	private static List<String> segments(Uri uri) {
		ArrayList<String> segments = new ArrayList<>();
		segments.add(uri.getAuthority());
		segments.addAll(uri.getPathSegments());
		return segments;
	}

	private static boolean startsWith(List<String> list, List<String> prefix) {
		if (prefix.size() > list.size())
			return false;
		for (int i = 0; i < prefix.size(); i++) {
			if (!TextUtils.equals(list.get(i), prefix.get(i)))
				return false;
		}
		return true;
	}

	@Override
	public void registerContentObserver(Uri uri, boolean notifyForDescendants, IContentObserver observer, int userHandle, int targetSdkVersion) {
		if (observer == null || uri == null)
			throw new IllegalArgumentException("You must pass a valid uri and observer");
		synchronized (observers) {
			observers.add(new ObserverEntry(uri, notifyForDescendants, observer));
		}
	}

	@Override
	public void unregisterContentObserver(IContentObserver observer) {
		if (observer == null)
			throw new IllegalArgumentException("You must pass a valid observer");
		synchronized (observers) {
			for (int i = observers.size() - 1; i >= 0; i--) {
				if (observers.get(i).observer.asBinder() == observer.asBinder())
					observers.remove(i);
			}
		}
	}

	@Override
	public void notifyChange(Uri[] uris, IContentObserver observer, boolean observerWantsSelfNotifications, int flags, int userHandle, int targetSdkVersion, String callingPackage) {
		IBinder self = observer != null ? observer.asBinder() : null;
		LinkedHashMap<IContentObserver, ArrayList<Uri>> targets = new LinkedHashMap<>();
		synchronized (observers) {
			if (observers.isEmpty())
				return;
			for (Uri uri : uris) {
				List<String> changed = segments(uri);
				for (ObserverEntry entry : observers) {
					if (entry.observer.asBinder() == self && !observerWantsSelfNotifications)
						continue;
					if (startsWith(entry.segments, changed)) {
						if ((flags & ContentResolver.NOTIFY_SKIP_NOTIFY_FOR_DESCENDANTS) != 0 && entry.notifyForDescendants)
							continue;
					} else if (!entry.notifyForDescendants || !startsWith(changed, entry.segments)) {
						continue;
					}
					ArrayList<Uri> list = targets.get(entry.observer);
					if (list == null) {
						list = new ArrayList<>();
						targets.put(entry.observer, list);
					}
					list.add(uri);
				}
			}
		}
		for (Map.Entry<IContentObserver, ArrayList<Uri>> target : targets.entrySet()) {
			try {
				target.getKey().onChangeEtc(target.getKey().asBinder() == self, target.getValue().toArray(new Uri[0]), flags, userHandle);
			} catch (RemoteException e) {
				Log.w(TAG, "The observer failed", e);
			}
		}
	}

	private void statusChanged(int which) {
		ArrayList<IBinder> targets = new ArrayList<>();
		synchronized (this) {
			for (int i = 0; i < statusObservers.size(); i++) {
				if ((statusObservers.valueAt(i) & which) != 0)
					targets.add(statusObservers.keyAt(i));
			}
		}
		for (IBinder target : targets) {
			try {
				ISyncStatusObserver.Stub.asInterface(target).onStatusChanged(which);
			} catch (RemoteException e) {
				Log.w(TAG, "The sync observer failed", e);
			}
		}
	}

	@Override
	public synchronized void addStatusChangeListener(int mask, ISyncStatusObserver callback) {
		if (callback != null)
			statusObservers.put(callback.asBinder(), mask);
	}

	@Override
	public synchronized void removeStatusChangeListener(ISyncStatusObserver callback) {
		if (callback != null)
			statusObservers.remove(callback.asBinder());
	}

	@Override
	public void requestSync(Account account, String authority, Bundle extras, String callingPackage) {
		startSync(account, authority, extras);
	}

	@Override
	public void sync(SyncRequest request, String callingPackage) {
		syncAsUser(request, 0, callingPackage);
	}

	@Override
	public void syncAsUser(SyncRequest request, int userId, String callingPackage) {
		if (request.isPeriodic())
			addPeriodicSync(request.getAccount(), request.getProvider(), request.getBundle(), request.getSyncRunTime());
		else
			startSync(request.getAccount(), request.getProvider(), request.getBundle());
	}

	private void startSync(Account account, final String authority, Bundle extras) {
		final Target target = new Target(account, authority);
		final Account syncAccount = account;
		final Bundle syncExtras = new Bundle(extras);
		final ActiveSync sync = new ActiveSync(new SyncInfo(0, account, authority, SystemClock.elapsedRealtime()));
		synchronized (this) {
			if (active.containsKey(target))
				return;
			active.put(target, sync);
		}
		statusChanged(ContentResolver.SYNC_OBSERVER_TYPE_ACTIVE);
		final AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
		Intent intent = new Intent("android.content.SyncAdapter").setPackage(app.pkg.packageName);
		ComponentName component = app.startOrBindService(intent, new ServiceConnection() {
			@Override
			public void onServiceConnected(ComponentName name, IBinder service) {
				final ServiceConnection connection = this;
				ISyncAdapter adapter = ISyncAdapter.Stub.asInterface(service);
				ISyncContext context = new ISyncContext.Stub() {
					@Override
					public void sendHeartbeat() {}

					@Override
					public void onFinished(SyncResult result) {
						Log.i(TAG, "The sync of " + authority + " is complete: " + result);
						finishSync(target, sync);
						app.getApplication().unbindService(connection);
					}
				};
				synchronized (AtlContentService.this) {
					sync.adapter = adapter;
					sync.context = context;
				}
				try {
					adapter.startSync(context, authority, syncAccount, syncExtras);
				} catch (RemoteException e) {
					finishSync(target, sync);
				}
			}

			@Override
			public void onServiceDisconnected(ComponentName name) {
				finishSync(target, sync);
			}
		}, Context.BIND_AUTO_CREATE);
		if (component == null) {
			Log.w(TAG, "There is no sync adapter in " + app.pkg.packageName);
			finishSync(target, sync);
		}
	}

	private void finishSync(Target target, ActiveSync sync) {
		synchronized (this) {
			if (active.get(target) != sync)
				return;
			active.remove(target);
		}
		statusChanged(ContentResolver.SYNC_OBSERVER_TYPE_ACTIVE);
	}

	@Override
	public void cancelSync(Account account, String authority, ComponentName component) {
		ArrayList<ActiveSync> canceled = new ArrayList<>();
		synchronized (this) {
			for (int i = 0; i < active.size(); i++) {
				if (active.keyAt(i).matches(account, authority) && active.valueAt(i).adapter != null)
					canceled.add(active.valueAt(i));
			}
		}
		for (ActiveSync sync : canceled) {
			try {
				sync.adapter.cancelSync(sync.context);
			} catch (RemoteException e) {
				Log.w(TAG, "The sync adapter failed", e);
			}
		}
	}

	@Override
	public void cancelSyncAsUser(Account account, String authority, ComponentName component, int userId) {
		cancelSync(account, authority, component);
	}

	@Override
	public void cancelRequest(SyncRequest request) {
		if (request.isPeriodic())
			removePeriodicSync(request.getAccount(), request.getProvider(), request.getBundle());
		cancelSync(request.getAccount(), request.getProvider(), null);
	}

	@Override
	public synchronized boolean getSyncAutomatically(Account account, String authority) {
		return Boolean.TRUE.equals(automatic.get(new Target(account, authority)));
	}

	@Override
	public boolean getSyncAutomaticallyAsUser(Account account, String authority, int userId) {
		return getSyncAutomatically(account, authority);
	}

	@Override
	public void setSyncAutomatically(Account account, String authority, boolean sync) {
		synchronized (this) {
			if (getSyncAutomatically(account, authority) == sync)
				return;
			automatic.put(new Target(account, authority), sync);
		}
		statusChanged(ContentResolver.SYNC_OBSERVER_TYPE_SETTINGS);
	}

	@Override
	public void setSyncAutomaticallyAsUser(Account account, String authority, boolean sync, int userId) {
		setSyncAutomatically(account, authority, sync);
	}

	@Override
	public synchronized List<PeriodicSync> getPeriodicSyncs(Account account, String authority, ComponentName component) {
		ArrayList<PeriodicSync> syncs = periodic.get(new Target(account, authority));
		return syncs != null ? new ArrayList<>(syncs) : new ArrayList<PeriodicSync>();
	}

	@Override
	public synchronized void addPeriodicSync(Account account, String authority, Bundle extras, long pollFrequency) {
		removePeriodicSync(account, authority, extras);
		Target target = new Target(account, authority);
		ArrayList<PeriodicSync> syncs = periodic.get(target);
		if (syncs == null) {
			syncs = new ArrayList<>();
			periodic.put(target, syncs);
		}
		syncs.add(new PeriodicSync(account, authority, extras, pollFrequency));
	}

	@Override
	public synchronized void removePeriodicSync(Account account, String authority, Bundle extras) {
		ArrayList<PeriodicSync> syncs = periodic.get(new Target(account, authority));
		for (int i = syncs != null ? syncs.size() - 1 : -1; i >= 0; i--) {
			if (PeriodicSync.syncExtrasEquals(syncs.get(i).extras, extras))
				syncs.remove(i);
		}
	}

	@Override
	public synchronized int getIsSyncable(Account account, String authority) {
		Integer state = syncable.get(new Target(account, authority));
		return state != null ? state : -1;
	}

	@Override
	public int getIsSyncableAsUser(Account account, String authority, int userId) {
		return getIsSyncable(account, authority);
	}

	@Override
	public void setIsSyncable(Account account, String authority, int state) {
		synchronized (this) {
			syncable.put(new Target(account, authority), state > 0 ? 1 : state < 0 ? -1 : 0);
		}
		statusChanged(ContentResolver.SYNC_OBSERVER_TYPE_SETTINGS);
	}

	@Override
	public void setIsSyncableAsUser(Account account, String authority, int state, int userId) {
		setIsSyncable(account, authority, state);
	}

	@Override
	public void setMasterSyncAutomatically(boolean flag) {
		synchronized (this) {
			if (masterAutomatic == flag)
				return;
			masterAutomatic = flag;
		}
		statusChanged(ContentResolver.SYNC_OBSERVER_TYPE_SETTINGS);
	}

	@Override
	public void setMasterSyncAutomaticallyAsUser(boolean flag, int userId) {
		setMasterSyncAutomatically(flag);
	}

	@Override
	public synchronized boolean getMasterSyncAutomatically() {
		return masterAutomatic;
	}

	@Override
	public boolean getMasterSyncAutomaticallyAsUser(int userId) {
		return getMasterSyncAutomatically();
	}

	@Override
	public synchronized List<SyncInfo> getCurrentSyncs() {
		ArrayList<SyncInfo> syncs = new ArrayList<>();
		for (ActiveSync sync : active.values())
			syncs.add(new SyncInfo(sync.info));
		return syncs;
	}

	@Override
	public List<SyncInfo> getCurrentSyncsAsUser(int userId) {
		return getCurrentSyncs();
	}

	@Override
	public SyncAdapterType[] getSyncAdapterTypes() {
		return new SyncAdapterType[0];
	}

	@Override
	public SyncAdapterType[] getSyncAdapterTypesAsUser(int userId) {
		return getSyncAdapterTypes();
	}

	@Override
	public String[] getSyncAdapterPackagesForAuthorityAsUser(String authority, int userId) {
		return new String[0];
	}

	@Override
	public synchronized boolean isSyncActive(Account account, String authority, ComponentName component) {
		return active.containsKey(new Target(account, authority));
	}

	@Override
	public void onDbCorruption(String tag, String message, String stacktrace) {
		Log.e(tag, message);
		Log.e(tag, "at " + stacktrace);
	}
}
