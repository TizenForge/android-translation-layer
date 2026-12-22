/*
 * Copyright (C) 2010 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app;

import android.atl.annotation.Export;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.os.Process;
import android.os.StrictMode;
import android.util.Log;
import java.util.LinkedList;

public class QueuedWork {
	private static final String LOG_TAG = QueuedWork.class.getSimpleName();

	private static final long DELAY = 100;

	private static final long MAX_WAIT_TIME_MILLIS = 512;

	private static final Object sLock = new Object();

	private static Object sProcessingWork = new Object();

	private static final LinkedList<Runnable> sFinishers = new LinkedList<>();

	private static Handler sHandler = null;

	private static LinkedList<Runnable> sWork = new LinkedList<>();

	private static boolean sCanDelay = true;

	private static volatile boolean sQuitting = false;

	private static Handler getHandler() {
		synchronized (sLock) {
			if (sHandler == null) {
				HandlerThread handlerThread = new HandlerThread("queued-work-looper",
				                                                Process.THREAD_PRIORITY_FOREGROUND);
				handlerThread.start();

				sHandler = new QueuedWorkHandler(handlerThread.getLooper());
			}
			return sHandler;
		}
	}

	public static void resetHandler() {
		synchronized (sLock) {
			if (sHandler == null) {
				return;
			}
			sHandler.getLooper().quitSafely();
			sHandler = null;
		}
	}

	private static void handlerRemoveMessages(int what) {
		synchronized (sLock) {
			if (sHandler == null) {
				return;
			}
			getHandler().removeMessages(what);
		}
	}

	public static void addFinisher(Runnable finisher) {
		synchronized (sLock) {
			sFinishers.add(finisher);
		}
	}

	public static void removeFinisher(Runnable finisher) {
		synchronized (sLock) {
			sFinishers.remove(finisher);
		}
	}

	@Export
	public static void startQuit() {
		sQuitting = true;
	}

	static boolean isQuitting() {
		return sQuitting;
	}

	@Export
	public static void waitToFinish() {
		long startTime = System.currentTimeMillis();

		synchronized (sLock) {
			handlerRemoveMessages(QueuedWorkHandler.MSG_RUN);

			sCanDelay = false;
		}

		StrictMode.ThreadPolicy oldPolicy = StrictMode.allowThreadDiskWrites();
		try {
			processPendingWork();
		} finally {
			StrictMode.setThreadPolicy(oldPolicy);
		}

		try {
			while (true) {
				Runnable finisher;

				synchronized (sLock) {
					finisher = sFinishers.poll();
				}

				if (finisher == null) {
					break;
				}

				finisher.run();
			}
		} finally {
			sCanDelay = true;
		}

		long waitTime = System.currentTimeMillis() - startTime;
		if (waitTime > MAX_WAIT_TIME_MILLIS) {
			Log.w(LOG_TAG, "waited: " + waitTime + " ms");
		}
	}

	public static void queue(Runnable work, boolean shouldDelay) {
		Handler handler = getHandler();

		synchronized (sLock) {
			sWork.add(work);

			if (shouldDelay && sCanDelay) {
				handler.sendEmptyMessageDelayed(QueuedWorkHandler.MSG_RUN, DELAY);
			} else {
				handler.sendEmptyMessage(QueuedWorkHandler.MSG_RUN);
			}
		}
	}

	public static boolean hasPendingWork() {
		synchronized (sLock) {
			return !sWork.isEmpty();
		}
	}

	private static void processPendingWork() {
		synchronized (sProcessingWork) {
			LinkedList<Runnable> work;

			synchronized (sLock) {
				work = sWork;
				sWork = new LinkedList<>();

				handlerRemoveMessages(QueuedWorkHandler.MSG_RUN);
			}

			for (Runnable w : work) {
				w.run();
			}
		}
	}

	private static class QueuedWorkHandler extends Handler {
		static final int MSG_RUN = 1;

		QueuedWorkHandler(Looper looper) {
			super(looper);
		}

		public void handleMessage(Message msg) {
			if (msg.what == MSG_RUN) {
				processPendingWork();
			}
		}
	}
}
