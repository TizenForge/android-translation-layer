package android.app;

import static android.content.Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK;
import static android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP;
import static android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT;
import static android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NEW_DOCUMENT;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static android.content.Intent.FLAG_ACTIVITY_NO_USER_ACTION;
import static android.content.Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP;
import static android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT;
import static android.content.Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED;
import static android.content.Intent.FLAG_ACTIVITY_RETAIN_IN_RECENTS;
import static android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP;
import static android.content.Intent.FLAG_ACTIVITY_TASK_ON_HOME;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_INSTANCE;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_INSTANCE_PER_TASK;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_TASK;
import static android.content.pm.ActivityInfo.LAUNCH_SINGLE_TOP;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.util.Slog;

final class ActivityStarter {
	private static final String TAG = "ActivityStarter";

	static final int START_SUCCESS = 0;
	static final int START_RETURN_INTENT_TO_CALLER = 1;
	static final int START_TASK_TO_FRONT = 2;
	static final int START_DELIVERED_TO_TOP = 3;
	static final int START_CLASS_NOT_FOUND = -92;
	static final int START_FORWARD_AND_REQUEST_CONFLICT = -93;

	private ActivityRecord mStartActivity;
	private Intent mIntent;
	private ActivityRecord mSourceRecord;
	private Task mSourceRootTask;
	private int mLaunchFlags;
	private int mLaunchMode;
	private boolean mDoResume;
	private ActivityRecord mNotTop;
	private boolean mAddingToTask;
	private Task mInTask;
	private Task mLaunchTask;
	private Task mReuseTask;
	private ActivityInfo mNewTaskInfo;
	private Intent mNewTaskIntent;
	private Task mTargetRootTask;
	private Task mTargetTask;
	private boolean mMovedToFront;
	private boolean mIntentDelivered;
	private boolean mLaunchTaskBehind;

	int startActivityUnchecked(ActivityRecord r, ActivityRecord sourceRecord, boolean doResume) {
		int result = START_CLASS_NOT_FOUND;
		try {
			result = startActivityInner(r, sourceRecord, doResume);
		} finally {
			handleStartResult(r, result);
			ActivityTaskSupervisor.mUserLeaving = false;
		}
		return result;
	}

	private void handleStartResult(ActivityRecord started, int result) {
		Task currentRootTask = started.getRootTask();
		Task startedActivityRootTask = currentRootTask != null ? currentRootTask : mTargetRootTask;
		if (result >= START_SUCCESS)
			return;
		if (mStartActivity.getRootTask() != null)
			mStartActivity.finishIfPossible("startActivity");
		if (startedActivityRootTask != null && startedActivityRootTask.isAttached() && !startedActivityRootTask.hasChild()
		    && !startedActivityRootTask.isActivityTypeHome())
			startedActivityRootTask.removeIfPossible("handleStartResult");
	}

