package android.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageParser;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Slog;
import com.android.server.notification.AtlNotificationManagerService;
import java.util.ArrayList;
import java.util.HashMap;

public final class ActiveServices {
	private static final String TAG = "ActiveServices";

	static final int FGS_IMMEDIATE_DISPLAY_MASK =
	    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
	    | ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
	    | ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
	    | ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;

	private static final boolean FLAG_FGS_NOTIFICATION_DEFERRAL_ENABLED = true;
	private static final boolean FLAG_FGS_NOTIFICATION_DEFERRAL_API_GATED = true;
	/** ACTIVITY_BG_START_GRACE_PERIOD_MS of Android: an app without an activity can start one for this time. */
	private static final long NEW_SERVICE_TIME = 10_000;
	private static final long FGS_NOTIFICATION_DEFERRAL_INTERVAL = 10_000;
	private static final long FGS_NOTIFICATION_DEFERRAL_EXCLUSION_TIME = 120_000;

	public enum ServiceNotificationPolicy {
		NOT_FOREGROUND_SERVICE,
		SHOW_IMMEDIATELY,
		UPDATE_ONLY
	}

	private static final ArrayList<Service> sServices = new ArrayList<>();
	private static final ArrayList<Service> sPendingFgsNotifications = new ArrayList<>();
	private static final HashMap<String, Long> sFgsDeferralEligible = new HashMap<>();
	private static boolean sFgsDeferralRateLimited = true;
	private static Handler sHandler;

	private ActiveServices() {}

	private static Handler handler() {
		if (sHandler == null) {
			sHandler = new Handler(Looper.getMainLooper());
		}
		return sHandler;
	}

	public static void serviceCreated(Service r) {
		r.createTime = SystemClock.uptimeMillis();
		synchronized (sServices) {
			sServices.add(r);
		}
	}

	/** The start activity of VLC finishes, and its new service then starts the player activity. */
	static boolean hasNewService(long lastActivityStart) {
		synchronized (sServices) {
			for (Service r : sServices) {
				if (r.createTime >= lastActivityStart && SystemClock.uptimeMillis() - r.createTime < NEW_SERVICE_TIME)
					return true;
			}
		}
		return false;
	}

	private static String packageName(Service r) {
		return r.getApplicationInfo().packageName;
	}

	private static ServiceInfo serviceInfo(Service r) {
		for (PackageParser.Service s : ContextImpl.appOf(r).pkg.services) {
			if (s.className.equals(r.getClass().getName())) {
				return s.info;
			}
		}
		return null;
	}

	static void setFgsDeferralRateLimited(boolean limited) {
		sFgsDeferralRateLimited = limited;
		if (!limited)
			sFgsDeferralEligible.clear();
	}

	static void setServiceForeground(Service r, int id, Notification notification, int flags, int foregroundServiceType) {
		if (id != 0) {
			if (notification == null) {
				throw new IllegalArgumentException("null notification");
			}
			ServiceInfo info = serviceInfo(r);
			int manifestType = info != null ? info.getForegroundServiceType() : ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE;
			if (foregroundServiceType == ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST) {
				foregroundServiceType = manifestType;
			}
			if ((foregroundServiceType & manifestType) != foregroundServiceType) {
				throw new IllegalArgumentException("foregroundServiceType "
				                                   + String.format("0x%08X", foregroundServiceType)
				                                   + " is not a subset of foregroundServiceType attribute "
				                                   + String.format("0x%08X", manifestType)
				                                   + " in service element of manifest file");
			}
			if (r.foregroundId != id) {
				cancelForegroundNotification(r);
				r.foregroundId = id;
			}
			notification.flags |= Notification.FLAG_FOREGROUND_SERVICE;
			r.foregroundNoti = notification;
			r.foregroundServiceType = foregroundServiceType;
			if (!r.isForeground) {
				r.isForeground = true;
			}
			postNotification(r);
		} else {
			if (r.isForeground) {
				if ((flags & Service.STOP_FOREGROUND_REMOVE) != 0) {
					cancelForegroundNotification(r);
					r.foregroundId = 0;
					r.foregroundNoti = null;
				} else if (r.getApplicationInfo().targetSdkVersion >= Build.VERSION_CODES.LOLLIPOP) {
					// A second post of a visible notification can arrive after a newer one of the app.
					if (!r.mFgsNotificationShown && !AtlNotificationManagerService.getInstance().has(packageName(r), null, r.foregroundId)) {
						postNotification(r);
					}
					dropFgsNotificationState(r);
					if ((flags & Service.STOP_FOREGROUND_DETACH) != 0) {
						r.foregroundId = 0;
						r.foregroundNoti = null;
					}
				}
				r.isForeground = false;
				r.mFgsNotificationWasDeferred = false;
			}
		}
	}

