package com.android.server.alarm;

import android.app.AlarmManager;
import android.app.IAlarmCompleteListener;
import android.app.IAlarmListener;
import android.app.IAlarmManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.WorkSource;
import android.util.Slog;
import java.util.ArrayList;

// The alarms of the app. They end with the process, and they do not wake the TV.
public final class AtlAlarmManagerService extends IAlarmManager.Default {
	private static final String TAG = "AlarmManager";
	// The alarms of all instances, because the clock watcher has no reference to the service.
	private static final ArrayList<Alarm> alarms = new ArrayList<>();
	private static final Handler handler = new Handler(Looper.getMainLooper());

	private static final IAlarmCompleteListener COMPLETE = new IAlarmCompleteListener.Stub() {
		@Override
		public void alarmComplete(IBinder who) {}
	};

	private static final class Alarm implements Runnable {
		final boolean wallClock;
		final long interval;
		final PendingIntent operation;
		final IAlarmListener listener;
		final AlarmManager.AlarmClockInfo clock;
		long trigger;

		Alarm(int type, long trigger, long interval, PendingIntent operation, IAlarmListener listener, AlarmManager.AlarmClockInfo clock) {
			wallClock = type == AlarmManager.RTC || type == AlarmManager.RTC_WAKEUP;
			this.trigger = trigger;
			this.interval = interval;
			this.operation = operation;
			this.listener = listener;
			this.clock = clock;
		}

		boolean matches(PendingIntent operation, IAlarmListener listener) {
			return operation != null ? operation.equals(this.operation) : this.listener != null && listener.asBinder() == this.listener.asBinder();
		}

		long delay() {
			return trigger - (wallClock ? System.currentTimeMillis() : SystemClock.elapsedRealtime());
		}

		void schedule() {
			handler.removeCallbacks(this);
			handler.postDelayed(this, Math.max(0, delay()));
		}

		@Override
		public void run() {
			int count = 1;
			synchronized (alarms) {
				if (!alarms.contains(this))
					return;
				long delay = delay();
				if (delay > 0) {
					schedule();
					return;
				}
				if (interval > 0) {
					count += (int)(-delay / interval);
					trigger += count * interval;
					schedule();
				} else {
					alarms.remove(this);
				}
			}
			deliver(count);
		}

		private void deliver(int count) {
			try {
				if (operation != null)
					operation.send(null, 0, new Intent().putExtra(Intent.EXTRA_ALARM_COUNT, count));
				else
					listener.doAlarm(COMPLETE);
			} catch (PendingIntent.CanceledException e) {
				removeMatching(operation, null);
			} catch (RemoteException e) {
				Slog.w(TAG, "cannot deliver an alarm", e);
			}
		}
	}

	private final Binder binder = new Binder();

	public AtlAlarmManagerService() {
		binder.attachInterface(this, IAlarmManager.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	// A handler does not count the time that the TV sleeps, and a wall clock alarm moves with the clock.
	public static void onClockChanged() {
		synchronized (alarms) {
			for (Alarm alarm : alarms)
				alarm.schedule();
		}
	}

	private static void removeMatching(PendingIntent operation, IAlarmListener listener) {
		synchronized (alarms) {
			for (int i = alarms.size() - 1; i >= 0; i--) {
				if (alarms.get(i).matches(operation, listener))
					handler.removeCallbacks(alarms.remove(i));
			}
		}
	}

	@Override
	public void set(String callingPackage, int type, long triggerAtTime, long windowLength, long interval, int flags, PendingIntent operation, IAlarmListener listener, String listenerTag, WorkSource workSource, AlarmManager.AlarmClockInfo alarmClock) {
		if ((operation == null) == (listener == null)) {
			Slog.w(TAG, "an alarm needs an operation or a listener");
			return;
		}
		if (type < AlarmManager.RTC_WAKEUP || type > AlarmManager.ELAPSED_REALTIME)
			throw new IllegalArgumentException("Invalid alarm type " + type);
		Alarm alarm = new Alarm(type, triggerAtTime, interval, operation, listener, alarmClock);
		synchronized (alarms) {
			removeMatching(operation, listener);
			alarms.add(alarm);
			alarm.schedule();
		}
	}

	@Override
	public void remove(PendingIntent operation, IAlarmListener listener) {
		if (operation != null || listener != null)
			removeMatching(operation, listener);
	}

	@Override
	public AlarmManager.AlarmClockInfo getNextAlarmClock(int userId) {
		AlarmManager.AlarmClockInfo next = null;
		synchronized (alarms) {
			for (Alarm alarm : alarms) {
				if (alarm.clock != null && (next == null || alarm.clock.getTriggerTime() < next.getTriggerTime()))
					next = alarm.clock;
			}
		}
		return next;
	}

	@Override
	public long currentNetworkTimeMillis() {
		return System.currentTimeMillis();
	}

	@Override
	public boolean canScheduleExactAlarms(String packageName) {
		return true;
	}

	@Override
	public boolean hasScheduleExactAlarm(String packageName, int userId) {
		return true;
	}
}
