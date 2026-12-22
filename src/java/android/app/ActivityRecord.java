package android.app;

import android.view.WindowManager;
import android.view.Window;
import android.os.IBinder;
import android.os.Binder;
import android.atl.AtlLoadedApp;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.HashMap;

final class ActivityRecord {
	enum State {
		INITIALIZING,
		STARTED,
		RESUMED,
		PAUSING,
		PAUSED,
		STOPPING,
		STOPPED,
		FINISHING,
		DESTROYING,
		DESTROYED
	}

	static final int LAUNCH_SOURCE_TYPE_SYSTEM = 1;
	static final int LAUNCH_SOURCE_TYPE_HOME = 2;
	static final int LAUNCH_SOURCE_TYPE_APPLICATION = 4;

	static final int FINISH_RESULT_CANCELLED = 0;
	static final int FINISH_RESULT_REQUESTED = 1;
	static final int FINISH_RESULT_REMOVED = 2;

	static final class Result {
		final ActivityRecord from;
		final String resultWho;
		final int requestCode;
		final int resultCode;
		final Intent data;

		Result(ActivityRecord from, String resultWho, int requestCode, int resultCode, Intent data) {
			this.from = from;
			this.resultWho = resultWho;
			this.requestCode = requestCode;
			this.resultCode = resultCode;
			this.data = data;
		}
	}

	final ActivityInfo info;
	final ComponentName mActivityComponent;
	final String className;
	final int launchMode;
	final String taskAffinity;
	final String launchedFromPackage;
	final int mLaunchSourceType;
	Intent intent;
	Task task;
	boolean inHistory;
	ActivityRecord resultTo;
	String resultWho;
	int requestCode;
	ArrayList<Result> results;
	ArrayList<Intent> newIntents;
	boolean finishing;
	State mState = State.INITIALIZING;
	boolean mVisibleRequested;
	boolean visibleIgnoringKeyguard;
	boolean nowVisible;
	boolean stopped;
	boolean delayedResume;
	boolean idle;
	boolean hasBeenLaunched;
	boolean attached;
	private Boolean translucent;
	ActivityOptions mPendingOptions;
	ActivityOptions returningOptions;
	private static final HashMap<Integer, Boolean> TRANSLUCENT_THEMES = new HashMap<>();

	final IBinder appToken = new Binder();
	Activity activity;
	boolean mPreserveWindow;
	Window mPendingRemoveWindow;
	WindowManager mPendingRemoveWindowManager;
	Window window;
	boolean hideForNow;
	boolean resumedBefore;
	int lifecycleState = ClientTransaction.PRE_ON_CREATE;
	boolean clientPaused;
	boolean clientStopped;
	boolean pendingPostCreate;
	ArrayList<Result> pendingResults;
	ArrayList<Intent> pendingIntents;
	Bundle state;

	ActivityRecord(ActivityInfo info, ComponentName component, String className, Intent intent, String launchedFromPackage, int sourceType, ActivityOptions options) {
		this.info = info;
		this.mActivityComponent = component;
		this.className = className;
		this.intent = intent;
		this.launchMode = info.launchMode;
		this.taskAffinity = info.taskAffinity;
		this.launchedFromPackage = launchedFromPackage;
		this.mLaunchSourceType = sourceType;
		if (options != null)
			setOptions(options);
	}

	Task getTask() {
		return task;
	}

	Task getRootTask() {
		return task;
	}

	boolean isState(State a) {
		return mState == a;
	}

	boolean isState(State a, State b) {
		return mState == a || mState == b;
	}

	boolean isState(State a, State b, State c) {
		return mState == a || mState == b || mState == c;
	}

	State getState() {
		return mState;
	}

	void setState(State state) {
		if (mState == state)
			return;
		mState = state;
		if (task != null && state == State.RESUMED)
			task.mResumedActivity = this;
		else if (task != null && task.mResumedActivity == this)
			task.mResumedActivity = null;
		if (task != null && state == State.PAUSING)
			task.mPausingActivity = this;
		if (state == State.RESUMED)
			ActivityTaskSupervisor.updateTopResumedActivityIfNeeded();
	}

