package android.app;

import android.animation.AnimationHandler;
import android.app.role.RoleManager;
import android.os.IBinder;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.android.server.tv.AtlTvInputManagerService;
import com.android.server.wm.AtlWindowManagerService;
import java.util.ArrayList;

final class ActivityTaskSupervisor {
	static final int MAX_STOPPING_TO_FORCE = 3;
	static final int IDLE_TIMEOUT = 10 * 1000;

	// The home task at the bottom stands for the TV launcher, which has no activity in this process.
	static final ArrayList<Task> mRootTasks = new ArrayList<>();
	static final ArrayList<ActivityRecord> mStoppingActivities = new ArrayList<>();
	static final ArrayList<ActivityRecord> mFinishingActivities = new ArrayList<>();
	static final ArrayList<ActivityRecord> mNoHistoryActivities = new ArrayList<>();
	static boolean mUserLeaving;
	static Task mLastFocusedRootTask;
	static ActivityRecord mTopResumedActivity;
	private static long mLastActivityStart;
	private static int mDeferResumeCount;
	private static boolean mInVisibilityUpdate;
	private static int nextTaskId = 1;
	private static Handler handler;
	private static final Task home = new Task(0, true);

	static {
		home.attached = true;
		mRootTasks.add(home);
	}

	static Handler handler() {
		if (handler == null)
			handler = new Handler(Looper.getMainLooper());
		return handler;
	}

	static void beginDeferResume() {
		mDeferResumeCount++;
	}

	static void endDeferResume() {
		mDeferResumeCount--;
	}

	static boolean readyToResume() {
		return mDeferResumeCount == 0;
	}

	static Task createRootTask(ActivityInfo info, Intent intent, boolean toTop) {
		Task task = new Task(nextTaskId++, false);
		task.setIntent(intent, info);
		addRootTask(task, toTop);
		return task;
	}

	static void addRootTask(Task task, boolean toTop) {
		task.attached = true;
		synchronized (mRootTasks) {
			mRootTasks.remove(task);
			mRootTasks.add(toTop ? mRootTasks.size() : 0, task);
		}
	}

	static void removeRootTask(Task task) {
		if (task.isActivityTypeHome())
			return;
		synchronized (mRootTasks) {
			mRootTasks.remove(task);
		}
		task.attached = false;
		if (mLastFocusedRootTask == task)
			mLastFocusedRootTask = null;
	}

	static void positionRootTaskAtTop(Task task) {
		Task focused = getFocusedRootTask();
		synchronized (mRootTasks) {
			if (mRootTasks.remove(task))
				mRootTasks.add(task);
		}
		if (focused != task)
			mLastFocusedRootTask = focused;
	}

	static void positionRootTaskAtBottom(Task task) {
		Task focused = getFocusedRootTask();
		synchronized (mRootTasks) {
			if (mRootTasks.remove(task))
				mRootTasks.add(0, task);
		}
		if (focused != getFocusedRootTask())
			mLastFocusedRootTask = focused;
	}

	/** Tells if a task without a visible activity waits for its activity, or if a service of the last activity can start one. */
	static boolean canActivityStart() {
		if (!isTopRootTask(home))
			return true;
		boolean movedToBack = mRootTasks.size() > 1;
		return !movedToBack && ActiveServices.hasNewService(mLastActivityStart);
	}

	static boolean isTopRootTask(Task task) {
		return !mRootTasks.isEmpty() && mRootTasks.get(mRootTasks.size() - 1) == task;
	}

	static Task getFocusedRootTask() {
		for (int i = mRootTasks.size() - 1; i >= 0; i--) {
			Task task = mRootTasks.get(i);
			if (task.isFocusableAndVisible())
				return task;
		}
		return null;
	}

	static boolean isTopDisplayFocusedRootTask(Task task) {
		return task != null && task == getFocusedRootTask();
	}

	static Task getNextFocusableRootTask(Task currentFocus, boolean ignoreCurrent) {
		for (int i = mRootTasks.size() - 1; i >= 0; i--) {
			Task task = mRootTasks.get(i);
			if (ignoreCurrent && task == currentFocus)
				continue;
			if (!task.isFocusableAndVisible())
				continue;
			return task;
		}
		return null;
	}

