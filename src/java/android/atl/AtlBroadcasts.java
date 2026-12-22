package android.atl;

import android.app.ActivityThread;
import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageParser;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Slog;
import java.util.ArrayList;
import java.util.List;

/** Delivers the broadcasts of the process to the registered receivers and to the receivers of the manifest. */
public final class AtlBroadcasts {
	private static final String TAG = "AtlBroadcasts";

	private static final ArrayList<Target> registered = new ArrayList<>();
	private static final ArrayList<Intent> stickies = new ArrayList<>();

	private static final class Target {
		final BroadcastReceiver receiver; // null for a receiver of the manifest
		final String className;
		final IntentFilter filter;
		final int priority;
		final Handler handler;
		final Context context;

		Target(BroadcastReceiver receiver, String className, IntentFilter filter, int priority, Handler handler, Context context) {
			this.receiver = receiver;
			this.className = className;
			this.filter = filter;
			this.priority = priority;
			this.handler = handler != null ? handler : new Handler(Looper.getMainLooper());
			this.context = context;
		}

		void deliver(Intent intent, BroadcastReceiver.PendingResult result) {
			handler.post(() -> {
				BroadcastReceiver target = receiver;
				if (target == null) {
					try {
						target = AtlLoadedApp.getPrimaryApplication().loadClass(className).asSubclass(BroadcastReceiver.class).getDeclaredConstructor().newInstance();
					} catch (ReflectiveOperationException e) {
						Slog.e(TAG, "no receiver " + className, e);
					}
				} else if (filter != null) {
					synchronized (registered) {
						if (!registered.contains(this))
							target = null;
					}
				}
				if (target == null) {
					result.finish();
					return;
				}
				intent.setExtrasClassLoader(context.getClassLoader());
				result.setExtrasClassLoader(context.getClassLoader());
				target.setPendingResult(result);
				ActivityThread.sCurrentBroadcastIntent.set(intent);
				try {
					target.onReceive(context, intent);
				} finally {
					ActivityThread.sCurrentBroadcastIntent.set(null);
				}
				if (target.getPendingResult() != null)
					target.getPendingResult().finish();
			});
		}
	}

	/** An ordered broadcast. The next receiver gets it after the result of the one before. */
	private static final class Ordered extends Binder {
		private final Intent intent;
		private final List<Target> targets;
		private final Target last;
		private int next;

		Ordered(Intent intent, List<Target> targets, Target last) {
			this.intent = intent;
			this.targets = targets;
			this.last = last;
		}

		void send(int code, String data, Bundle extras, boolean abort) {
			Target target;
			synchronized (this) {
				if (abort)
					next = targets.size();
				if (next > targets.size())
					return;
				target = next < targets.size() ? targets.get(next) : last;
				next++;
			}
			if (target == null)
				return;
			int type = target == last ? BroadcastReceiver.PendingResult.TYPE_UNREGISTERED
			         : target.receiver == null ? BroadcastReceiver.PendingResult.TYPE_COMPONENT
			         : BroadcastReceiver.PendingResult.TYPE_REGISTERED;
			target.deliver(new Intent(intent), new BroadcastReceiver.PendingResult(code, data, extras, type, true, false, this, 0, intent.getFlags()));
		}
	}

	private AtlBroadcasts() {}

	public static Intent register(Context context, BroadcastReceiver receiver, IntentFilter filter, Handler handler, Intent systemSticky) {
		ArrayList<Intent> matches = new ArrayList<>();
		if (systemSticky != null)
			matches.add(systemSticky);
		synchronized (stickies) {
			for (Intent sticky : stickies) {
				if (filter.match(context.getContentResolver(), sticky, true, TAG) >= 0)
					matches.add(new Intent(sticky));
			}
		}
		if (receiver != null) {
			Target target = new Target(receiver, null, filter, filter.getPriority(), handler, context);
			synchronized (registered) {
				registered.add(target);
			}
			for (Intent sticky : matches)
				target.deliver(new Intent(sticky), new BroadcastReceiver.PendingResult(0, null, null, BroadcastReceiver.PendingResult.TYPE_REGISTERED, false, true, null, 0, sticky.getFlags()));
		}
		return matches.isEmpty() ? null : matches.get(0);
	}

	public static void unregister(BroadcastReceiver receiver) {
		synchronized (registered) {
			if (!registered.removeIf(target -> target.receiver == receiver))
				throw new IllegalArgumentException("Receiver not registered: " + receiver);
		}
	}

	public static void send(Intent intent) {
		send(intent, Activity.RESULT_OK);
	}

	public static void send(Intent intent, int code) {
		for (Target target : targets(intent)) {
			int type = target.receiver == null ? BroadcastReceiver.PendingResult.TYPE_COMPONENT : BroadcastReceiver.PendingResult.TYPE_REGISTERED;
			target.deliver(new Intent(intent), new BroadcastReceiver.PendingResult(code, null, null, type, false, false, null, 0, intent.getFlags()));
		}
	}

	public static void sendOrdered(Context context, Intent intent, BroadcastReceiver resultReceiver, Handler handler, int code, String data, Bundle extras) {
		Target last = resultReceiver != null ? new Target(resultReceiver, null, null, 0, handler, context) : null;
		new Ordered(new Intent(intent), targets(intent), last).send(code, data, extras, false);
	}

	public static void addSticky(Intent intent) {
		synchronized (stickies) {
			stickies.removeIf(sticky -> sticky.filterEquals(intent));
			stickies.add(new Intent(intent));
		}
	}

	public static void removeSticky(Intent intent) {
		synchronized (stickies) {
			stickies.removeIf(sticky -> sticky.filterEquals(intent));
		}
	}

	/** The activity manager gets this call when a receiver has finished. */
	public static void finish(IBinder token, int code, String data, Bundle extras, boolean abort) {
		if (token instanceof Ordered)
			((Ordered)token).send(code, data, extras, abort);
	}

	// The order is the priority. A registered receiver comes before a receiver of the manifest with the same priority.
	private static List<Target> targets(Intent intent) {
		ArrayList<Target> targets = new ArrayList<>();
		AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
		ComponentName component = intent.getComponent();
		if (component == null && intent.getPackage() != null && !intent.getPackage().equals(app.pkg.packageName))
			return targets;
		Application application = app.getApplication();
		ContentResolver resolver = application.getContentResolver();
		if (component == null) {
			synchronized (registered) {
				for (Target target : registered) {
					if (target.filter.match(resolver, intent, true, TAG) >= 0)
						targets.add(target);
				}
			}
		}
		if ((intent.getFlags() & Intent.FLAG_RECEIVER_REGISTERED_ONLY) == 0) {
			for (PackageParser.Activity receiver : app.pkg.receivers) {
				if (!receiver.isEnabled(0))
					continue;
				if (component != null) {
					if (component.getClassName().equals(receiver.className))
						targets.add(new Target(null, receiver.className, null, 0, null, application));
					continue;
				}
				if (receiver.intents == null)
					continue;
				for (PackageParser.IntentInfo filter : receiver.intents) {
					if (filter.match(resolver, intent, true, TAG) >= 0) {
						targets.add(new Target(null, receiver.className, null, filter.getPriority(), null, application));
						break;
					}
				}
			}
		}
		targets.sort((a, b) -> Integer.compare(b.priority, a.priority));
		return targets;
	}
}