	int startActivityInner(ActivityRecord r, ActivityRecord sourceRecord, boolean doResume) {
		setInitialState(r, doResume, sourceRecord);
		computeLaunchingTaskFlags();
		computeSourceRootTask();
		mIntent.setFlags(mLaunchFlags);
		Task reusedTask = getReusableTask();
		Task targetTask = reusedTask != null ? reusedTask : computeTargetTask();
		boolean newTask = targetTask == null;
		mTargetTask = targetTask;
		int startResult = isAllowedToStart(r, newTask, targetTask);
		if (startResult != START_SUCCESS)
			return startResult;
		ActivityRecord targetTaskTop = newTask ? null : targetTask.getTopNonFinishingActivity();
		if (targetTaskTop != null) {
			startResult = recycleTask(targetTask, targetTaskTop, reusedTask);
			if (startResult != START_SUCCESS)
				return startResult;
		} else {
			mAddingToTask = true;
		}
		Task topRootTask = ActivityTaskSupervisor.getFocusedRootTask();
		if (topRootTask != null) {
			startResult = deliverToCurrentTopIfNeeded(topRootTask);
			if (startResult != START_SUCCESS)
				return startResult;
		}
		if (mTargetRootTask == null)
			mTargetRootTask = getLaunchRootTask(targetTask);
		if (newTask)
			setNewTask();
		else if (mAddingToTask)
			addOrReparentStartingActivity(targetTask, "adding to task");
		if (mDoResume)
			mTargetRootTask.getRootTask().moveToFront("reuseOrNewTask", targetTask);
		mTargetRootTask.mLastPausedActivity = null;
		mTargetRootTask.startActivityLocked(mStartActivity, newTask);
		if (mDoResume) {
			if (!mTargetRootTask.isTopActivityFocusable()) {
				ActivityTaskSupervisor.ensureActivitiesVisible(null);
			} else {
				if (mTargetRootTask.isTopActivityFocusable() && !ActivityTaskSupervisor.isTopDisplayFocusedRootTask(mTargetRootTask))
					mTargetRootTask.moveToFront("startActivityInner");
				ActivityTaskSupervisor.resumeFocusedTasksTopActivities(mTargetRootTask, mStartActivity);
			}
		}
		return START_SUCCESS;
	}

	private Task computeTargetTask() {
		if (mStartActivity.resultTo == null && mInTask == null && !mAddingToTask && (mLaunchFlags & FLAG_ACTIVITY_NEW_TASK) != 0) {
			return null;
		} else if (mSourceRecord != null) {
			return mSourceRecord.getTask();
		} else if (mInTask != null) {
			return mInTask;
		} else {
			Task rootTask = ActivityTaskSupervisor.getFocusedRootTask();
			ActivityRecord top = rootTask != null ? rootTask.getTopNonFinishingActivity() : null;
			if (top != null)
				return top.getTask();
		}
		return null;
	}

	private int isAllowedToStart(ActivityRecord r, boolean newTask, Task targetTask) {
		if (mStartActivity.info.packageName == null) {
			if (mStartActivity.resultTo != null)
				mStartActivity.resultTo.sendResult(mStartActivity.resultWho, mStartActivity.requestCode, Activity.RESULT_CANCELED, null);
			return START_CLASS_NOT_FOUND;
		}
		return START_SUCCESS;
	}

	int recycleTask(Task targetTask, ActivityRecord targetTaskTop, Task reusedTask) {
		if (reusedTask != null) {
			if (targetTask.intent == null) {
				targetTask.setIntent(mStartActivity);
			} else {
				boolean taskOnHome = (mStartActivity.intent.getFlags() & FLAG_ACTIVITY_TASK_ON_HOME) != 0;
				if (taskOnHome)
					targetTask.intent.addFlags(FLAG_ACTIVITY_TASK_ON_HOME);
				else
					targetTask.intent.removeFlags(FLAG_ACTIVITY_TASK_ON_HOME);
			}
		}
		setTargetRootTaskIfNeeded(targetTaskTop);
		complyActivityFlags(targetTask, reusedTask != null ? reusedTask.getTopNonFinishingActivity() : null);
		if (mAddingToTask)
			return START_SUCCESS;
		targetTaskTop = targetTaskTop.finishing ? targetTask.getTopNonFinishingActivity() : targetTaskTop;
		if (!mMovedToFront && mDoResume)
			mTargetRootTask.moveToFront("intentActivityFound");
		resumeTargetRootTaskIfNeeded();
		return mMovedToFront ? START_TASK_TO_FRONT : START_DELIVERED_TO_TOP;
	}