	static ActivityRecord topRunningActivity() {
		if (hostHidden)
			return null;
		ActivityRecord topRunning = null;
		Task focusedRootTask = getFocusedRootTask();
		if (focusedRootTask != null)
			topRunning = focusedRootTask.topRunningActivity();
		if (topRunning == null) {
			for (int i = mRootTasks.size() - 1; i >= 0; i--) {
				Task task = mRootTasks.get(i);
				if (task == focusedRootTask || !task.isTopActivityFocusable())
					continue;
				topRunning = task.topRunningActivity();
				if (topRunning != null)
					break;
			}
		}
		return topRunning;
	}

	static Task anyTaskForId(int id) {
		for (Task task : tasksTopFirst())
			if (task.mTaskId == id && !task.isActivityTypeHome())
				return task;
		return null;
	}

	/** A copy that other threads can read, with the task in front first. */
	static ArrayList<Task> tasksTopFirst() {
		synchronized (mRootTasks) {
			ArrayList<Task> tasks = new ArrayList<>(mRootTasks);
			java.util.Collections.reverse(tasks);
			return tasks;
		}
	}

	static ActivityRecord findTask(ActivityRecord r) {
		ComponentName cls = r.intent.getComponent();
		if (r.info.targetActivity != null)
			cls = new ComponentName(r.info.packageName, r.info.targetActivity);
		boolean isDocument = r.intent != null && r.intent.isDocument();
		android.net.Uri documentData = isDocument ? r.intent.getData() : null;
		ActivityRecord idealRecord = null;
		ActivityRecord candidateRecord = null;
		for (int i = mRootTasks.size() - 1; i >= 0; i--) {
			Task task = mRootTasks.get(i);
			if (task.isActivityTypeHome())
				continue;
			ActivityRecord top = task.getTopNonFinishingActivity();
			if (top == null || top.finishing || top.launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE)
				continue;
			Intent taskIntent = task.intent;
			Intent affinityIntent = task.affinityIntent;
			boolean taskIsDocument;
			android.net.Uri taskDocumentData;
			if (taskIntent != null && taskIntent.isDocument()) {
				taskIsDocument = true;
				taskDocumentData = taskIntent.getData();
			} else if (affinityIntent != null && affinityIntent.isDocument()) {
				taskIsDocument = true;
				taskDocumentData = affinityIntent.getData();
			} else {
				taskIsDocument = false;
				taskDocumentData = null;
			}
			if (task.realActivity != null && task.realActivity.compareTo(cls) == 0 && java.util.Objects.equals(documentData, taskDocumentData)) {
				idealRecord = top;
				break;
			} else if (affinityIntent != null && affinityIntent.getComponent() != null && affinityIntent.getComponent().compareTo(cls) == 0
			           && java.util.Objects.equals(documentData, taskDocumentData)) {
				idealRecord = top;
				break;
			} else if (!isDocument && !taskIsDocument && idealRecord == null && candidateRecord == null && task.rootAffinity != null) {
				if (task.rootAffinity.equals(r.taskAffinity))
					candidateRecord = top;
			}
		}
		return idealRecord != null ? idealRecord : candidateRecord;
	}

	static ActivityRecord findActivity(Intent intent, ActivityRecord starting, boolean compareIntentFilters) {
		ComponentName cls = intent.getComponent();
		if (starting.info.targetActivity != null)
			cls = new ComponentName(starting.info.packageName, starting.info.targetActivity);
		for (int i = mRootTasks.size() - 1; i >= 0; i--) {
			Task task = mRootTasks.get(i);
			for (int j = task.mChildren.size() - 1; j >= 0; j--) {
				ActivityRecord r = task.mChildren.get(j);
				if (!r.canBeTopRunning())
					continue;
				if (compareIntentFilters ? r.intent.filterEquals(intent) : r.mActivityComponent.equals(cls))
					return r;
			}
		}
		return null;
	}

	static boolean allPausedActivitiesComplete() {
		for (Task task : mRootTasks) {
			ActivityRecord r = task.getPausingActivity();
			if (r != null && !r.isState(ActivityRecord.State.PAUSED, ActivityRecord.State.STOPPED, ActivityRecord.State.STOPPING)
			    && !r.isState(ActivityRecord.State.FINISHING))
				return false;
		}
		return true;
	}

