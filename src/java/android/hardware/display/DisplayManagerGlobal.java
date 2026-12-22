package android.hardware.display;

import android.content.res.Resources;
import com.android.server.display.AtlDisplayManagerService;
import android.view.DisplayAdjustments;
import android.graphics.ColorSpace;
import android.hardware.display.DisplayManager.DisplayListener;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.util.SparseArray;
import android.view.Display;
import android.view.DisplayInfo;
import java.util.ArrayList;

public final class DisplayManagerGlobal {
	public static final int EVENT_DISPLAY_ADDED = 1;
	public static final int EVENT_DISPLAY_CHANGED = 2;
	public static final int EVENT_DISPLAY_REMOVED = 3;
	public static final int EVENT_DISPLAY_BRIGHTNESS_CHANGED = 4;

	private static DisplayManagerGlobal sInstance;

	private final Object mLock = new Object();
	private final AtlDisplayManagerService mDm;
	private final ArrayList<DisplayListenerDelegate> mDisplayListeners = new ArrayList<>();
	private final SparseArray<DisplayInfo> mDisplayCache = new SparseArray<>();
	private static volatile int sDisplayInfoNonce;
	private int mDisplayCacheNonce;

	private DisplayManagerGlobal(AtlDisplayManagerService dm) {
		mDm = dm;
	}

	public static DisplayManagerGlobal getInstance() {
		synchronized (DisplayManagerGlobal.class) {
			if (sInstance == null) {
				sInstance = new DisplayManagerGlobal(AtlDisplayManagerService.getInstance());
			}
			return sInstance;
		}
	}

	public DisplayInfo getDisplayInfo(int displayId) {
		synchronized (mLock) {
			if (mDisplayCacheNonce != sDisplayInfoNonce) {
				mDisplayCacheNonce = sDisplayInfoNonce;
				mDisplayCache.clear();
			}
			DisplayInfo info = mDisplayCache.get(displayId);
			if (info == null) {
				info = mDm.getDisplayInfo(displayId);
				if (info != null) {
					mDisplayCache.put(displayId, info);
				}
			}
			return info;
		}
	}

	public int[] getDisplayIds() {
		synchronized (mLock) {
			return mDm.getDisplayIds();
		}
	}

	public Display getRealDisplay(int displayId) {
		DisplayInfo displayInfo = getDisplayInfo(displayId);
		if (displayInfo == null) {
			return null;
		}
		return new Display(this, displayId, displayInfo, DisplayAdjustments.DEFAULT_DISPLAY_ADJUSTMENTS);
	}

	public void registerDisplayListener(DisplayListener listener, Handler handler, long eventsMask) {
		if (listener == null) {
			throw new IllegalArgumentException("listener must not be null");
		}

		if (eventsMask == 0) {
			throw new IllegalArgumentException("The set of events to listen to must not be empty.");
		}

		synchronized (mLock) {
			int index = findDisplayListenerLocked(listener);
			if (index < 0) {
				Looper looper = getLooperForHandler(handler);
				mDisplayListeners.add(new DisplayListenerDelegate(listener, looper, eventsMask));
			} else {
				mDisplayListeners.get(index).setEventsMask(eventsMask);
			}
		}
	}

	public void unregisterDisplayListener(DisplayListener listener) {
		if (listener == null) {
			throw new IllegalArgumentException("listener must not be null");
		}

		synchronized (mLock) {
			int index = findDisplayListenerLocked(listener);
			if (index >= 0) {
				DisplayListenerDelegate d = mDisplayListeners.get(index);
				d.clearEvents();
				mDisplayListeners.remove(index);
			}
		}
	}

	private static Looper getLooperForHandler(Handler handler) {
		Looper looper = handler != null ? handler.getLooper() : Looper.myLooper();
		if (looper == null) {
			looper = Looper.getMainLooper();
		}
		if (looper == null) {
			throw new RuntimeException("Could not get Looper for the UI thread.");
		}
		return looper;
	}

