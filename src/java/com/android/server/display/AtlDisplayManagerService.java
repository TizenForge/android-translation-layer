package com.android.server.display;

import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Slog;
import android.util.SparseArray;
import android.view.Display;
import android.view.DisplayInfo;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

// DisplayManagerService, LocalDisplayAdapter and DisplayModeDirector for one built-in display; the backend is the display HAL.
public final class AtlDisplayManagerService {
	private static final String TAG = "DisplayManagerService";
	private static final float FLOAT_TOLERANCE = 0.01f;

	private static final int PRIORITY_APP_REQUEST_BASE_MODE_REFRESH_RATE = 4;
	private static final int PRIORITY_APP_REQUEST_SIZE = 5;
	private static final int MIN_PRIORITY = 0;
	private static final int MAX_PRIORITY = 9;
	private static final int INVALID_SIZE = -1;

	private static AtlDisplayManagerService sInstance;

	private final Object mSyncRoot = new Object();
	private final DisplayInfo mInfo = new DisplayInfo();
	private final float[] mSfModes;
	private final ArrayList<Record> mRecords = new ArrayList<Record>();
	private final SparseArray<Vote> mVotes = new SparseArray<Vote>();
	private Display.Mode mAppRequestedMode;
	private int mActiveSfMode;
	private Handler mHandler;

	private static final class Record {
		final Display.Mode mode;
		final int sfMode;

		Record(Display.Mode mode, int sfMode) {
			this.mode = mode;
			this.sfMode = sfMode;
		}
	}

	private static final class Vote {
		final int width;
		final int height;
		final float minRefreshRate;
		final float maxRefreshRate;
		final float baseModeRefreshRate;

		Vote(int width, int height, float minRefreshRate, float maxRefreshRate, float baseModeRefreshRate) {
			this.width = width;
			this.height = height;
			this.minRefreshRate = minRefreshRate;
			this.maxRefreshRate = maxRefreshRate;
			this.baseModeRefreshRate = baseModeRefreshRate;
		}

		static Vote forSize(int width, int height) {
			return new Vote(width, height, 0f, Float.POSITIVE_INFINITY, 0f);
		}

		static Vote forBaseModeRefreshRate(float baseModeRefreshRate) {
			return new Vote(INVALID_SIZE, INVALID_SIZE, 0f, Float.POSITIVE_INFINITY, baseModeRefreshRate);
		}
	}

	private static final class VoteSummary {
		float minRefreshRate;
		float maxRefreshRate;
		int width;
		int height;
		float baseModeRefreshRate;

		void reset() {
			minRefreshRate = 0f;
			maxRefreshRate = Float.POSITIVE_INFINITY;
			width = INVALID_SIZE;
			height = INVALID_SIZE;
			baseModeRefreshRate = 0f;
		}
	}

	public static AtlDisplayManagerService getInstance() {
		synchronized (AtlDisplayManagerService.class) {
			if (sInstance == null) {
				sInstance = new AtlDisplayManagerService();
			}
			return sInstance;
		}
	}