	static boolean allResumedActivitiesComplete() {
		Task rootTask = getFocusedRootTask();
		if (rootTask != null) {
			ActivityRecord r = rootTask.getResumedActivity();
			if (r != null && !r.isState(ActivityRecord.State.RESUMED))
				return false;
		}
		return true;
	}

	static boolean allResumedActivitiesIdle() {
		Task rootTask = getFocusedRootTask();
		if (rootTask == null || rootTask.isActivityTypeHome() || !rootTask.isFocusableAndVisible())
			return true;
		ActivityRecord resumedActivity = rootTask.getResumedActivity();
		return resumedActivity != null && resumedActivity.idle;
	}

	static boolean allResumedActivitiesVisible() {
		boolean foundResumed = false;
		for (int i = mRootTasks.size() - 1; i >= 0; i--) {
			ActivityRecord r = mRootTasks.get(i).getResumedActivity();
			if (r != null) {
				if (!r.nowVisible)
					return false;
				foundResumed = true;
			}
		}
		return foundResumed;
	}

	static boolean pauseBackTasks(ActivityRecord resuming) {
		int someActivityPaused = 0;
		for (int i = mRootTasks.size() - 1; i >= 0; i--) {
			Task task = mRootTasks.get(i);
			ActivityRecord resumedActivity = task.getResumedActivity();
			if (resumedActivity != null && (task.getVisibility(resuming) != Task.TASK_VISIBILITY_VISIBLE || !task.isTopActivityFocusable())) {
				if (task.startPausingLocked(mUserLeaving, resuming, "pauseBackTasks"))
					someActivityPaused++;
			}
		}
		return someActivityPaused > 0;
	}

	static boolean resumeFocusedTasksTopActivities() {
		return resumeFocusedTasksTopActivities(null, null);
	}

	static boolean resumeFocusedTasksTopActivities(Task targetRootTask, ActivityRecord target) {
		if (hostHidden || !readyToResume())
			return false;
		boolean result = false;
		if (targetRootTask != null && (targetRootTask.isTopRootTaskInDisplayArea() || getFocusedRootTask() == targetRootTask))
			result = targetRootTask.resumeTopActivityUncheckedLocked(target);
		boolean resumedOnDisplay = false;
		for (int i = mRootTasks.size() - 1; i >= 0; i--) {
			Task rootTask = mRootTasks.get(i);
			ActivityRecord topRunningActivity = rootTask.topRunningActivity();
			if (!rootTask.isFocusableAndVisible() || topRunningActivity == null)
				continue;
			if (rootTask == targetRootTask) {
				resumedOnDisplay |= result;
				continue;
			}
			if (isTopRootTask(rootTask) && topRunningActivity.isState(ActivityRecord.State.RESUMED))
				continue;
			resumedOnDisplay |= topRunningActivity.makeActiveIfNeeded(target);
		}
		if (!resumedOnDisplay) {
			Task focusedRoot = getFocusedRootTask();
			if (focusedRoot != null)
				result |= focusedRoot.resumeTopActivityUncheckedLocked(target);
			else if (targetRootTask == null)
				result |= resumeHomeActivity(target);
		}
		return result;
	}

	static boolean resumeHomeActivity(ActivityRecord prev) {
		positionRootTaskAtTop(home);
		if (!hostHidden && RoleManager.isHome()) {
			handler().post(() -> {
				Task focused = getFocusedRootTask();
				if (!hostHidden && (focused == null || focused == home))
					Activity.startHomeActivity();
			});
		}
		windowsChanged();
		handleAppTransitionReady();
		scheduleProcessStoppingAndFinishingActivitiesIfNeeded();
		return false;
	}

	static void ensureActivitiesVisible(ActivityRecord starting) {
		if (mInVisibilityUpdate)
			return;
		mInVisibilityUpdate = true;
		try {
			for (int i = mRootTasks.size() - 1; i >= 0; i--) {
				if (i >= mRootTasks.size())
					continue;
				mRootTasks.get(i).ensureActivitiesVisible(starting);
			}
		} finally {
			mInVisibilityUpdate = false;
		}
	}

	static void updateTopResumedActivityIfNeeded() {
		Task focused = getFocusedRootTask();
		mTopResumedActivity = focused != null ? focused.getResumedActivity() : null;
	}

	static void startSpecificActivity(ActivityRecord r, boolean andResume) {
		mLastActivityStart = SystemClock.uptimeMillis();
		realStartActivityLocked(r, andResume);
	}

