package android.app;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import java.util.ArrayList;
import java.util.Objects;

final class Task {
	static final int TASK_VISIBILITY_VISIBLE = 0;
	static final int TASK_VISIBILITY_VISIBLE_BEHIND_TRANSLUCENT = 1;
	static final int TASK_VISIBILITY_INVISIBLE = 2;

	final int mTaskId;
	final boolean isHome;
	final ArrayList<ActivityRecord> mChildren = new ArrayList<>();
	// Apps compare this package with their own to see that the launcher is in front.
	private static final ComponentName HOME = new ComponentName("com.android.tv.launcher", "com.android.tv.launcher.Launcher");
	long lastActiveTime = System.currentTimeMillis();
	ActivityManager.TaskDescription taskDescription;
	Intent intent;
	Intent affinityIntent;
	String affinity;
	String rootAffinity;
	ComponentName realActivity;
	ComponentName origActivity;
	boolean mNeverRelinquishIdentity = true;
	boolean rootWasReset;
	ActivityRecord mResumedActivity;
	ActivityRecord mPausingActivity;
	ActivityRecord mLastPausedActivity;
	boolean mReuseTask;
	boolean mInRemoveTask;
	private boolean mInResumeTopActivity;
	boolean attached;

	Task(int taskId, boolean home) {
		mTaskId = taskId;
		isHome = home;
	}

	Task getRootTask() {
		return this;
	}

	boolean isActivityTypeHome() {
		return isHome;
	}

	int getChildCount() {
		return mChildren.size();
	}

	boolean hasChild() {
		return !mChildren.isEmpty();
	}

	boolean hasChild(ActivityRecord r) {
		return mChildren.contains(r);
	}

	boolean isAttached() {
		return attached;
	}

	ActivityRecord getResumedActivity() {
		return mResumedActivity;
	}

	ActivityRecord getPausingActivity() {
		return mPausingActivity;
	}

	boolean isClearingToReuseTask() {
		return mReuseTask;
	}

	Intent getBaseIntent() {
		return intent != null ? intent : affinityIntent;
	}

