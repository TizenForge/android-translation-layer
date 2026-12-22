package android.content.pm;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.atl.AtlTizenApps;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.LocusId;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.Process;
import android.os.UserHandle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** The launcher activities of this app and of the Tizen apps. No app publishes shortcuts, so a launcher gets no shortcut access. */
public class LauncherApps {
	public static final String ACTION_CONFIRM_PIN_SHORTCUT = "android.content.pm.action.CONFIRM_PIN_SHORTCUT";
	public static final String ACTION_CONFIRM_PIN_APPWIDGET = "android.content.pm.action.CONFIRM_PIN_APPWIDGET";
	public static final String EXTRA_PIN_ITEM_REQUEST = "android.content.pm.extra.PIN_ITEM_REQUEST";

	public static abstract class Callback {
		public abstract void onPackageRemoved(String packageName, UserHandle user);
		public abstract void onPackageAdded(String packageName, UserHandle user);
		public abstract void onPackageChanged(String packageName, UserHandle user);
		public abstract void onPackagesAvailable(String[] packageNames, UserHandle user, boolean replacing);
		public abstract void onPackagesUnavailable(String[] packageNames, UserHandle user, boolean replacing);
		public void onPackagesSuspended(String[] packageNames, UserHandle user) {}
		public void onPackagesSuspended(String[] packageNames, UserHandle user, @Nullable Bundle launcherExtras) {
			onPackagesSuspended(packageNames, user);
		}
		public void onPackagesUnsuspended(String[] packageNames, UserHandle user) {}
		public void onShortcutsChanged(@NonNull String packageName, @NonNull List<ShortcutInfo> shortcuts, @NonNull UserHandle user) {}
		public void onPackageLoadingProgressChanged(@NonNull String packageName, @NonNull UserHandle user, float progress) {}
	}

	public static class ShortcutQuery {
		public static final int FLAG_MATCH_DYNAMIC = 1 << 0;
		public static final int FLAG_GET_DYNAMIC = FLAG_MATCH_DYNAMIC;
		public static final int FLAG_MATCH_PINNED = 1 << 1;
		public static final int FLAG_GET_PINNED = FLAG_MATCH_PINNED;
		public static final int FLAG_GET_KEY_FIELDS_ONLY = 1 << 2;
		public static final int FLAG_MATCH_MANIFEST = 1 << 3;
		public static final int FLAG_GET_MANIFEST = FLAG_MATCH_MANIFEST;
		public static final int FLAG_MATCH_CACHED = 1 << 4;
		public static final int FLAG_MATCH_PINNED_BY_ANY_LAUNCHER = 1 << 10;

		public ShortcutQuery setChangedSince(long changedSince) { return this; }
		public ShortcutQuery setPackage(@Nullable String packageName) { return this; }
		public ShortcutQuery setShortcutIds(@Nullable List<String> shortcutIds) { return this; }
		public ShortcutQuery setLocusIds(@Nullable List<LocusId> locusIds) { return this; }
		public ShortcutQuery setActivity(@Nullable ComponentName activity) { return this; }
		public ShortcutQuery setQueryFlags(int queryFlags) { return this; }
	}

	/** No app can ask for a pin, because ShortcutManager.isRequestPinShortcutSupported gives false. */
	public static final class PinItemRequest implements Parcelable {
		public static final int REQUEST_TYPE_SHORTCUT = 1;
		public static final int REQUEST_TYPE_APPWIDGET = 2;

		private PinItemRequest() {}

		public int getRequestType() { return REQUEST_TYPE_SHORTCUT; }
		@Nullable
		public ShortcutInfo getShortcutInfo() { return null; }
		@Nullable
		public Bundle getExtras() { return null; }
		public boolean isValid() { return false; }
		public boolean accept() { return false; }
		public boolean accept(@Nullable Bundle options) { return false; }

		@Override
		public int describeContents() { return 0; }
		@Override
		public void writeToParcel(Parcel dest, int flags) {}

		public static final @NonNull Creator<PinItemRequest> CREATOR = new Creator<PinItemRequest>() {
			@Override
			public PinItemRequest createFromParcel(Parcel source) { return new PinItemRequest(); }
			@Override
			public PinItemRequest[] newArray(int size) { return new PinItemRequest[size]; }
		};
	}

	private static final class Registration implements AtlTizenApps.Listener {
		final Callback callback;
		final Handler handler;
		volatile boolean registered = true;

		Registration(Callback callback, Handler handler) {
			this.callback = callback;
			this.handler = handler;
		}

		@Override
		public void onPackageEvent(String action, String packageName) {
			handler.post(() -> {
				if (!registered)
					return;
				UserHandle user = Process.myUserHandle();
				if (Intent.ACTION_PACKAGE_ADDED.equals(action))
					callback.onPackageAdded(packageName, user);
				else if (Intent.ACTION_PACKAGE_REMOVED.equals(action))
					callback.onPackageRemoved(packageName, user);
				else
					callback.onPackageChanged(packageName, user);
			});
		}
	}