	private int deliverToCurrentTopIfNeeded(Task topRootTask) {
		ActivityRecord top = topRootTask.topRunningNonDelayedActivityLocked(mNotTop);
		boolean dontStart = top != null && top.mActivityComponent.equals(mStartActivity.mActivityComponent)
		                    && top.attachedToProcess()
		                    && ((mLaunchFlags & FLAG_ACTIVITY_SINGLE_TOP) != 0 || LAUNCH_SINGLE_TOP == mLaunchMode);
		if (!dontStart)
			return START_SUCCESS;
		topRootTask.mLastPausedActivity = null;
		if (mDoResume)
			ActivityTaskSupervisor.resumeFocusedTasksTopActivities();
		if (mStartActivity.resultTo != null) {
			mStartActivity.resultTo.sendResult(mStartActivity.resultWho, mStartActivity.requestCode, Activity.RESULT_CANCELED, null);
			mStartActivity.resultTo = null;
		}
		deliverNewIntent(top);
		return START_DELIVERED_TO_TOP;
	}

	private void complyActivityFlags(Task targetTask, ActivityRecord reusedActivity) {
		ActivityRecord targetTaskTop = targetTask.getTopNonFinishingActivity();
		boolean resetTask = reusedActivity != null && (mLaunchFlags & FLAG_ACTIVITY_RESET_TASK_IF_NEEDED) != 0;
		if ((mLaunchFlags & (FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK)) == (FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK)) {
			targetTask.performClearTaskLocked();
			targetTask.setIntent(mStartActivity);
			mAddingToTask = true;
		} else if ((mLaunchFlags & FLAG_ACTIVITY_CLEAR_TOP) != 0 || isDocumentLaunchesIntoExisting(mLaunchFlags)
		           || isLaunchModeOneOf(LAUNCH_SINGLE_INSTANCE, LAUNCH_SINGLE_TASK, LAUNCH_SINGLE_INSTANCE_PER_TASK)) {
			ActivityRecord top = targetTask.performClearTaskForReuseLocked(mStartActivity, mLaunchFlags);
			if (top != null) {
				if (top.isRootOfTask())
					top.getTask().setIntent(mStartActivity);
				deliverNewIntent(top);
			} else {
				mAddingToTask = true;
				if (!targetTask.isAttached()) {
					mTargetRootTask = targetTask;
					ActivityTaskSupervisor.addRootTask(targetTask, true);
				}
			}
		} else if ((mLaunchFlags & FLAG_ACTIVITY_CLEAR_TOP) == 0 && !mAddingToTask && (mLaunchFlags & FLAG_ACTIVITY_REORDER_TO_FRONT) != 0) {
			ActivityRecord act = targetTask.findActivityInHistory(mStartActivity.mActivityComponent);
			if (act != null) {
				Task task = act.getTask();
				task.moveActivityToFrontLocked(act);
				deliverNewIntent(act);
				mTargetRootTask.mLastPausedActivity = null;
			} else {
				mAddingToTask = true;
			}
		} else if (mStartActivity.mActivityComponent.equals(targetTask.realActivity)) {
			if (targetTask == mInTask) {
			} else if (((mLaunchFlags & FLAG_ACTIVITY_SINGLE_TOP) != 0 || LAUNCH_SINGLE_TOP == mLaunchMode)
			           && targetTaskTop.mActivityComponent.equals(mStartActivity.mActivityComponent) && mStartActivity.resultTo == null) {
				if (targetTaskTop.isRootOfTask())
					targetTaskTop.getTask().setIntent(mStartActivity);
				deliverNewIntent(targetTaskTop);
			} else if (!targetTask.isSameIntentFilter(mStartActivity)) {
				mAddingToTask = true;
			} else if (reusedActivity == null) {
				mAddingToTask = true;
			}
		} else if (!resetTask) {
			mAddingToTask = true;
		} else if (!targetTask.rootWasReset) {
			targetTask.setIntent(mStartActivity);
		}
	}