	private int findDisplayListenerLocked(DisplayListener listener) {
		final int numListeners = mDisplayListeners.size();
		for (int i = 0; i < numListeners; i++) {
			if (mDisplayListeners.get(i).mListener == listener) {
				return i;
			}
		}
		return -1;
	}

	public void handleDisplayEvent(int displayId, int event) {
		synchronized (mLock) {
			final int numListeners = mDisplayListeners.size();
			DisplayInfo info = getDisplayInfo(displayId);
			for (int i = 0; i < numListeners; i++) {
				mDisplayListeners.get(i).sendDisplayEvent(displayId, event, info);
			}
		}
	}

	// The PropertyInvalidatedCache of the display info, which the display service invalidates before it sends the event.
	public static void invalidateLocalDisplayInfoCaches() {
		sDisplayInfoNonce++;
	}

	public int getRefreshRateSwitchingType() {
		return mDm.getRefreshRateSwitchingType();
	}

	private static final class DisplayListenerDelegate extends Handler {
		public final DisplayListener mListener;
		public long mEventsMask;

		private final DisplayInfo mDisplayInfo = new DisplayInfo();

		DisplayListenerDelegate(DisplayListener listener, Looper looper, long eventsMask) {
			super(looper, null, true /*async*/);
			mListener = listener;
			mEventsMask = eventsMask;
		}

		public void sendDisplayEvent(int displayId, int event, DisplayInfo info) {
			Message msg = obtainMessage(event, displayId, 0, info);
			sendMessage(msg);
		}

		public void clearEvents() {
			removeCallbacksAndMessages(null);
		}

		public synchronized void setEventsMask(long newEventsMask) {
			mEventsMask = newEventsMask;
		}

		@Override
		public synchronized void handleMessage(Message msg) {
			switch (msg.what) {
				case EVENT_DISPLAY_ADDED:
					if ((mEventsMask & DisplayManager.EVENT_FLAG_DISPLAY_ADDED) != 0) {
						mListener.onDisplayAdded(msg.arg1);
					}
					break;
				case EVENT_DISPLAY_CHANGED:
					if ((mEventsMask & DisplayManager.EVENT_FLAG_DISPLAY_CHANGED) != 0) {
						DisplayInfo newInfo = (DisplayInfo)msg.obj;
						if (newInfo != null && !newInfo.equals(mDisplayInfo)) {
							mDisplayInfo.copyFrom(newInfo);
							mListener.onDisplayChanged(msg.arg1);
						}
					}
					break;
				case EVENT_DISPLAY_BRIGHTNESS_CHANGED:
					if ((mEventsMask & DisplayManager.EVENT_FLAG_DISPLAY_BRIGHTNESS) != 0) {
						mListener.onDisplayChanged(msg.arg1);
					}
					break;
				case EVENT_DISPLAY_REMOVED:
					if ((mEventsMask & DisplayManager.EVENT_FLAG_DISPLAY_REMOVED) != 0) {
						mListener.onDisplayRemoved(msg.arg1);
					}
					break;
			}
		}
	}

	public Display getCompatibleDisplay(int displayId, DisplayAdjustments daj) {
		DisplayInfo displayInfo = getDisplayInfo(displayId);
		return displayInfo == null ? null : new Display(this, displayId, displayInfo, daj);
	}

	public Display getCompatibleDisplay(int displayId, Resources resources) {
		DisplayInfo displayInfo = getDisplayInfo(displayId);
		return displayInfo == null ? null : new Display(this, displayId, displayInfo, resources);
	}

	public BrightnessInfo getBrightnessInfo(int displayId) {
		return null;
	}

	public void requestColorMode(int displayId, int colorMode) {}

	public ColorSpace getPreferredWideGamutColorSpace() {
		return ColorSpace.get(ColorSpace.Named.SRGB);
	}

	public boolean isUidPresentOnDisplay(int uid, int displayId) {
		return uid == android.os.Process.myUid();
	}
}