	private final Context context;
	private final PackageManager pm;
	private final ArrayList<Registration> registrations = new ArrayList<>();

	public LauncherApps(Context context) {
		this.context = context;
		this.pm = context.getPackageManager();
	}

	public List<UserHandle> getProfiles() {
		return Collections.singletonList(Process.myUserHandle());
	}

	public List<LauncherActivityInfo> getActivityList(String packageName, UserHandle user) {
		Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName);
		ArrayList<LauncherActivityInfo> activities = new ArrayList<>();
		for (ResolveInfo info : pm.queryIntentActivities(intent, 0))
			activities.add(launcherActivity(info.activityInfo, user));
		return activities;
	}

	public LauncherActivityInfo resolveActivity(Intent intent, UserHandle user) {
		ResolveInfo info = pm.resolveActivity(intent, 0);
		return info == null ? null : launcherActivity(info.activityInfo, user);
	}

	private LauncherActivityInfo launcherActivity(ActivityInfo info, UserHandle user) {
		return new LauncherActivityInfo(context, user, new LauncherActivityInfoInternal(info, new IncrementalStatesInfo(false, 1)));
	}

	public void startMainActivity(ComponentName component, UserHandle user, Rect sourceBounds, Bundle opts) {
		Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component);
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
		intent.setSourceBounds(sourceBounds);
		context.startActivity(intent, opts);
	}

	public boolean isPackageEnabled(String packageName, UserHandle user) {
		return getApplicationInfoOrNull(packageName, 0) != null;
	}

	public boolean isActivityEnabled(ComponentName component, UserHandle user) {
		return pm.resolveActivity(new Intent().setComponent(component), 0) != null;
	}

	public ApplicationInfo getApplicationInfo(@NonNull String packageName, int flags, @NonNull UserHandle user) throws PackageManager.NameNotFoundException {
		return pm.getApplicationInfo(packageName, flags);
	}

	private ApplicationInfo getApplicationInfoOrNull(String packageName, int flags) {
		try {
			return pm.getApplicationInfo(packageName, flags);
		} catch (PackageManager.NameNotFoundException e) {
			return null;
		}
	}

	@Nullable
	public Bundle getSuspendedPackageLauncherExtras(String packageName, UserHandle user) {
		return null;
	}

	public boolean shouldHideFromSuggestions(@NonNull String packageName, @NonNull UserHandle user) {
		return false;
	}

	public boolean hasShortcutHostPermission() {
		return false;
	}

	private static SecurityException noShortcutAccess() {
		return new SecurityException("Caller can't access shortcut information");
	}

	@Nullable
	public List<ShortcutInfo> getShortcuts(@NonNull ShortcutQuery query, @NonNull UserHandle user) {
		throw noShortcutAccess();
	}

	public void pinShortcuts(@NonNull String packageName, @NonNull List<String> shortcutIds, @NonNull UserHandle user) {
		throw noShortcutAccess();
	}

	@Nullable
	public Drawable getShortcutIconDrawable(@NonNull ShortcutInfo shortcut, int density) {
		throw noShortcutAccess();
	}

	public void startShortcut(@NonNull String packageName, @NonNull String shortcutId, @Nullable Rect sourceBounds, @Nullable Bundle startActivityOptions, @NonNull UserHandle user) {
		throw new ActivityNotFoundException("Shortcut could not be started");
	}

	public void startShortcut(@NonNull ShortcutInfo shortcut, @Nullable Rect sourceBounds, @Nullable Bundle startActivityOptions) {
		throw new ActivityNotFoundException("Shortcut could not be started");
	}

	@Nullable
	public PinItemRequest getPinItemRequest(Intent intent) {
		return intent.getParcelableExtra(EXTRA_PIN_ITEM_REQUEST);
	}

	public void registerCallback(Callback callback) {
		registerCallback(callback, null);
	}

	public void registerCallback(Callback callback, Handler handler) {
		Objects.requireNonNull(callback);
		synchronized (registrations) {
			for (Registration registration : registrations) {
				if (registration.callback == callback)
					return;
			}
			Registration registration = new Registration(callback, handler != null ? handler : new Handler(Looper.myLooper() != null ? Looper.myLooper() : Looper.getMainLooper()));
			registrations.add(registration);
			AtlTizenApps.addListener(registration);
		}
	}

	public void unregisterCallback(Callback callback) {
		synchronized (registrations) {
			for (int i = registrations.size() - 1; i >= 0; i--) {
				Registration registration = registrations.get(i);
				if (registration.callback == callback) {
					registration.registered = false;
					AtlTizenApps.removeListener(registration);
					registrations.remove(i);
				}
			}
		}
	}
}