	boolean attachedToProcess() {
		return attached;
	}

	boolean isInHistory() {
		return inHistory;
	}

	boolean isInRootTaskLocked() {
		return task != null && task.mChildren.contains(this);
	}

	boolean canBeTopRunning() {
		return !finishing;
	}

	boolean isFocusable() {
		return true;
	}

	boolean isRootOfTask() {
		return task != null && task.getRootActivity(true) == this;
	}

	boolean isNoHistory() {
		return (intent.getFlags() & Intent.FLAG_ACTIVITY_NO_HISTORY) != 0 || (info.flags & ActivityInfo.FLAG_NO_HISTORY) != 0;
	}

	boolean isLaunchSourceType(int type) {
		return mLaunchSourceType == type;
	}

	boolean occludesParent() {
		return occludesParent(false);
	}

	boolean occludesParent(boolean includingFinishing) {
		if (!includingFinishing && finishing)
			return false;
		return !isTranslucent();
	}

	// As ActivityRecord.mOccludesParent, from the window attributes of the manifest theme.
	private boolean isTranslucent() {
		if (translucent == null) {
			int theme = info.getThemeResource();
			translucent = TRANSLUCENT_THEMES.get(theme);
			if (translucent == null) {
				AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
				Resources.Theme t = app.createDefaultResources().newTheme();
				t.applyStyle(Resources.selectDefaultTheme(theme, app.effective_sdk_compat), true);
				TypedArray a = t.obtainStyledAttributes(new int[] {android.R.attr.windowIsFloating, android.R.attr.windowIsTranslucent, android.R.attr.windowShowWallpaper, com.android.internal.R.attr.windowSwipeToDismiss});
				boolean isTranslucentOrFloating = a.getBoolean(0, false) || a.getBoolean(1, false) || (!a.hasValue(1) && a.getBoolean(3, false));
				translucent = isTranslucentOrFloating && !a.getBoolean(2, false);
				a.recycle();
				TRANSLUCENT_THEMES.put(theme, translucent);
			}
		}
		return translucent;
	}

	boolean setOccludesParent(boolean occludesParent) {
		boolean changed = isTranslucent() == occludesParent;
		translucent = !occludesParent;
		if (changed && task != null && !occludesParent)
			getRootTask().convertActivityToTranslucent(this);
		if (changed || !occludesParent)
			ActivityTaskSupervisor.ensureActivitiesVisible(null);
		return changed;
	}

	void updateOptionsLocked(ActivityOptions options) {
		if (options != null)
			setOptions(options);
	}

	private void setOptions(ActivityOptions options) {
		mPendingOptions = options;
	}

	ActivityOptions takeOptions() {
		ActivityOptions opts = mPendingOptions;
		mPendingOptions = null;
		return opts;
	}

	void setVisibility(boolean visible) {
		boolean wasVisibleRequested = mVisibleRequested;
		mVisibleRequested = visible;
		if (visible) {
			ActivityTaskSupervisor.mClosingApps.remove(this);
		} else {
			nowVisible = false;
			if (wasVisibleRequested && ActivityTaskSupervisor.isTransitionSet())
				ActivityTaskSupervisor.addClosingApp(this);
		}
	}

	void makeFinishingLocked() {
		if (finishing)
			return;
		finishing = true;
	}

	void takeFromHistory() {
		if (inHistory) {
			inHistory = false;
			if (task != null && !finishing)
				task = null;
		}
	}

	void addResultLocked(ActivityRecord from, String resultWho, int requestCode, int resultCode, Intent resultData) {
		if (results == null)
			results = new ArrayList<>();
		results.add(new Result(from, resultWho, requestCode, resultCode, resultData));
	}

	void removeResultsLocked(ActivityRecord from, String resultWho, int requestCode) {
		if (results == null)
			return;
		for (int i = results.size() - 1; i >= 0; i--) {
			Result r = results.get(i);
			if (r.from != from)
				continue;
			if (r.resultWho == null ? resultWho != null : !r.resultWho.equals(resultWho))
				continue;
			if (r.requestCode != requestCode)
				continue;
			results.remove(i);
		}
	}