	private AtlDisplayManagerService() {
		mSfModes = nativeGetModes();
		mActiveSfMode = nativeGetActiveMode();
		int nextModeId = 1;
		for (int i = 0; i < sfModeCount(); i++) {
			List<Float> alternativeRefreshRates = new ArrayList<Float>();
			for (int j = 0; j < sfModeCount(); j++) {
				boolean isAlternative = j != i && sfWidth(j) == sfWidth(i)
				    && sfHeight(j) == sfHeight(i)
				    && sfRefreshRate(j) != sfRefreshRate(i)
				    && sfGroup(j) == sfGroup(i);
				if (isAlternative) {
					alternativeRefreshRates.add(sfRefreshRate(j));
				}
			}
			Collections.sort(alternativeRefreshRates);
			float[] alternativeRates = new float[alternativeRefreshRates.size()];
			for (int j = 0; j < alternativeRates.length; j++) {
				alternativeRates[j] = alternativeRefreshRates.get(j);
			}

			boolean existingMode = false;
			for (Record record : mRecords) {
				if (hasMatchingMode(record, i) && Arrays.equals(alternativeRates, record.mode.getAlternativeRefreshRates())) {
					existingMode = true;
					break;
				}
			}
			if (existingMode) {
				continue;
			}
			mRecords.add(new Record(new Display.Mode(nextModeId++, sfWidth(i), sfHeight(i), sfRefreshRate(i), alternativeRates), i));
		}

		Display.Mode[] modes = new Display.Mode[mRecords.size()];
		for (int i = 0; i < modes.length; i++) {
			modes[i] = mRecords.get(i).mode;
		}
		Display.Mode active = findRecordForSfMode(mActiveSfMode).mode;

		float[] hdr = nativeGetHdrCapabilities();
		int[] types = new int[hdr.length - 3];
		for (int i = 0; i < types.length; i++) {
			types[i] = (int)hdr[3 + i];
		}

		mInfo.displayId = Display.DEFAULT_DISPLAY;
		mInfo.name = "Built-in Screen";
		mInfo.uniqueId = "local:0";
		mInfo.type = Display.TYPE_INTERNAL;
		mInfo.flags = Display.FLAG_SECURE | Display.FLAG_SUPPORTS_PROTECTED_BUFFERS | Display.FLAG_TRUSTED;
		int[] size = nativeGetSize();
		mInfo.logicalWidth = mInfo.appWidth = size[0];
		mInfo.logicalHeight = mInfo.appHeight = size[1];
		mInfo.smallestNominalAppWidth = mInfo.smallestNominalAppHeight = Math.min(size[0], size[1]);
		mInfo.largestNominalAppWidth = mInfo.largestNominalAppHeight = Math.max(size[0], size[1]);
		mInfo.logicalDensityDpi = DisplayMetrics.DENSITY_DEVICE_STABLE;
		mInfo.physicalXDpi = mInfo.physicalYDpi = DisplayMetrics.DENSITY_DEVICE_STABLE;
		mInfo.supportedModes = modes;
		mInfo.modeId = active.getModeId();
		mInfo.defaultModeId = active.getModeId();
		mInfo.hdrCapabilities = new Display.HdrCapabilities(types, hdr[0], hdr[1], hdr[2]);
		mInfo.state = Display.STATE_ON;
		Slog.i(TAG, "display: " + mInfo);
	}

	private int sfModeCount() {
		return mSfModes.length / 4;
	}

	private int sfWidth(int i) {
		return (int)mSfModes[4 * i];
	}

	private int sfHeight(int i) {
		return (int)mSfModes[4 * i + 1];
	}

	private float sfRefreshRate(int i) {
		return mSfModes[4 * i + 2];
	}

	private int sfGroup(int i) {
		return (int)mSfModes[4 * i + 3];
	}

	private boolean hasMatchingMode(Record record, int sfMode) {
		return record.mode.matches(sfWidth(sfMode), sfHeight(sfMode), sfRefreshRate(sfMode));
	}

	private Record findRecordForSfMode(int sfMode) {
		for (Record record : mRecords) {
			if (hasMatchingMode(record, sfMode)) {
				return record;
			}
		}
		return null;
	}

	private Record findRecordById(int modeId) {
		for (Record record : mRecords) {
			if (record.mode.getModeId() == modeId) {
				return record;
			}
		}
		return null;
	}

	public DisplayInfo getDisplayInfo(int displayId) {
		synchronized (mSyncRoot) {
			return displayId == Display.DEFAULT_DISPLAY ? new DisplayInfo(mInfo) : null;
		}
	}

	public int[] getDisplayIds() {
		return new int[] {Display.DEFAULT_DISPLAY};
	}

	public int getRefreshRateSwitchingType() {
		return DisplayManager.SWITCHING_TYPE_WITHIN_GROUPS;
	}

