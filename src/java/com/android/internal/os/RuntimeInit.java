package com.android.internal.os;

import android.app.ActivityThread;
import android.content.type.DefaultMimeMapFactory;
import android.os.IBinder;
import android.os.Process;
import android.util.Slog;
import libcore.content.type.MimeMap;

public class RuntimeInit {
	static final String TAG = "AndroidRuntime";

	private static volatile boolean mCrashing = false;
	private static volatile boolean instrumented;

	public static IBinder getApplicationObject() {
		return null;
	}

	private static class LoggingHandler implements Thread.UncaughtExceptionHandler {
		public volatile boolean mTriggered = false;

		@Override
		public void uncaughtException(Thread t, Throwable e) {
			mTriggered = true;
			if (mCrashing)
				return;
			String processName = null;
			try {
				processName = ActivityThread.currentProcessName();
			} catch (Throwable ignored) {
			}
			logUncaught(t.getName(), processName, Process.myPid(), e);
		}
	}

	public static void logUncaught(String threadName, String processName, int pid, Throwable e) {
		StringBuilder message = new StringBuilder();
		message.append("FATAL EXCEPTION: ").append(threadName).append("\n");
		if (processName != null)
			message.append("Process: ").append(processName).append(", ");
		message.append("PID: ").append(pid);
		Slog.e(TAG, message.toString(), e);
	}

	private static class KillApplicationHandler implements Thread.UncaughtExceptionHandler {
		private final LoggingHandler mLoggingHandler;

		public KillApplicationHandler(LoggingHandler loggingHandler) {
			mLoggingHandler = loggingHandler;
		}

		@Override
		public void uncaughtException(Thread t, Throwable e) {
			try {
				ensureLogging(t, e);
				if (mCrashing)
					return;
				mCrashing = true;
				if (instrumented)
					reportToInstrumentation(e);
			} finally {
				System.out.flush();
				Process.killProcess(Process.myPid());
				System.exit(10);
			}
		}

		private void ensureLogging(Thread t, Throwable e) {
			if (!mLoggingHandler.mTriggered) {
				try {
					mLoggingHandler.uncaughtException(t, e);
				} catch (Throwable loggingThrowable) {
				}
			}
		}
	}

	public static void setInstrumented() {
		instrumented = true;
	}

	private static void reportToInstrumentation(Throwable e) {
		System.out.print("INSTRUMENTATION_RESULT: shortMsg=");
		e.printStackTrace(System.out);
		System.out.println("INSTRUMENTATION_CODE: 0");
		System.exit(1);
	}

	public static final void commonInit() {
		LoggingHandler loggingHandler = new LoggingHandler();
		Thread.setUncaughtExceptionPreHandler(loggingHandler);
		Thread.setDefaultUncaughtExceptionHandler(new KillApplicationHandler(loggingHandler));
		MimeMap.setDefaultSupplier(DefaultMimeMapFactory::create);
		initializeCyclicClasses();
	}

	/**
	 * Each of these classes and one of its subclasses or helpers need each other during their initialization. Two threads
	 * that start with different ones wait for each other forever. The zygote of Android initializes them before the app.
	 */
	private static void initializeCyclicClasses() {
		String[] names = {"android.net.Uri", "android.icu.number.Notation", "android.os.StrictMode", "android.graphics.ColorSpace",
			"android.net.MacAddress", "javax.microedition.khronos.egl.EGLContext", "java.util.TimeZone", "sun.util.calendar.CalendarSystem"};
		try {
			for (String name : names)
				Class.forName(name);
		} catch (ClassNotFoundException e) {
			throw new AssertionError(e);
		}
	}

	/** The end of the process interrupts the app threads, so their exceptions are not crashes. The backend calls this. */
	private static void startExit() {
		Thread.setUncaughtExceptionPreHandler(null);
		Thread.setDefaultUncaughtExceptionHandler((t, e) -> Slog.w(TAG, "exit: thread " + t.getName() + " ended with " + e));
	}

	// Log.wtf does not end the process on a user build.
	public static void wtf(String tag, Throwable t, boolean system) {
		Slog.e(TAG, "WTF in " + tag, t);
	}
}