	public static ServiceNotificationPolicy applyForegroundServiceNotification(Notification notification, String tag, int id, String pkg) {
		if (tag != null) {
			return ServiceNotificationPolicy.NOT_FOREGROUND_SERVICE;
		}
		synchronized (sServices) {
			for (int i = 0; i < sServices.size(); i++) {
				final Service sr = sServices.get(i);
				if (!sr.isForeground || id != sr.foregroundId || !pkg.equals(packageName(sr))) {
					continue;
				}
				notification.flags |= Notification.FLAG_FOREGROUND_SERVICE;
				sr.foregroundNoti = notification;
				final boolean showNow = shouldShowFgsNotification(sr);
				if (showNow) {
					sr.mFgsNotificationDeferred = false;
					return ServiceNotificationPolicy.SHOW_IMMEDIATELY;
				}
				startFgsDeferralTimer(sr);
				return ServiceNotificationPolicy.UPDATE_ONLY;
			}
		}
		return ServiceNotificationPolicy.NOT_FOREGROUND_SERVICE;
	}

	private static boolean withinFgsDeferRateLimit(Service sr, final long now) {
		if (now < sr.fgDisplayTime) {
			return false;
		}
		Long eligible = sFgsDeferralEligible.get(packageName(sr));
		return now < (eligible != null ? eligible : 0L);
	}

	private static boolean shouldShowFgsNotification(Service r) {
		final long now = SystemClock.uptimeMillis();
		if (!FLAG_FGS_NOTIFICATION_DEFERRAL_ENABLED) {
			return true;
		}
		if (r.mFgsNotificationDeferred && now >= r.fgDisplayTime) {
			return true;
		}
		if (withinFgsDeferRateLimit(r, now)) {
			return true;
		}
		if (FLAG_FGS_NOTIFICATION_DEFERRAL_API_GATED) {
			final boolean isLegacyApp = (r.getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.S);
			if (isLegacyApp) {
				return true;
			}
		}
		if (r.mFgsNotificationShown) {
			return true;
		}
		if (!r.foregroundNoti.isForegroundDisplayForceDeferred()) {
			if (r.foregroundNoti.shouldShowForegroundImmediately()) {
				return true;
			}
			if ((r.foregroundServiceType & FGS_IMMEDIATE_DISPLAY_MASK) != 0) {
				return true;
			}
		}
		return false;
	}

	private static void startFgsDeferralTimer(Service r) {
		final long now = SystemClock.uptimeMillis();
		final String pkg = packageName(r);
		long when = now + FGS_NOTIFICATION_DEFERRAL_INTERVAL;
		for (int i = 0; i < sPendingFgsNotifications.size(); i++) {
			final Service pending = sPendingFgsNotifications.get(i);
			if (pending == r) {
				return;
			}
			if (pkg.equals(packageName(pending))) {
				when = Math.min(when, pending.fgDisplayTime);
			}
		}
		if (sFgsDeferralRateLimited) {
			final long nextEligible = when + FGS_NOTIFICATION_DEFERRAL_EXCLUSION_TIME;
			sFgsDeferralEligible.put(pkg, nextEligible);
		}
		r.fgDisplayTime = when;
		r.mFgsNotificationDeferred = true;
		r.mFgsNotificationWasDeferred = true;
		r.mFgsNotificationShown = false;
		sPendingFgsNotifications.add(r);
		final boolean isLegacyApp = (r.getApplicationInfo().targetSdkVersion < Build.VERSION_CODES.S);
		if (isLegacyApp) {
			Slog.i(TAG, "Deferring FGS notification in legacy app " + pkg + " : " + r.foregroundNoti);
		}
		handler().postAtTime(sPostDeferredFGSNotifications, when);
	}

	private static final Runnable sPostDeferredFGSNotifications = new Runnable() {
		@Override
		public void run() {
			final long now = SystemClock.uptimeMillis();
			for (int i = sPendingFgsNotifications.size() - 1; i >= 0; i--) {
				final Service r = sPendingFgsNotifications.get(i);
				if (r.fgDisplayTime <= now) {
					sPendingFgsNotifications.remove(i);
					if (r.isForeground) {
						postNotification(r);
						r.mFgsNotificationShown = true;
					}
				}
			}
		}
	};

	private static void cancelForegroundNotification(Service r) {
		if (r.foregroundNoti != null) {
			synchronized (sServices) {
				for (int i = sServices.size() - 1; i >= 0; i--) {
					Service other = sServices.get(i);
					if (other != r && other.isForeground && other.foregroundId == r.foregroundId && packageName(other).equals(packageName(r))) {
						return;
					}
				}
			}
			cancelNotification(r);
		}
	}