	static boolean realStartActivityLocked(ActivityRecord r, boolean andResume) {
		if (!allPausedActivitiesComplete())
			return false;
		r.attached = true;
		ClientTransaction transaction = new ClientTransaction(r);
		transaction.addCallback(ClientTransaction.LaunchActivityItem(andResume ? r.results : null, andResume ? r.newIntents : null, r.takeOptions()));
		if (andResume)
			transaction.setLifecycleStateRequest(ClientTransaction.ResumeActivityItem());
		else
			transaction.setLifecycleStateRequest(ClientTransaction.PauseActivityItem(r.finishing, false, false));
		ClientTransaction.schedule(transaction);
		if (andResume && readyToResume()) {
			r.setState(ActivityRecord.State.RESUMED);
			r.completeResumeLocked();
		} else {
			r.setState(ActivityRecord.State.PAUSED);
		}
		return true;
	}

	// The app transition starts when the opening window draws and ends with the animations of overridePendingTransition.
	static final ArrayList<ActivityRecord> mClosingApps = new ArrayList<>();
	static final int APP_TRANSITION_TIMEOUT = 5 * 1000;

	private static final Runnable appTransitionTimeout = new Runnable() {
		@Override
		public void run() {
			handleAppTransitionReady();
		}
	};

	// AppTransition.isTransitionSet: a window is opening and has not drawn yet.
	static boolean isTransitionSet() {
		for (int i = mRootTasks.size() - 1; i >= 0; i--) {
			for (ActivityRecord r : mRootTasks.get(i).mChildren) {
				if (r.mVisibleRequested && !r.nowVisible && !r.finishing)
					return true;
			}
		}
		return false;
	}

	static void addClosingApp(ActivityRecord r) {
		if (!mClosingApps.contains(r))
			mClosingApps.add(r);
		handler().removeCallbacks(appTransitionTimeout);
		handler().postDelayed(appTransitionTimeout, APP_TRANSITION_TIMEOUT);
	}

	static void handleAppTransitionReady() {
		if (AtlWindowManagerService.getInstance().isAppTransitionRunning())
			return;
		handler().removeCallbacks(appTransitionTimeout);
		if (mClosingApps.isEmpty())
			return;
		mClosingApps.clear();
		scheduleProcessStoppingAndFinishingActivitiesIfNeeded();
	}

	static void onWindowsDrawn(ActivityRecord r) {
		if (!r.isInHistory() || !r.mVisibleRequested)
			return;
		r.nowVisible = true;
		handleAppTransitionReady();
		scheduleProcessStoppingAndFinishingActivitiesIfNeeded();
	}

	private static final Runnable processStoppingAndFinishing = new Runnable() {
		@Override
		public void run() {
			processStoppingAndFinishingActivities(null, false);
			windowsChanged();
		}
	};

	static void scheduleProcessStoppingAndFinishingActivitiesIfNeeded() {
		if (mStoppingActivities.isEmpty() && mFinishingActivities.isEmpty())
			return;
		if (allResumedActivitiesIdle()) {
			scheduleIdle();
			return;
		}
		if (!handler().hasCallbacks(processStoppingAndFinishing) && allResumedActivitiesVisible())
			handler().post(processStoppingAndFinishing);
	}

	static void scheduleIdle() {
		handler().post(new Runnable() {
			@Override
			public void run() {
				activityIdleInternal(null, false, true);
			}
		});
	}

	private static final ArrayList<Runnable> idleTimeouts = new ArrayList<>();
	private static final ArrayList<ActivityRecord> idleTimeoutRecords = new ArrayList<>();

	static void scheduleIdleTimeout(final ActivityRecord next) {
		removeIdleTimeoutForActivity(next);
		Runnable timeout = new Runnable() {
			@Override
			public void run() {
				int index = idleTimeouts.indexOf(this);
				if (index >= 0) {
					idleTimeouts.remove(index);
					idleTimeoutRecords.remove(index);
				}
				activityIdleInternal(next, true, false);
			}
		};
		idleTimeouts.add(timeout);
		idleTimeoutRecords.add(next);
		handler().postDelayed(timeout, IDLE_TIMEOUT);
	}