	public static void setDisplayProperties(int displayId, boolean hasContent, float requestedRefreshRate, int requestedModeId) {
		getInstance().setDisplayPropertiesInternal(displayId, hasContent, requestedRefreshRate, requestedModeId);
	}

	private void setDisplayPropertiesInternal(int displayId, boolean hasContent, float requestedRefreshRate, int requestedModeId) {
		synchronized (mSyncRoot) {
			if (displayId != Display.DEFAULT_DISPLAY) {
				return;
			}
			if (requestedModeId == 0 && requestedRefreshRate != 0) {
				Display.Mode mode = mInfo.findDefaultModeByRefreshRate(requestedRefreshRate);
				if (mode != null) {
					requestedModeId = mode.getModeId();
				} else {
					Slog.e(TAG, "Couldn't find a mode for the requestedRefreshRate: " + requestedRefreshRate + " on Display: " + displayId);
				}
			}
			setAppRequestedModeLocked(requestedModeId);
		}
	}

	private void setAppRequestedModeLocked(int modeId) {
		Record record = findRecordById(modeId);
		final Display.Mode requestedMode = record != null ? record.mode : null;
		if (Objects.equals(requestedMode, mAppRequestedMode)) {
			return;
		}

		if (requestedMode != null) {
			mAppRequestedMode = requestedMode;
			mVotes.put(PRIORITY_APP_REQUEST_BASE_MODE_REFRESH_RATE, Vote.forBaseModeRefreshRate(requestedMode.getRefreshRate()));
			mVotes.put(PRIORITY_APP_REQUEST_SIZE, Vote.forSize(requestedMode.getPhysicalWidth(), requestedMode.getPhysicalHeight()));
		} else {
			mAppRequestedMode = null;
			mVotes.remove(PRIORITY_APP_REQUEST_BASE_MODE_REFRESH_RATE);
			mVotes.remove(PRIORITY_APP_REQUEST_SIZE);
		}
		applyDesiredDisplayModeSpecsLocked();
	}

	private void summarizeVotes(int lowestConsideredPriority, int highestConsideredPriority, VoteSummary summary) {
		summary.reset();
		for (int priority = highestConsideredPriority; priority >= lowestConsideredPriority; priority--) {
			Vote vote = mVotes.get(priority);
			if (vote == null) {
				continue;
			}
			summary.minRefreshRate = Math.max(summary.minRefreshRate, vote.minRefreshRate);
			summary.maxRefreshRate = Math.min(summary.maxRefreshRate, vote.maxRefreshRate);
			if (summary.height == INVALID_SIZE && summary.width == INVALID_SIZE
			    && vote.height > 0 && vote.width > 0) {
				summary.width = vote.width;
				summary.height = vote.height;
			}
			if (summary.baseModeRefreshRate == 0f && vote.baseModeRefreshRate > 0f) {
				summary.baseModeRefreshRate = vote.baseModeRefreshRate;
			}
		}
	}

	private ArrayList<Display.Mode> filterModes(Display.Mode[] supportedModes, VoteSummary summary) {
		ArrayList<Display.Mode> availableModes = new ArrayList<Display.Mode>();
		boolean missingBaseModeRefreshRate = summary.baseModeRefreshRate > 0f;
		for (Display.Mode mode : supportedModes) {
			if (mode.getPhysicalWidth() != summary.width
			    || mode.getPhysicalHeight() != summary.height) {
				continue;
			}
			final float refreshRate = mode.getRefreshRate();
			if (refreshRate < (summary.minRefreshRate - FLOAT_TOLERANCE)
			    || refreshRate > (summary.maxRefreshRate + FLOAT_TOLERANCE)) {
				continue;
			}
			availableModes.add(mode);
			if (mode.getRefreshRate() >= summary.baseModeRefreshRate - FLOAT_TOLERANCE
			    && mode.getRefreshRate() <= summary.baseModeRefreshRate + FLOAT_TOLERANCE) {
				missingBaseModeRefreshRate = false;
			}
		}
		if (missingBaseModeRefreshRate) {
			return new ArrayList<Display.Mode>();
		}

		return availableModes;
	}