	private void setInitialState(ActivityRecord r, boolean doResume, ActivityRecord sourceRecord) {
		mStartActivity = r;
		mIntent = r.intent;
		mSourceRecord = sourceRecord;
		mLaunchMode = r.launchMode;
		mLaunchFlags = adjustLaunchFlagsToDocumentMode(r, LAUNCH_SINGLE_INSTANCE == mLaunchMode, LAUNCH_SINGLE_TASK == mLaunchMode, mIntent.getFlags());
		mLaunchTaskBehind = false;
		if (mLaunchMode == LAUNCH_SINGLE_INSTANCE_PER_TASK)
			mLaunchFlags |= FLAG_ACTIVITY_NEW_TASK;
		sendNewTaskResultRequestIfNeeded();
		if ((mLaunchFlags & FLAG_ACTIVITY_NEW_DOCUMENT) != 0 && r.resultTo == null)
			mLaunchFlags |= FLAG_ACTIVITY_NEW_TASK;
		if ((mLaunchFlags & FLAG_ACTIVITY_NEW_TASK) != 0) {
			if (r.info.documentLaunchMode == ActivityInfo.DOCUMENT_LAUNCH_ALWAYS)
				mLaunchFlags |= FLAG_ACTIVITY_MULTIPLE_TASK;
		}
		ActivityTaskSupervisor.mUserLeaving = (mLaunchFlags & FLAG_ACTIVITY_NO_USER_ACTION) == 0;
		mDoResume = doResume;
		if (!doResume) {
			r.delayedResume = true;
			mDoResume = false;
		}
		mNotTop = (mLaunchFlags & FLAG_ACTIVITY_PREVIOUS_IS_TOP) != 0 ? sourceRecord : null;
		ActivityOptions options = r.mPendingOptions;
		mLaunchTask = options != null && options.getLaunchTaskId() != -1 ? ActivityTaskSupervisor.anyTaskForId(options.getLaunchTaskId()) : null;
		mInTask = sourceRecord == null ? mLaunchTask : null;
	}

	private void sendNewTaskResultRequestIfNeeded() {
		if (mStartActivity.resultTo != null && (mLaunchFlags & FLAG_ACTIVITY_NEW_TASK) != 0) {
			Slog.w(TAG, "Activity is launching as a new task, so cancelling activity result.");
			mStartActivity.resultTo.sendResult(mStartActivity.resultWho, mStartActivity.requestCode, Activity.RESULT_CANCELED, null);
			mStartActivity.resultTo = null;
		}
	}

	private void computeLaunchingTaskFlags() {
		if (mInTask != null) {
			ActivityRecord root = mInTask.getRootActivity();
			if (isLaunchModeOneOf(LAUNCH_SINGLE_INSTANCE, LAUNCH_SINGLE_TASK)) {
				if (!mInTask.getBaseIntent().getComponent().equals(mStartActivity.intent.getComponent()))
					throw new IllegalArgumentException("Trying to launch singleInstance/Task " + mStartActivity + " into different task " + mInTask);
				if (root != null)
					throw new IllegalArgumentException("Caller with mInTask " + mInTask + " has root " + root + " but target is singleInstance/Task");
			}
			mAddingToTask = root == null || (mLaunchFlags & FLAG_ACTIVITY_NEW_TASK) == 0;
			mReuseTask = mInTask;
		} else {
			if (mSourceRecord == null) {
				if ((mLaunchFlags & FLAG_ACTIVITY_NEW_TASK) == 0 && mInTask == null) {
					Slog.w(TAG, "startActivity called from non-Activity context; forcing Intent.FLAG_ACTIVITY_NEW_TASK for: " + mIntent);
					mLaunchFlags |= FLAG_ACTIVITY_NEW_TASK;
				}
			} else if (mSourceRecord.launchMode == LAUNCH_SINGLE_INSTANCE) {
				mLaunchFlags |= FLAG_ACTIVITY_NEW_TASK;
			} else if (isLaunchModeOneOf(LAUNCH_SINGLE_INSTANCE, LAUNCH_SINGLE_TASK)) {
				mLaunchFlags |= FLAG_ACTIVITY_NEW_TASK;
			}
		}
	}