	static void removeIdleTimeoutForActivity(ActivityRecord r) {
		int index = idleTimeoutRecords.indexOf(r);
		if (index < 0)
			return;
		handler().removeCallbacks(idleTimeouts.remove(index));
		idleTimeoutRecords.remove(index);
	}

	static void activityIdleInternal(ActivityRecord r, boolean fromTimeout, boolean processPausingActivities) {
		if (r != null) {
			removeIdleTimeoutForActivity(r);
			r.idle = true;
		}
		if (allResumedActivitiesIdle())
			ensureActivitiesVisible(null);
		processStoppingAndFinishingActivities(r, processPausingActivities);
		windowsChanged();
	}

	private static void processStoppingAndFinishingActivities(ActivityRecord launchedActivity, boolean processPausingActivities) {
		ArrayList<ActivityRecord> readyToStopActivities = new ArrayList<>();
		for (int i = mStoppingActivities.size() - 1; i >= 0; --i) {
			ActivityRecord s = mStoppingActivities.get(i);
			boolean animating = mClosingApps.contains(s);
			if (!animating) {
				if (!processPausingActivities && s.isState(ActivityRecord.State.PAUSING)) {
					removeIdleTimeoutForActivity(launchedActivity);
					if (launchedActivity != null)
						scheduleIdleTimeout(launchedActivity);
					continue;
				}
				readyToStopActivities.add(s);
				mStoppingActivities.remove(i);
			}
		}
		for (ActivityRecord r : readyToStopActivities) {
			if (r.isInHistory()) {
				if (r.finishing)
					r.destroyIfPossible("idle");
				else
					r.stopIfPossible();
			}
		}
		if (mFinishingActivities.isEmpty())
			return;
		ArrayList<ActivityRecord> finishingActivities = new ArrayList<>(mFinishingActivities);
		mFinishingActivities.clear();
		for (ActivityRecord r : finishingActivities) {
			if (r.isInHistory())
				r.destroyImmediately("finish-idle");
		}
	}

	static void removeTask(Task task, String reason) {
		if (task.mInRemoveTask)
			return;
		task.mInRemoveTask = true;
		try {
			task.performClearTask(reason);
		} finally {
			task.mInRemoveTask = false;
		}
	}

	static Task homeTask() {
		return home;
	}

	// Tizen covers the entire Android display. A move of only the top task to
	// the back can resume another task (for example the browser under a player).
	private static boolean hostHidden;

	static boolean isHostHidden() {
		return hostHidden;
	}

	static void onHostVisibility(boolean visible) {
		if (hostHidden == !visible)
			return;
		hostHidden = !visible;
		AnimationHandler.getInstance().setWindowHidden(hostHidden);
		if (hostHidden) {
			pauseBackTasks(null);
			ensureActivitiesVisible(null);
			handleAppTransitionReady();
			scheduleProcessStoppingAndFinishingActivitiesIfNeeded();
			AtlTvInputManagerService.onAppHidden();
		} else {
			AtlTvInputManagerService.onAppShown();
			resumeFocusedTasksTopActivities();
			ensureActivitiesVisible(null);
			// A noHistory activity ends behind the hidden window. The post lets an intent from another app start its activity first.
			if (topRunningActivity() == null && !RoleManager.isHome()) {
				handler().post(() -> {
					if (!hostHidden && topRunningActivity() == null)
						Activity.startLauncherActivity();
				});
			}
		}
		windowsChanged();
	}

	static void windowsChanged() {
		ActivityRecord current = null;
		ArrayList<IBinder> topFirst = new ArrayList<>();
		boolean appVisible = false;
		Task focused = getFocusedRootTask();
		ActivityRecord top = focused != null ? focused.getResumedActivity() : null;
		if (top != null && top.activity != null && top.lifecycleState == ClientTransaction.ON_RESUME && !top.activity.isFinishing())
			current = top;
		for (int i = mRootTasks.size() - 1; !hostHidden && i >= 0; i--) {
			Task task = mRootTasks.get(i);
			if (task.isActivityTypeHome())
				break;
			if (task.topRunningActivity() != null)
				appVisible = true;
			for (int j = task.mChildren.size() - 1; j >= 0; j--) {
				ActivityRecord r = task.mChildren.get(j);
				if (r.mVisibleRequested)
					topFirst.add(r.appToken);
			}
		}
		ActivityThread.setWindows(top, current, topFirst, appVisible);
	}
}