	// DisplayModeDirector.getDesiredDisplayModeSpecs with SWITCHING_TYPE_WITHIN_GROUPS and only the app request votes.
	private void applyDesiredDisplayModeSpecsLocked() {
		Display.Mode[] modes = mInfo.supportedModes;
		Display.Mode defaultMode = mInfo.getDefaultMode();
		ArrayList<Display.Mode> availableModes = new ArrayList<Display.Mode>();
		availableModes.add(defaultMode);
		VoteSummary primarySummary = new VoteSummary();
		int lowestConsideredPriority = MIN_PRIORITY;
		int highestConsideredPriority = MAX_PRIORITY;
		while (lowestConsideredPriority <= highestConsideredPriority) {
			summarizeVotes(lowestConsideredPriority, highestConsideredPriority, primarySummary);
			if (primarySummary.height == INVALID_SIZE || primarySummary.width == INVALID_SIZE) {
				primarySummary.width = defaultMode.getPhysicalWidth();
				primarySummary.height = defaultMode.getPhysicalHeight();
			}
			availableModes = filterModes(modes, primarySummary);
			if (!availableModes.isEmpty()) {
				break;
			}
			lowestConsideredPriority++;
		}

		Display.Mode baseMode = null;
		for (Display.Mode availableMode : availableModes) {
			if (primarySummary.baseModeRefreshRate >= availableMode.getRefreshRate() - FLOAT_TOLERANCE
			    && primarySummary.baseModeRefreshRate <= availableMode.getRefreshRate() + FLOAT_TOLERANCE) {
				baseMode = availableMode;
			}
		}
		if (baseMode == null) {
			for (Display.Mode availableMode : availableModes) {
				if (availableMode.getModeId() == defaultMode.getModeId()) {
					baseMode = defaultMode;
					break;
				}
			}
		}
		if (baseMode == null && !availableModes.isEmpty()) {
			baseMode = availableModes.get(0);
		}
		float min = primarySummary.minRefreshRate;
		float max = primarySummary.maxRefreshRate;
		if (baseMode == null) {
			baseMode = defaultMode;
			min = max = defaultMode.getRefreshRate();
		}

		// SurfaceFlinger without layer votes takes the highest refresh rate of the primary range in the group of the base mode.
		int base = findRecordById(baseMode.getModeId()).sfMode;
		int chosen = base;
		for (int i = 0; i < sfModeCount(); i++) {
			if (sfGroup(i) == sfGroup(base) && sfWidth(i) == sfWidth(base) && sfHeight(i) == sfHeight(base)
			    && sfRefreshRate(i) >= min - FLOAT_TOLERANCE && sfRefreshRate(i) <= max + FLOAT_TOLERANCE
			    && sfRefreshRate(i) > sfRefreshRate(chosen)) {
				chosen = i;
			}
		}
		if (chosen == mActiveSfMode) {
			return;
		}
		mActiveSfMode = nativeSetActiveMode(chosen);
		Record active = findRecordForSfMode(mActiveSfMode);
		if (active == null || active.mode.getModeId() == mInfo.modeId) {
			return;
		}
		mInfo.modeId = active.mode.getModeId();
		DisplayManagerGlobal.invalidateLocalDisplayInfoCaches();
		if (mHandler == null) {
			mHandler = new Handler(Looper.getMainLooper());
		}
		mHandler.post(new Runnable() {
			@Override
			public void run() {
				DisplayManagerGlobal.getInstance().handleDisplayEvent(Display.DEFAULT_DISPLAY, DisplayManagerGlobal.EVENT_DISPLAY_CHANGED);
			}
		});
	}

	private static native int[] nativeGetSize();
	private static native float[] nativeGetModes();
	private static native int nativeGetActiveMode();
	private static native float[] nativeGetHdrCapabilities();
	private static native int nativeSetActiveMode(int sfMode);
}