	private void computeSourceRootTask() {
		if (mSourceRecord == null) {
			mSourceRootTask = null;
			return;
		}
		if (!mSourceRecord.finishing) {
			mSourceRootTask = mSourceRecord.getRootTask();
			return;
		}
		if ((mLaunchFlags & FLAG_ACTIVITY_NEW_TASK) == 0) {
			Slog.w(TAG, "startActivity called from finishing " + mSourceRecord + "; forcing Intent.FLAG_ACTIVITY_NEW_TASK for: " + mIntent);
			mLaunchFlags |= FLAG_ACTIVITY_NEW_TASK;
			mNewTaskInfo = mSourceRecord.info;
			Task sourceTask = mSourceRecord.getTask();
			mNewTaskIntent = sourceTask != null ? sourceTask.intent : null;
		}
		mSourceRecord = null;
		mSourceRootTask = null;
	}

	private Task getReusableTask() {
		if (mLaunchTask != null && mInTask == null)
			return mLaunchTask;
		boolean putIntoExistingTask = ((mLaunchFlags & FLAG_ACTIVITY_NEW_TASK) != 0 && (mLaunchFlags & FLAG_ACTIVITY_MULTIPLE_TASK) == 0)
		                              || isLaunchModeOneOf(LAUNCH_SINGLE_INSTANCE, LAUNCH_SINGLE_TASK);
		putIntoExistingTask &= mInTask == null && mStartActivity.resultTo == null;
		ActivityRecord intentActivity = null;
		if (putIntoExistingTask) {
			if (LAUNCH_SINGLE_INSTANCE == mLaunchMode)
				intentActivity = ActivityTaskSupervisor.findActivity(mIntent, mStartActivity, false);
			else if ((mLaunchFlags & FLAG_ACTIVITY_LAUNCH_ADJACENT) != 0)
				intentActivity = ActivityTaskSupervisor.findActivity(mIntent, mStartActivity, !(LAUNCH_SINGLE_TASK == mLaunchMode));
			else
				intentActivity = ActivityTaskSupervisor.findTask(mStartActivity);
		}
		if (intentActivity != null && mLaunchMode == LAUNCH_SINGLE_INSTANCE_PER_TASK
		    && !intentActivity.getTask().getRootActivity().mActivityComponent.equals(mStartActivity.mActivityComponent))
			intentActivity = null;
		return intentActivity != null ? intentActivity.getTask() : null;
	}

	private void setTargetRootTaskIfNeeded(ActivityRecord intentActivity) {
		mTargetRootTask = intentActivity.getRootTask();
		mTargetRootTask.mLastPausedActivity = null;
		Task intentTask = intentActivity.getTask();
		Task focusRootTask = ActivityTaskSupervisor.getFocusedRootTask();
		ActivityRecord curTop = focusRootTask == null ? null : focusRootTask.topRunningNonDelayedActivityLocked(mNotTop);
		Task topTask = curTop != null ? curTop.getTask() : null;
		boolean differentTopTask = topTask != intentTask || (focusRootTask != null && topTask != focusRootTask);
		if (differentTopTask) {
			mStartActivity.intent.addFlags(FLAG_ACTIVITY_BROUGHT_TO_FRONT);
			if (mSourceRecord == null || (mSourceRootTask.getTopNonFinishingActivity() != null
			                              && mSourceRootTask.getTopNonFinishingActivity().getTask() == mSourceRecord.getTask())) {
				boolean wasTopOfVisibleRootTask = intentActivity.mVisibleRequested && intentActivity == mTargetRootTask.topRunningActivity();
				mTargetRootTask.moveTaskToFront(intentTask, true, "bringingFoundTaskToFront");
				mMovedToFront = !wasTopOfVisibleRootTask;
			}
		}
		mTargetRootTask = intentActivity.getRootTask();
	}