	private void fillTaskInfo(TaskInfo info) {
		ArrayList<ActivityRecord> records = new ArrayList<>(mChildren);
		info.taskId = isHome ? 1 : mTaskId;
		info.isRunning = isHome || !records.isEmpty();
		info.baseIntent = new Intent(getBaseIntent() != null ? getBaseIntent() : new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
		for (ActivityRecord r : records) {
			if (r.finishing)
				continue;
			info.numActivities++;
			if (info.baseActivity == null)
				info.baseActivity = r.mActivityComponent;
			info.topActivity = r.mActivityComponent;
			info.topActivityInfo = r.info;
		}
		if (isHome) {
			info.numActivities = 1;
			info.baseActivity = info.topActivity = HOME;
		}
		info.realActivity = realActivity;
		info.origActivity = origActivity;
		info.lastActiveTime = lastActiveTime;
		info.taskDescription = new ActivityManager.TaskDescription(taskDescription != null ? taskDescription : new ActivityManager.TaskDescription());
		info.displayId = android.view.Display.DEFAULT_DISPLAY;
		info.topActivityType = isHome ? WindowConfiguration.ACTIVITY_TYPE_HOME : WindowConfiguration.ACTIVITY_TYPE_STANDARD;
		info.configuration.setTo(android.content.res.Resources.getSystem().getConfiguration());
		info.configuration.windowConfiguration.setActivityType(info.topActivityType);
		info.isVisible = getResumedActivity() != null;
		info.isFocused = ActivityTaskSupervisor.isTopDisplayFocusedRootTask(this);
	}

	ActivityManager.RunningTaskInfo getRunningTaskInfo() {
		ActivityManager.RunningTaskInfo info = new ActivityManager.RunningTaskInfo();
		fillTaskInfo(info);
		info.id = info.taskId;
		info.numRunning = info.numActivities;
		return info;
	}

	ActivityManager.RecentTaskInfo getRecentTaskInfo() {
		ActivityManager.RecentTaskInfo info = new ActivityManager.RecentTaskInfo();
		fillTaskInfo(info);
		info.id = info.isRunning ? info.taskId : -1;
		info.persistentId = info.taskId;
		return info;
	}

	void setIntent(ActivityRecord r) {
		if (this.intent == null || !mNeverRelinquishIdentity)
			setIntent(r.intent, r.info);
	}

	void setIntent(Intent _intent, ActivityInfo info) {
		mNeverRelinquishIdentity = (info.flags & ActivityInfo.FLAG_RELINQUISH_TASK_IDENTITY) == 0;
		affinity = info.taskAffinity;
		if (intent == null)
			rootAffinity = affinity;
		if (info.targetActivity == null) {
			if (_intent != null && _intent.getSelector() != null) {
				_intent = new Intent(_intent);
				_intent.setSelector(null);
			}
			intent = _intent;
			realActivity = _intent != null ? _intent.getComponent() : null;
			origActivity = null;
		} else {
			ComponentName targetComponent = new ComponentName(info.packageName, info.targetActivity);
			if (_intent != null) {
				Intent targetIntent = new Intent(_intent);
				targetIntent.setSelector(null);
				intent = targetIntent;
				realActivity = targetComponent;
				origActivity = _intent.getComponent();
			} else {
				intent = null;
				realActivity = targetComponent;
				origActivity = new ComponentName(info.packageName, info.name);
			}
		}
		if (intent != null && (intent.getFlags() & Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED) != 0)
			rootWasReset = true;
	}

	void updateEffectiveIntent() {
		ActivityRecord root = getRootActivity(true);
		if (root != null)
			setIntent(root);
	}

	boolean isSameIntentFilter(ActivityRecord r) {
		Intent intent = new Intent(r.intent);
		if (Objects.equals(realActivity, r.mActivityComponent) && this.intent != null)
			intent.setComponent(this.intent.getComponent());
		return intent.filterEquals(this.intent);
	}

	ActivityRecord getRootActivity() {
		return getRootActivity(true, false);
	}

	ActivityRecord getRootActivity(boolean setToBottomIfNone) {
		return getRootActivity(false, setToBottomIfNone);
	}

	ActivityRecord getRootActivity(boolean ignoreRelinquishIdentity, boolean setToBottomIfNone) {
		ActivityRecord root = null;
		for (ActivityRecord r : mChildren) {
			if (root == null && setToBottomIfNone)
				root = r;
			if (r.finishing)
				continue;
			if (root == null || root.finishing)
				root = r;
			if (ignoreRelinquishIdentity || (root.info.flags & ActivityInfo.FLAG_RELINQUISH_TASK_IDENTITY) == 0)
				return root;
			root = r;
		}
		return root;
	}

	ActivityRecord getTopNonFinishingActivity() {
		for (int i = mChildren.size() - 1; i >= 0; i--) {
			ActivityRecord r = mChildren.get(i);
			if (!r.finishing)
				return r;
		}
		return null;
	}

	ActivityRecord topRunningActivity() {
		return topRunningActivity(false);
	}

	ActivityRecord topRunningActivity(boolean focusableOnly) {
		for (int i = mChildren.size() - 1; i >= 0; i--) {
			ActivityRecord r = mChildren.get(i);
			if (r.canBeTopRunning() && (!focusableOnly || r.isFocusable()))
				return r;
		}
		return null;
	}

	ActivityRecord topRunningNonDelayedActivityLocked(ActivityRecord notTop) {
		for (int i = mChildren.size() - 1; i >= 0; i--) {
			ActivityRecord r = mChildren.get(i);
			if (!r.finishing && !r.delayedResume && r != notTop && r.canBeTopRunning())
				return r;
		}
		return null;
	}

	ActivityRecord getActivityBelow(ActivityRecord r) {
		int index = mChildren.indexOf(r);
		return index > 0 ? mChildren.get(index - 1) : null;
	}

	ActivityRecord getActivityAbove(ActivityRecord r) {
		int index = mChildren.indexOf(r);
		return index >= 0 && index + 1 < mChildren.size() ? mChildren.get(index + 1) : null;
	}

	ActivityRecord findActivityInHistory(ComponentName component) {
		for (int i = mChildren.size() - 1; i >= 0; i--) {
			ActivityRecord r = mChildren.get(i);
			if (!r.finishing && r.mActivityComponent.equals(component))
				return r;
		}
		return null;
	}

	void addChild(ActivityRecord r) {
		mChildren.add(r);
		r.task = this;
		r.inHistory = true;
		if (intent == null)
			setIntent(r);
	}

	void positionChildAtTop(ActivityRecord r) {
		if (mChildren.remove(r))
			mChildren.add(r);
	}

	void removeChild(ActivityRecord r, String reason) {
		if (!mChildren.remove(r))
			return;
		if (mResumedActivity == r)
			mResumedActivity = null;
		if (mPausingActivity == r)
			mPausingActivity = null;
		if (mLastPausedActivity == r)
			mLastPausedActivity = null;
		if (hasChild()) {
			updateEffectiveIntent();
		} else if (!mReuseTask) {
			removeIfPossible(reason);
		}
	}

	void removeIfPossible(String reason) {
		ActivityTaskSupervisor.removeRootTask(this);
	}

	final void moveActivityToFrontLocked(ActivityRecord newTop) {
		positionChildAtTop(newTop);
		updateEffectiveIntent();
	}

	void performClearTaskLocked() {
		mReuseTask = true;
		ActivityTaskSupervisor.beginDeferResume();
		try {
			performClearTask("clear-task-all");
		} finally {
			ActivityTaskSupervisor.endDeferResume();
			mReuseTask = false;
		}
	}

	ActivityRecord performClearTaskForReuseLocked(ActivityRecord newR, int launchFlags) {
		mReuseTask = true;
		ActivityTaskSupervisor.beginDeferResume();
		ActivityRecord result;
		try {
			result = performClearTaskLocked(newR, launchFlags);
		} finally {
			ActivityTaskSupervisor.endDeferResume();
			mReuseTask = false;
		}
		return result;
	}

	private ActivityRecord performClearTaskLocked(ActivityRecord newR, int launchFlags) {
		ActivityRecord r = findActivityInHistory(newR.mActivityComponent);
		if (r == null)
			return null;
		for (ActivityRecord above : topToBottom()) {
			if (above == r)
				break;
			if (!above.finishing)
				above.finishIfPossible("clear-task-stack");
		}
		if (r.launchMode == ActivityInfo.LAUNCH_MULTIPLE && (launchFlags & Intent.FLAG_ACTIVITY_SINGLE_TOP) == 0
		    && !ActivityStarter.isDocumentLaunchesIntoExisting(launchFlags)) {
			if (!r.finishing) {
				r.finishIfPossible("clear-task-top");
				return null;
			}
		}
		return r;
	}

	void performClearTask(String reason) {
		for (ActivityRecord r : topToBottom()) {
			if (r.finishing)
				continue;
			r.finishIfPossible(Activity.RESULT_CANCELED, null, reason);
		}
	}

	ArrayList<ActivityRecord> topToBottom() {
		ArrayList<ActivityRecord> list = new ArrayList<>(mChildren.size());
		for (int i = mChildren.size() - 1; i >= 0; i--)
			list.add(mChildren.get(i));
		return list;
	}

	boolean isTopRootTaskInDisplayArea() {
		return ActivityTaskSupervisor.isTopRootTask(this);
	}

	boolean isFocusedRootTaskOnDisplay() {
		return this == ActivityTaskSupervisor.getFocusedRootTask();
	}

	boolean isFocusable() {
		return true;
	}

	boolean isTopActivityFocusable() {
		ActivityRecord r = topRunningActivity();
		return r != null ? r.isFocusable() : isFocusable();
	}

	boolean isFocusableAndVisible() {
		return isTopActivityFocusable() && shouldBeVisible(null);
	}

	boolean isTranslucent(ActivityRecord starting) {
		if (!isAttached())
			return true;
		for (int i = mChildren.size() - 1; i >= 0; i--)
			if (isOpaqueActivity(mChildren.get(i), starting))
				return false;
		return true;
	}

	private static boolean isOpaqueActivity(ActivityRecord r, ActivityRecord starting) {
		if (r.finishing)
			return false;
		if (!r.visibleIgnoringKeyguard && r != starting)
			return false;
		return r.occludesParent();
	}

	boolean shouldBeVisible(ActivityRecord starting) {
		return getVisibility(starting) != TASK_VISIBILITY_INVISIBLE;
	}

	boolean isInTask(ActivityRecord r) {
		return r != null && r.task == this;
	}

	int getVisibility(ActivityRecord starting) {
		if (!isAttached() || (!isActivityTypeHome() && ActivityTaskSupervisor.isHostHidden()))
			return TASK_VISIBILITY_INVISIBLE;
		boolean gotTranslucentFullscreen = false;
		boolean shouldBeVisible = true;
		ArrayList<Task> tasks = ActivityTaskSupervisor.mRootTasks;
		for (int i = tasks.size() - 1; i >= 0; --i) {
			Task other = tasks.get(i);
			boolean hasRunningActivities = other.topRunningActivity() != null;
			if (other == this) {
				shouldBeVisible = hasRunningActivities || isInTask(starting) || isActivityTypeHome();
				break;
			}
			if (!hasRunningActivities)
				continue;
			if (other.isTranslucent(starting)) {
				gotTranslucentFullscreen = true;
				continue;
			}
			return TASK_VISIBILITY_INVISIBLE;
		}
		if (!shouldBeVisible)
			return TASK_VISIBILITY_INVISIBLE;
		return gotTranslucentFullscreen ? TASK_VISIBILITY_VISIBLE_BEHIND_TRANSLUCENT : TASK_VISIBILITY_VISIBLE;
	}

	void moveToFront(String reason) {
		moveToFront(reason, null);
	}

	void moveToFront(String reason, Task task) {
		if (!isAttached())
			return;
		ActivityTaskSupervisor.positionRootTaskAtTop(this);
	}

	void moveToBack(String reason, Task task) {
		if (!isAttached())
			return;
		ActivityTaskSupervisor.positionRootTaskAtBottom(this);
	}

	final void moveTaskToFront(Task tr, boolean deferResume, String reason) {
		ActivityRecord top = tr.getTopNonFinishingActivity();
		if (top == null) {
			tr.moveToFront(reason);
			return;
		}
		top.getRootTask().moveToFront(reason, top.getTask());
		if (!deferResume)
			ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
	}

	boolean moveTaskToBack(Task tr) {
		moveToBack("moveTaskToBackLocked", tr);
		ActivityTaskSupervisor.ensureActivitiesVisible(null);
		ActivityRecord topActivity = ActivityTaskSupervisor.topRunningActivity();
		Task topRootTask = topActivity != null ? topActivity.getRootTask() : null;
		if (topRootTask == null || topRootTask == this || !topActivity.isState(ActivityRecord.State.RESUMED))
			ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
		return true;
	}

	Task adjustFocusToNextFocusableTask(String reason, boolean allowFocusSelf) {
		Task focusableTask = ActivityTaskSupervisor.getNextFocusableRootTask(this, !allowFocusSelf);
		if (focusableTask == null)
			return null;
		ActivityRecord top = focusableTask.topRunningActivity();
		if (focusableTask.isActivityTypeHome() && (top == null || !top.mVisibleRequested)) {
			ActivityTaskSupervisor.positionRootTaskAtTop(focusableTask);
			return focusableTask;
		}
		focusableTask.moveToFront(reason + " adjustFocusToNextFocusableTask");
		return focusableTask;
	}

	void startActivityLocked(ActivityRecord r, boolean newTask) {
		positionChildAtTop(r);
	}

	final boolean startPausingLocked(boolean userLeaving, ActivityRecord resuming, String reason) {
		if (mPausingActivity != null)
			completePauseLocked(false, resuming);
		ActivityRecord prev = mResumedActivity;
		if (prev == null) {
			if (resuming == null)
				ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
			return false;
		}
		if (prev == resuming)
			return false;
		mPausingActivity = prev;
		mLastPausedActivity = prev;
		if (prev.isNoHistory() && !ActivityTaskSupervisor.mNoHistoryActivities.contains(prev))
			ActivityTaskSupervisor.mNoHistoryActivities.add(prev);
		prev.setState(ActivityRecord.State.PAUSING);
		if (prev.attachedToProcess()) {
			ClientTransaction transaction = new ClientTransaction(prev);
			transaction.setLifecycleStateRequest(ClientTransaction.PauseActivityItem(prev.finishing, userLeaving, false));
			ClientTransaction.schedule(transaction);
		} else {
			mPausingActivity = null;
			mLastPausedActivity = null;
			ActivityTaskSupervisor.mNoHistoryActivities.remove(prev);
		}
		if (mPausingActivity != null)
			return true;
		if (resuming == null)
			ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
		return false;
	}

	void completePauseLocked(boolean resumeNext, ActivityRecord resuming) {
		ActivityRecord prev = mPausingActivity;
		if (prev != null) {
			boolean wasStopping = prev.isState(ActivityRecord.State.STOPPING);
			prev.setState(ActivityRecord.State.PAUSED);
			if (prev.finishing) {
				prev = prev.completeFinishing(false, "completePausedLocked");
			} else if (prev.attachedToProcess()) {
				if (wasStopping)
					prev.setState(ActivityRecord.State.STOPPING);
				else if (!prev.mVisibleRequested)
					prev.addToStopping(true, "completePauseLocked");
			} else {
				prev = null;
			}
			mPausingActivity = null;
		}
		if (resumeNext) {
			Task topRootTask = ActivityTaskSupervisor.getFocusedRootTask();
			if (topRootTask != null)
				ActivityTaskSupervisor.resumeFocusedTasksTopActivities(topRootTask, prev);
			else
				ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
		}
		ActivityTaskSupervisor.ensureActivitiesVisible(resuming);
	}

	boolean resumeTopActivityUncheckedLocked(ActivityRecord prev) {
		if (mInResumeTopActivity)
			return false;
		boolean someActivityResumed = false;
		try {
			mInResumeTopActivity = true;
			if (isFocusableAndVisible())
				someActivityResumed = resumeTopActivityInnerLocked(prev);
		} finally {
			mInResumeTopActivity = false;
		}
		return someActivityResumed;
	}

	private boolean resumeTopActivityInnerLocked(ActivityRecord prev) {
		ActivityRecord next = topRunningActivity(true);
		if (next == null)
			return resumeNextFocusableActivityWhenRootTaskIsEmpty(prev);
		next.delayedResume = false;
		if (mResumedActivity == next && next.isState(ActivityRecord.State.RESUMED) && ActivityTaskSupervisor.allResumedActivitiesComplete())
			return false;
		if (!ActivityTaskSupervisor.allPausedActivitiesComplete())
			return false;
		ActivityTaskSupervisor.mStoppingActivities.remove(next);
		boolean pausing = ActivityTaskSupervisor.pauseBackTasks(next);
		if (mResumedActivity != null)
			pausing |= startPausingLocked(ActivityTaskSupervisor.mUserLeaving, next, "resumeTopActivityInnerLocked");
		if (pausing)
			return true;
		else if (mResumedActivity == next && next.isState(ActivityRecord.State.RESUMED) && ActivityTaskSupervisor.allResumedActivitiesComplete())
			return true;
		if (prev != null && prev != next && next.nowVisible && prev.finishing)
			prev.setVisibility(false);
		if (prev != null && prev.finishing)
			prev.setVisibility(false);
		if (next.attachedToProcess()) {
			Task lastFocusedRootTask = ActivityTaskSupervisor.mLastFocusedRootTask;
			boolean lastActivityTranslucent = lastFocusedRootTask != null && lastFocusedRootTask.mLastPausedActivity != null
			                                  && !lastFocusedRootTask.mLastPausedActivity.occludesParent();
			if (!next.mVisibleRequested || next.stopped || lastActivityTranslucent)
				next.setVisibility(true);
			next.setState(ActivityRecord.State.RESUMED);
			if (shouldBeVisible(next))
				ActivityTaskSupervisor.ensureActivitiesVisible(next);
			ClientTransaction transaction = new ClientTransaction(next);
			ArrayList<ActivityRecord.Result> a = next.results;
			if (a != null && !next.finishing && a.size() > 0)
				transaction.addCallback(ClientTransaction.ActivityResultItem(a));
			if (next.newIntents != null)
				transaction.addCallback(ClientTransaction.NewIntentItem(next.newIntents, true));
			transaction.setLifecycleStateRequest(ClientTransaction.ResumeActivityItem());
			ClientTransaction.schedule(transaction);
			next.completeResumeLocked();
		} else {
			next.hasBeenLaunched = true;
			ActivityTaskSupervisor.startSpecificActivity(next, true);
		}
		return true;
	}

	private boolean resumeNextFocusableActivityWhenRootTaskIsEmpty(ActivityRecord prev) {
		if (!isActivityTypeHome()) {
			Task nextFocusedTask = adjustFocusToNextFocusableTask("noMoreActivities", false);
			if (nextFocusedTask != null)
				return ActivityTaskSupervisor.resumeFocusedTasksTopActivities(nextFocusedTask, prev);
		}
		return ActivityTaskSupervisor.resumeHomeActivity(prev);
	}

	void ensureActivitiesVisible(ActivityRecord starting) {
		ActivityRecord top = topRunningActivity();
		if (top != null)
			checkTranslucentActivityWaiting(top);
		boolean aboveTop = top != null;
		boolean containerShouldBeVisible = shouldBeVisible(starting);
		boolean behindFullscreenActivity = !containerShouldBeVisible;
		boolean resumeTopActivity = top != null && isTopActivityFocusable() && (starting == null || starting.task != this);
		for (ActivityRecord r : topToBottom()) {
			if (r.task != this)
				continue;
			boolean isTop = r == top;
			if (aboveTop && !isTop)
				continue;
			aboveTop = false;
			r.visibleIgnoringKeyguard = !behindFullscreenActivity;
			boolean reallyVisible = r.visibleIgnoringKeyguard;
			if (r.visibleIgnoringKeyguard)
				behindFullscreenActivity = r.occludesParent();
			if (reallyVisible) {
				if (r.finishing)
					continue;
				if (!r.attachedToProcess()) {
					makeVisibleAndRestartIfNeeded(starting, isTop, resumeTopActivity && isTop, r);
				} else if (r.mVisibleRequested) {
					r.handleAlreadyVisible();
					r.makeActiveIfNeeded(starting);
				} else {
					r.makeVisibleIfNeeded(starting);
				}
			} else {
				r.makeInvisible();
			}
		}
	}

	// ATL has no draw report for the windows below, so the waiting activity completes its conversion itself.
	ActivityRecord mTranslucentActivityWaiting;
	static final int TRANSLUCENT_CONVERSION_TIMEOUT = 2000;

	private final Runnable translucentTimeout = new Runnable() {
		@Override
		public void run() {
			mTranslucentActivityWaiting = null;
		}
	};

	void checkTranslucentActivityWaiting(ActivityRecord top) {
		if (mTranslucentActivityWaiting != top) {
			mTranslucentActivityWaiting = null;
			ActivityTaskSupervisor.handler().removeCallbacks(translucentTimeout);
		}
	}

	void convertActivityToTranslucent(ActivityRecord r) {
		mTranslucentActivityWaiting = r;
		ActivityTaskSupervisor.handler().removeCallbacks(translucentTimeout);
		ActivityTaskSupervisor.handler().postDelayed(translucentTimeout, TRANSLUCENT_CONVERSION_TIMEOUT);
	}

	private void makeVisibleAndRestartIfNeeded(ActivityRecord starting, boolean isTop, boolean andResume, ActivityRecord r) {
		if (!isTop && r.mVisibleRequested)
			return;
		if (!r.mVisibleRequested)
			r.setVisibility(true);
		if (r != starting)
			ActivityTaskSupervisor.startSpecificActivity(r, andResume);
	}

	void finishSubActivity(ActivityRecord self, String otherResultWho, int requestCode) {
		for (ActivityRecord r : topToBottom()) {
			if (r.resultTo != self || r.requestCode != requestCode || !Objects.equals(r.resultWho, otherResultWho))
				continue;
			r.finishIfPossible("request-sub");
		}
	}

	@Override
	public String toString() {
		return "Task{t" + mTaskId + (isHome ? " home" : "") + " " + mChildren + "}";
	}
}