	void sendResult(String resultWho, int requestCode, int resultCode, Intent data) {
		if (isState(State.RESUMED) && attachedToProcess()) {
			ArrayList<Result> list = new ArrayList<>();
			list.add(new Result(null, resultWho, requestCode, resultCode, data));
			ClientTransaction transaction = new ClientTransaction(this);
			transaction.addCallback(ClientTransaction.ActivityResultItem(list));
			ClientTransaction.schedule(transaction);
			return;
		}
		addResultLocked(null, resultWho, requestCode, resultCode, data);
	}

	void deliverNewIntentLocked(Intent intent) {
		Intent rintent = new Intent(intent);
		if ((mState == State.RESUMED || mState == State.PAUSED) && attachedToProcess()) {
			ArrayList<Intent> ar = new ArrayList<>(1);
			ar.add(rintent);
			ClientTransaction transaction = new ClientTransaction(this);
			transaction.addCallback(ClientTransaction.NewIntentItem(ar, mState == State.RESUMED));
			ClientTransaction.schedule(transaction);
			return;
		}
		if (newIntents == null)
			newIntents = new ArrayList<>();
		newIntents.add(rintent);
	}

	private void finishActivityResults(int resultCode, Intent resultData) {
		if (resultTo != null) {
			resultTo.addResultLocked(this, resultWho, requestCode, resultCode, resultData);
			resultTo = null;
		}
		results = null;
		newIntents = null;
	}

	int finishIfPossible(String reason) {
		return finishIfPossible(Activity.RESULT_CANCELED, null, reason);
	}