	private void resumeTargetRootTaskIfNeeded() {
		if (mDoResume) {
			if (mTargetRootTask.isFocusable())
				ActivityTaskSupervisor.resumeFocusedTasksTopActivities(mTargetRootTask, null);
			else
				ActivityTaskSupervisor.ensureActivitiesVisible(null);
		}
	}

	private void setNewTask() {
		boolean toTop = !mLaunchTaskBehind;
		Task task = ActivityTaskSupervisor.createRootTask(mNewTaskInfo != null ? mNewTaskInfo : mStartActivity.info,
		                                                  mNewTaskIntent != null ? mNewTaskIntent : mIntent, toTop);
		mTargetRootTask = task;
		addOrReparentStartingActivity(task, "setTaskFromReuseOrCreateNewTask");
	}

	private void deliverNewIntent(ActivityRecord activity) {
		if (mIntentDelivered)
			return;
		activity.deliverNewIntentLocked(mStartActivity.intent);
		mIntentDelivered = true;
	}

	private void addOrReparentStartingActivity(Task parent, String reason) {
		if (mStartActivity.getTask() == null || mStartActivity.getTask() == parent) {
			parent.addChild(mStartActivity);
		} else {
			mStartActivity.getTask().removeChild(mStartActivity, reason);
			parent.addChild(mStartActivity);
		}
	}

	private int adjustLaunchFlagsToDocumentMode(ActivityRecord r, boolean launchSingleInstance, boolean launchSingleTask, int launchFlags) {
		if ((launchFlags & FLAG_ACTIVITY_NEW_DOCUMENT) != 0 && (launchSingleInstance || launchSingleTask)) {
			Slog.i(TAG, "Ignoring FLAG_ACTIVITY_NEW_DOCUMENT, launchMode is \"singleInstance\" or \"singleTask\"");
			launchFlags &= ~(FLAG_ACTIVITY_NEW_DOCUMENT | FLAG_ACTIVITY_MULTIPLE_TASK);
		} else {
			switch (r.info.documentLaunchMode) {
				case ActivityInfo.DOCUMENT_LAUNCH_NONE:
					break;
				case ActivityInfo.DOCUMENT_LAUNCH_INTO_EXISTING:
					launchFlags |= FLAG_ACTIVITY_NEW_DOCUMENT;
					break;
				case ActivityInfo.DOCUMENT_LAUNCH_ALWAYS:
					launchFlags |= FLAG_ACTIVITY_NEW_DOCUMENT;
					break;
				case ActivityInfo.DOCUMENT_LAUNCH_NEVER:
					if (mLaunchMode == LAUNCH_SINGLE_INSTANCE_PER_TASK) {
						if ((launchFlags & FLAG_ACTIVITY_NEW_DOCUMENT) != 0)
							launchFlags &= ~(FLAG_ACTIVITY_NEW_DOCUMENT | FLAG_ACTIVITY_MULTIPLE_TASK);
					} else {
						launchFlags &= ~(FLAG_ACTIVITY_NEW_DOCUMENT | FLAG_ACTIVITY_MULTIPLE_TASK);
					}
					break;
			}
		}
		return launchFlags;
	}

	private Task getLaunchRootTask(Task task) {
		if (mReuseTask != null)
			return mReuseTask.getRootTask();
		return task;
	}

	private boolean isLaunchModeOneOf(int mode1, int mode2) {
		return mode1 == mLaunchMode || mode2 == mLaunchMode;
	}

	private boolean isLaunchModeOneOf(int mode1, int mode2, int mode3) {
		return mode1 == mLaunchMode || mode2 == mLaunchMode || mode3 == mLaunchMode;
	}

	static boolean isDocumentLaunchesIntoExisting(int flags) {
		return (flags & FLAG_ACTIVITY_NEW_DOCUMENT) != 0 && (flags & FLAG_ACTIVITY_MULTIPLE_TASK) == 0;
	}
}
