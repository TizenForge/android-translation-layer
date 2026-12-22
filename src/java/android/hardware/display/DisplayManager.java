package android.hardware.display;

import android.os.Handler;
import android.util.Slog;
import android.util.SparseArray;
import android.view.Display;
import java.util.ArrayList;

public final class DisplayManager {
	private static final String TAG = "DisplayManager";

	public static final String DISPLAY_CATEGORY_PRESENTATION = "android.hardware.display.category.PRESENTATION";

	public static final int MATCH_CONTENT_FRAMERATE_UNKNOWN = -1;
	public static final int MATCH_CONTENT_FRAMERATE_NEVER = 0;
	public static final int MATCH_CONTENT_FRAMERATE_SEAMLESSS_ONLY = 1;
	public static final int MATCH_CONTENT_FRAMERATE_ALWAYS = 2;

	public static final int SWITCHING_TYPE_NONE = 0;
	public static final int SWITCHING_TYPE_WITHIN_GROUPS = 1;
	public static final int SWITCHING_TYPE_ACROSS_AND_WITHIN_GROUPS = 2;

	public static final long EVENT_FLAG_DISPLAY_ADDED = 1L << 0;
	public static final long EVENT_FLAG_DISPLAY_REMOVED = 1L << 1;
	public static final long EVENT_FLAG_DISPLAY_CHANGED = 1L << 2;
	public static final long EVENT_FLAG_DISPLAY_BRIGHTNESS = 1L << 3;

	public static final String ACTION_WIFI_DISPLAY_STATUS_CHANGED = "android.hardware.display.action.WIFI_DISPLAY_STATUS_CHANGED";
	public static final String EXTRA_WIFI_DISPLAY_STATUS = "android.hardware.display.extra.WIFI_DISPLAY_STATUS";

	private final DisplayManagerGlobal mGlobal = DisplayManagerGlobal.getInstance();
	private final Object mLock = new Object();
	private boolean mShouldAlwaysRespectAppRequestedMode;
	private final SparseArray<Display> mDisplays = new SparseArray<Display>();
	private final ArrayList<Display> mTempDisplays = new ArrayList<Display>();

	public interface DisplayListener {
		void onDisplayAdded(int displayId);

		void onDisplayRemoved(int displayId);

		void onDisplayChanged(int displayId);
	}

	public Display getDisplay(int displayId) {
		synchronized (mLock) {
			return getOrCreateDisplayLocked(displayId, false /*assumeValid*/);
		}
	}

	public Display[] getDisplays() {
		return getDisplays(null);
	}

	public Display[] getDisplays(String category) {
		final int[] displayIds = mGlobal.getDisplayIds();
		synchronized (mLock) {
			try {
				if (category == null) {
					addAllDisplaysLocked(mTempDisplays, displayIds);
				}
				return mTempDisplays.toArray(new Display[mTempDisplays.size()]);
			} finally {
				mTempDisplays.clear();
			}
		}
	}

	private void addAllDisplaysLocked(ArrayList<Display> displays, int[] displayIds) {
		for (int i = 0; i < displayIds.length; i++) {
			Display display = getOrCreateDisplayLocked(displayIds[i], true /*assumeValid*/);
			if (display != null) {
				displays.add(display);
			}
		}
	}

	private Display getOrCreateDisplayLocked(int displayId, boolean assumeValid) {
		Display display = mDisplays.get(displayId);
		if (display == null) {
			display = mGlobal.getRealDisplay(displayId);
			if (display != null) {
				mDisplays.put(displayId, display);
			}
		} else if (!assumeValid && !display.isValid()) {
			display = null;
		}
		return display;
	}

	public void registerDisplayListener(DisplayListener listener, Handler handler) {
		registerDisplayListener(listener, handler, EVENT_FLAG_DISPLAY_ADDED | EVENT_FLAG_DISPLAY_CHANGED | EVENT_FLAG_DISPLAY_REMOVED);
	}

	public void registerDisplayListener(DisplayListener listener, Handler handler, long eventsMask) {
		mGlobal.registerDisplayListener(listener, handler, eventsMask);
	}

	public void unregisterDisplayListener(DisplayListener listener) {
		mGlobal.unregisterDisplayListener(listener);
	}

	/** The TV cannot send its picture to another display. */
	public WifiDisplayStatus getWifiDisplayStatus() {
		return new WifiDisplayStatus();
	}

	public void startWifiDisplayScan() {
	}

	public void stopWifiDisplayScan() {
	}

	public void connectWifiDisplay(String deviceAddress) {
	}

	public void disconnectWifiDisplay() {
	}

	public void setRefreshRateSwitchingType(int newValue) {
	}

	public void setShouldAlwaysRespectAppRequestedMode(boolean enabled) {
		mShouldAlwaysRespectAppRequestedMode = enabled;
	}

	public boolean shouldAlwaysRespectAppRequestedMode() {
		return mShouldAlwaysRespectAppRequestedMode;
	}

	public int getMatchContentFrameRateUserPreference() {
		return toMatchContentFrameRateSetting(mGlobal.getRefreshRateSwitchingType());
	}

	private int toMatchContentFrameRateSetting(int switchingType) {
		switch (switchingType) {
			case SWITCHING_TYPE_NONE:
				return MATCH_CONTENT_FRAMERATE_NEVER;
			case SWITCHING_TYPE_WITHIN_GROUPS:
				return MATCH_CONTENT_FRAMERATE_SEAMLESSS_ONLY;
			case SWITCHING_TYPE_ACROSS_AND_WITHIN_GROUPS:
				return MATCH_CONTENT_FRAMERATE_ALWAYS;
			default:
				Slog.e(TAG, switchingType + " is not a valid value of switching type.");
				return MATCH_CONTENT_FRAMERATE_UNKNOWN;
		}
	}
}