	int finishIfPossible(int resultCode, Intent resultData, String reason) {
		if (finishing)
			return FINISH_RESULT_CANCELLED;
		if (!isInRootTaskLocked())
			return FINISH_RESULT_CANCELLED;
		Task rootTask = getRootTask();
		boolean mayAdjustTop = (isState(State.RESUMED) || rootTask.getResumedActivity() == null)
		                       && rootTask.isFocusedRootTaskOnDisplay() && !task.isClearingToReuseTask();
		ActivityTaskSupervisor.mNoHistoryActivities.remove(this);
		makeFinishingLocked();
		ActivityRecord next = task.getActivityAbove(this);
		if (next != null && (intent.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_WHEN_TASK_RESET) != 0)
			next.intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_WHEN_TASK_RESET);
		if (mayAdjustTop && task.topRunningActivity(true) == null)
			task.adjustFocusToNextFocusableTask("finish-top", false);
		finishActivityResults(resultCode, resultData);
		if (isState(State.RESUMED)) {
			setVisibility(false);
			if (task.getPausingActivity() == null)
				task.startPausingLocked(false, null, "finish");
		} else if (!isState(State.PAUSING)) {
			boolean removedActivity = completeFinishing("finishIfPossible") == null;
			return removedActivity ? FINISH_RESULT_REMOVED : FINISH_RESULT_REQUESTED;
		}
		return FINISH_RESULT_REQUESTED;
	}

	ActivityRecord completeFinishing(String reason) {
		return completeFinishing(true, reason);
	}

	ActivityRecord completeFinishing(boolean updateVisibility, String reason) {
		if (!finishing || isState(State.RESUMED))
			throw new IllegalArgumentException("Activity must be finishing and not resumed to complete, r=" + this + ", finishing=" + finishing + ", state=" + mState);
		if (isState(State.PAUSING))
			return this;
		boolean isCurrentVisible = mVisibleRequested || isState(State.PAUSED, State.STARTED);
		if (updateVisibility && isCurrentVisible && occludesParent(true))
			ActivityTaskSupervisor.ensureActivitiesVisible(null);
		boolean activityRemoved = false;
		ActivityRecord next = ActivityTaskSupervisor.topRunningActivity();
		boolean isNextNotYetVisible = next != null && (!next.nowVisible || !next.mVisibleRequested);
		if (isCurrentVisible) {
			if (isNextNotYetVisible) {
				addToStopping(false, "completeFinishing");
				setState(State.STOPPING);
			} else if (addToFinishingAndWaitForIdle()) {
			} else {
				activityRemoved = destroyIfPossible(reason);
			}
		} else {
			addToFinishingAndWaitForIdle();
			activityRemoved = destroyIfPossible(reason);
		}
		return activityRemoved ? null : this;
	}

	boolean destroyIfPossible(String reason) {
		setState(State.FINISHING);
		ActivityTaskSupervisor.mStoppingActivities.remove(this);
		makeFinishingLocked();
		boolean activityRemoved = destroyImmediately("finish-imm:" + reason);
		if (activityRemoved)
			ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
		return activityRemoved;
	}

	boolean addToFinishingAndWaitForIdle() {
		setState(State.FINISHING);
		if (!ActivityTaskSupervisor.mFinishingActivities.contains(this))
			ActivityTaskSupervisor.mFinishingActivities.add(this);
		return ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
	}

	boolean destroyImmediately(String reason) {
		if (isState(State.DESTROYING, State.DESTROYED))
			return false;
		boolean removedFromHistory = false;
		ActivityTaskSupervisor.removeIdleTimeoutForActivity(this);
		if (attachedToProcess()) {
			ClientTransaction transaction = new ClientTransaction(this);
			transaction.setLifecycleStateRequest(ClientTransaction.DestroyActivityItem(finishing));
			ClientTransaction.schedule(transaction);
			nowVisible = false;
			if (finishing) {
				setState(State.DESTROYING);
			} else {
				setState(State.DESTROYED);
				attached = false;
			}
		} else {
			if (finishing) {
				removeFromHistory(reason + " hadNoApp");
				removedFromHistory = true;
			} else {
				setState(State.DESTROYED);
			}
		}
		return removedFromHistory;
	}

	void removeFromHistory(String reason) {
		finishActivityResults(Activity.RESULT_CANCELED, null);
		makeFinishingLocked();
		takeFromHistory();
		ActivityTaskSupervisor.removeIdleTimeoutForActivity(this);
		ActivityTaskSupervisor.mClosingApps.remove(this);
		setState(State.DESTROYED);
		attached = false;
		if (task != null)
			task.removeChild(this, reason);
	}

	void destroyed(String reason) {
		if (!isState(State.DESTROYING, State.DESTROYED))
			throw new IllegalStateException("Reported destroyed for activity that is not destroying: r=" + this);
		if (isInRootTaskLocked())
			removeFromHistory(reason);
		ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
	}

	void addToStopping(boolean scheduleIdle, String reason) {
		if (!ActivityTaskSupervisor.mStoppingActivities.contains(this))
			ActivityTaskSupervisor.mStoppingActivities.add(this);
		boolean forceIdle = ActivityTaskSupervisor.mStoppingActivities.size() > ActivityTaskSupervisor.MAX_STOPPING_TO_FORCE
		                    || (isRootOfTask() && getRootTask().getChildCount() <= 1);
		if (scheduleIdle || forceIdle)
			ActivityTaskSupervisor.scheduleIdle();
	}

	void stopIfPossible() {
		if (isNoHistory() && !finishing) {
			if (finishIfPossible("stop-no-history") != FINISH_RESULT_CANCELLED)
				return;
		}
		if (!attachedToProcess())
			return;
		stopped = false;
		setState(State.STOPPING);
		ClientTransaction transaction = new ClientTransaction(this);
		transaction.setLifecycleStateRequest(ClientTransaction.StopActivityItem());
		ClientTransaction.schedule(transaction);
	}

	void activityStopped(Bundle newIcicle) {
		boolean isStopping = mState == State.STOPPING;
		if (!isStopping)
			return;
		if (newIcicle != null)
			state = newIcicle;
		if (!stopped) {
			stopped = true;
			setState(State.STOPPED);
		}
	}

	void activityPaused() {
		if (task != null) {
			ActivityRecord pausingActivity = task.getPausingActivity();
			if (pausingActivity == this) {
				task.completePauseLocked(true, null);
				return;
			}
			if (isState(State.PAUSING)) {
				setState(State.PAUSED);
				if (finishing)
					completeFinishing("activityPausedLocked");
			}
		}
		ActivityTaskSupervisor.ensureActivitiesVisible(null);
	}

	void completeResumeLocked() {
		setVisibility(true);
		idle = false;
		results = null;
		newIntents = null;
		stopped = false;
		ActivityTaskSupervisor.scheduleIdleTimeout(this);
		returningOptions = null;
	}

	void makeVisibleIfNeeded(ActivityRecord starting) {
		if ((mState == State.RESUMED && mVisibleRequested) || this == starting)
			return;
		if (getRootTask().mTranslucentActivityWaiting != null)
			updateOptionsLocked(returningOptions);
		setVisibility(true);
		makeActiveIfNeeded(starting);
		ActivityTaskSupervisor.mStoppingActivities.remove(this);
		handleAlreadyVisible();
	}

	void handleAlreadyVisible() {
		if (returningOptions != null)
			ActivityThread.scheduleOnNewActivityOptions(this, returningOptions);
	}

	void makeInvisible() {
		if (!mVisibleRequested)
			return;
		setVisibility(false);
		switch (getState()) {
			case STOPPING:
			case STOPPED:
				break;
			case RESUMED:
			case INITIALIZING:
			case PAUSING:
			case PAUSED:
			case STARTED:
				addToStopping(true, "makeInvisible");
				break;
			default:
				break;
		}
	}

	boolean makeActiveIfNeeded(ActivityRecord activeActivity) {
		if (shouldResumeActivity(activeActivity)) {
			return getRootTask().resumeTopActivityUncheckedLocked(activeActivity);
		} else if (shouldPauseActivity(activeActivity)) {
			setState(State.PAUSING);
			ClientTransaction transaction = new ClientTransaction(this);
			transaction.setLifecycleStateRequest(ClientTransaction.PauseActivityItem(finishing, false, false));
			ClientTransaction.schedule(transaction);
		} else if (shouldStartActivity()) {
			setState(State.STARTED);
			ClientTransaction transaction = new ClientTransaction(this);
			transaction.setLifecycleStateRequest(ClientTransaction.StartActivityItem(takeOptions()));
			ClientTransaction.schedule(transaction);
			ActivityTaskSupervisor.mStoppingActivities.remove(this);
		}
		return false;
	}

	boolean shouldPauseActivity(ActivityRecord activeActivity) {
		return shouldMakeActive(activeActivity) && !isFocusable() && !isState(State.PAUSING, State.PAUSED) && results == null;
	}

	boolean shouldResumeActivity(ActivityRecord activeActivity) {
		return shouldBeResumed(activeActivity) && !isState(State.RESUMED);
	}

	private boolean shouldBeResumed(ActivityRecord activeActivity) {
		return shouldMakeActive(activeActivity) && isFocusable() && getTask().getVisibility(activeActivity) == Task.TASK_VISIBILITY_VISIBLE;
	}

	private boolean shouldStartActivity() {
		return mVisibleRequested && (isState(State.STOPPED) || isState(State.STOPPING));
	}

	boolean shouldMakeActive(ActivityRecord activeActivity) {
		if (!(isState(State.STARTED, State.RESUMED, State.PAUSED) || isState(State.STOPPED, State.STOPPING)))
			return false;
		if (this == activeActivity)
			return false;
		if (!ActivityTaskSupervisor.readyToResume())
			return false;
		if (!task.hasChild(this))
			throw new IllegalStateException("Activity not found in its task");
		return task.topRunningActivity() == this;
	}

	@Override
	public String toString() {
		return "ActivityRecord{" + Integer.toHexString(System.identityHashCode(this)) + " " + mActivityComponent.flattenToShortString() + (task != null ? " t" + task.mTaskId : "") + (finishing ? " f}" : "}");
	}
}