	private static void cancelNotification(Service r) {
		final String localPackageName = packageName(r);
		final int localForegroundId = r.foregroundId;
		handler().post(new Runnable() {
			@Override
			public void run() {
				try {
					AtlNotificationManagerService.getInstance().cancelFromSystem(localPackageName, null, localForegroundId);
				} catch (RuntimeException e) {
					Slog.w(TAG, "Error canceling notification for service", e);
				}
			}
		});
	}

	private static void stripForegroundServiceFlagFromNotification(Service r) {
		final int localForegroundId = r.foregroundId;
		final String localPackageName = packageName(r);
		handler().post(new Runnable() {
			@Override
			public void run() {
				AtlNotificationManagerService.getInstance().removeForegroundServiceFlag(localPackageName, localForegroundId);
			}
		});
	}

	public static void onForegroundServiceNotificationUpdate(boolean shown, Notification notification, final int id, final String pkg) {
		for (int i = sPendingFgsNotifications.size() - 1; i >= 0; i--) {
			final Service sr = sPendingFgsNotifications.get(i);
			if (id == sr.foregroundId && packageName(sr).equals(pkg)) {
				if (shown) {
					sr.mFgsNotificationShown = true;
					sr.mFgsNotificationDeferred = false;
					sPendingFgsNotifications.remove(i);
				}
			}
		}
		synchronized (sServices) {
			for (int i = 0; i < sServices.size(); i++) {
				final Service sr = sServices.get(i);
				if (sr.isForeground && id == sr.foregroundId && packageName(sr).equals(pkg)) {
					sr.foregroundNoti = notification;
				}
			}
		}
	}

	private static void dropFgsNotificationState(Service r) {
		if (r.foregroundNoti == null) {
			return;
		}
		boolean shared = false;
		synchronized (sServices) {
			for (int i = 0; i < sServices.size(); i++) {
				final Service sr = sServices.get(i);
				if (sr == r) {
					continue;
				}
				if (sr.isForeground && r.foregroundId == sr.foregroundId && packageName(r).equals(packageName(sr))) {
					shared = true;
					break;
				}
			}
		}
		if (!shared) {
			stripForegroundServiceFlagFromNotification(r);
		}
	}

	public static void bringDownService(Service r) {
		cancelForegroundNotification(r);
		r.isForeground = false;
		r.mFgsNotificationWasDeferred = false;
		dropFgsNotificationState(r);
		r.foregroundId = 0;
		r.foregroundNoti = null;
		sPendingFgsNotifications.remove(r);
		synchronized (sServices) {
			sServices.remove(r);
		}
	}

	private static void postNotification(final Service r) {
		if (r.isForeground && r.foregroundNoti != null) {
			final String localPackageName = packageName(r);
			final int localForegroundId = r.foregroundId;
			final Notification _foregroundNoti = r.foregroundNoti;
			handler().post(new Runnable() {
				@Override
				public void run() {
					final ApplicationInfo appInfo = r.getApplicationInfo();
					Notification localForegroundNoti = _foregroundNoti;
					try {
						if (localForegroundNoti.getSmallIcon() == null) {
							Slog.v(TAG, "Attempted to start a foreground service (" + r.getClass().getName()
							                + ") with a broken notification (no icon: " + localForegroundNoti + ")");
							CharSequence appName = appInfo.loadLabel(r.getPackageManager());
							if (appName == null) {
								appName = appInfo.packageName;
							}
							Context ctx = r.getApplicationContext();
							Notification.Builder notiBuilder = new Notification.Builder(ctx, localForegroundNoti.getChannelId());
							notiBuilder.setSmallIcon(appInfo.icon);
							notiBuilder.setFlag(Notification.FLAG_FOREGROUND_SERVICE, true);
							Intent runningIntent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
							runningIntent.setData(Uri.fromParts("package", appInfo.packageName, null));
							PendingIntent pi = PendingIntent.getActivity(ctx, 0, runningIntent,
							                                             PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
							notiBuilder.setColor(ctx.getColor(com.android.internal.R.color.system_notification_accent_color));
							notiBuilder.setContentTitle(ctx.getString(com.android.internal.R.string.app_running_notification_title, appName));
							notiBuilder.setContentText(ctx.getString(com.android.internal.R.string.app_running_notification_text, appName));
							notiBuilder.setContentIntent(pi);
							localForegroundNoti = notiBuilder.build();
						}
						if (localForegroundNoti.getSmallIcon() == null) {
							throw new RuntimeException("invalid service notification: " + r.foregroundNoti);
						}
						AtlNotificationManagerService.getInstance().enqueue(r, localPackageName, null, localForegroundId, localForegroundNoti);
						r.foregroundNoti = localForegroundNoti;
					} catch (final RuntimeException e) {
						Slog.w(TAG, "Error showing notification for service", e);
						throw new RuntimeException("Bad notification for startForeground", e);
					}
				}
			});
		}
	}
}
