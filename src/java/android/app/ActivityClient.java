package android.app;

import android.atl.AtlLoadedApp;
import android.atl.AtlRestart;
import android.atl.AtlSystemActivities;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageParser;
import android.os.Bundle;
import android.os.Looper;
import android.util.Slog;
import java.util.ArrayList;
import java.util.Objects;

final class ActivityClient {
	private static final String TAG = "ActivityClient";

	static final int INVALID_TASK_ID = -1;

	/** The main activity that waits for the end of the TV start. An earlier start of it joins this start. */
	static String heldClass;

	/** The record that startActivities started last. It is the source of the next activity. */
	private static final ThreadLocal<ActivityRecord[]> sequence = new ThreadLocal<>();

	private ActivityClient() {}

	static void beginSequence() {
		sequence.set(new ActivityRecord[1]);
	}

	static void endSequence() {
		sequence.remove();
	}

	/** The sequence of this thread, or null outside startActivities. */
	static ActivityRecord[] currentSequence() {
		return sequence.get();
	}

	private static void checkThread() {
		if (Looper.myLooper() != Looper.getMainLooper())
			throw new IllegalStateException("The activity task manager runs on the main thread");
	}

	static PackageParser.Activity activityFor(String className) {
		for (PackageParser.Activity a : AtlLoadedApp.getPrimaryApplication().pkg.activities)
			if (a.className.equals(className))
				return a;
		return null;
	}

	static int startActivity(Activity caller, Intent intent, String className, String resultWho, int requestCode, int sourceType) {
		return startActivity(caller, intent, className, resultWho, requestCode, sourceType, (ActivityOptions)null);
	}

	static int startActivity(Activity caller, Intent intent, String className, String resultWho, int requestCode, int sourceType, ActivityOptions options) {
		return startActivity(caller, intent, className, resultWho, requestCode, sourceType, options, null);
	}

	static int startActivity(Activity caller, Intent intent, String className, String resultWho, int requestCode, int sourceType, ActivityOptions options, ActivityRecord[] sequence) {
		return startActivity(caller, intent, className, resultWho, requestCode, sourceType, AtlLoadedApp.getPrimaryApplication().pkg.packageName, options, sequence);
	}

	private static int startActivity(Activity caller, Intent intent, String className, String resultWho, int requestCode, int sourceType, String callingPackage, ActivityOptions options, ActivityRecord[] sequence) {
		checkThread();
		if (AtlRestart.keep(intent, className))
			return ActivityStarter.START_SUCCESS;
		if (className != null && className.equals(heldClass))
			return ActivityStarter.START_SUCCESS;
		ActivityRecord sourceRecord = sequence != null && sequence[0] != null ? sequence[0] : caller != null ? caller.token : null;
		if (sourceRecord != null && !sourceRecord.isInHistory())
			sourceRecord = null;
		ActivityRecord resultRecord = null;
		if (sourceRecord != null && requestCode >= 0 && !sourceRecord.finishing)
			resultRecord = sourceRecord;
		int launchFlags = intent.getFlags();
		if ((launchFlags & Intent.FLAG_ACTIVITY_FORWARD_RESULT) != 0 && sourceRecord != null) {
			if (requestCode >= 0)
				return ActivityStarter.START_FORWARD_AND_REQUEST_CONFLICT;
			resultRecord = sourceRecord.resultTo;
			if (resultRecord != null && !resultRecord.isInRootTaskLocked())
				resultRecord = null;
			resultWho = sourceRecord.resultWho;
			requestCode = sourceRecord.requestCode;
			sourceRecord.resultTo = null;
			if (resultRecord != null)
				resultRecord.removeResultsLocked(sourceRecord, resultWho, requestCode);
		}
		String packageName = AtlLoadedApp.getPrimaryApplication().pkg.packageName;
		PackageParser.Activity parsed = activityFor(className);
		ActivityInfo info;
		if (parsed != null) {
			info = parsed.info;
		} else {
			info = new ActivityInfo();
			info.name = className;
			info.packageName = packageName;
			info.taskAffinity = packageName;
			info.applicationInfo = AtlLoadedApp.getPrimaryApplication().pkg.applicationInfo;
			if (AtlSystemActivities.isTranslucent(className, intent))
				info.theme = android.R.style.Theme_Translucent_NoTitleBar;
		}
		ComponentName component = new ComponentName(packageName, className);
		Intent launchIntent = new Intent(intent);
		launchIntent.setComponent(intent.getComponent() != null ? intent.getComponent() : component);
		ActivityRecord r = new ActivityRecord(info, component, className, launchIntent, callingPackage, sourceType, options);
		if (sequence != null)
			sequence[0] = r;
		r.resultTo = resultRecord;
		r.resultWho = resultWho;
		r.requestCode = requestCode;
		return new ActivityStarter().startActivityUnchecked(r, sourceRecord, true);
	}

	static void startMainActivity(Intent intent, String className, int sourceType) {
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		startActivity(null, intent, className, null, -1, sourceType, null, null, null);
	}

	static boolean finishActivity(ActivityRecord r, int resultCode, Intent resultData, int finishTask) {
		checkThread();
		if (r == null || !r.isInHistory())
			return true;
		Task tr = r.getTask();
		ActivityRecord rootR = tr.getRootActivity();
		if (rootR == null)
			Slog.w(TAG, "Finishing task with all activities already finished");
		boolean res;
		boolean finishWithRootActivity = finishTask == Activity.FINISH_TASK_WITH_ROOT_ACTIVITY;
		if (finishTask == Activity.FINISH_TASK_WITH_ACTIVITY || (finishWithRootActivity && r == rootR)) {
			ActivityTaskSupervisor.removeTask(tr, "finish-activity");
			res = true;
		} else {
			r.finishIfPossible(resultCode, resultData, "app-request");
			res = r.finishing;
			if (!res)
				Slog.i(TAG, "Failed to finish by app-request");
		}
		return res;
	}

	static boolean shouldUpRecreateTask(ActivityRecord r, String destAffinity) {
		checkThread();
		if (r == null || !r.isInHistory())
			return false;
		Task task = r.getTask();
		if (task.affinity == null || !task.affinity.equals(destAffinity))
			return true;
		if (!r.isRootOfTask())
			return false;
		if (!task.getBaseIntent().isDocument())
			return true;
		int below = ActivityTaskSupervisor.mRootTasks.indexOf(task) - 1;
		return below >= 0 && !task.affinity.equals(ActivityTaskSupervisor.mRootTasks.get(below).affinity);
	}

	/** Finishes the activities above the destination. False when the destination is not in the task. */
	static boolean navigateUpTo(ActivityRecord r, Intent destIntent, int resultCode, Intent resultData) {
		checkThread();
		if (r == null || !r.isInHistory())
			return false;
		Task task = r.getTask();
		int index = task.mChildren.indexOf(r);
		ActivityRecord parent = index > 0 ? task.mChildren.get(index - 1) : null;
		boolean foundParentInTask = false;
		for (int i = index - 1; i >= 0 && !foundParentInTask; i--) {
			if (task.mChildren.get(i).mActivityComponent.equals(destIntent.getComponent())) {
				parent = task.mChildren.get(i);
				foundParentInTask = true;
			}
		}
		for (int i = index; i >= 0 && i < task.mChildren.size() && task.mChildren.get(i) != parent; i--) {
			task.mChildren.get(i).finishIfPossible(resultCode, resultData, "navigate-up");
			resultCode = Activity.RESULT_CANCELED;
			resultData = null;
		}
		if (parent == null || !foundParentInTask)
			return false;
		if (parent.launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE || parent.launchMode == ActivityInfo.LAUNCH_SINGLE_TASK
		    || parent.launchMode == ActivityInfo.LAUNCH_SINGLE_TOP || (destIntent.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0) {
			parent.deliverNewIntentLocked(destIntent);
			return true;
		}
		int result = startActivity(parent.activity, destIntent, parent.className, null, -1, ActivityRecord.LAUNCH_SOURCE_TYPE_APPLICATION);
		parent.finishIfPossible(resultCode, resultData, "navigate-top");
		return result == ActivityStarter.START_SUCCESS;
	}

	static void finishSubActivity(ActivityRecord r, String resultWho, int requestCode) {
		checkThread();
		if (r == null || !r.isInHistory())
			return;
		r.getRootTask().finishSubActivity(r, resultWho, requestCode);
	}

	static boolean finishActivityAffinity(ActivityRecord r) {
		checkThread();
		if (r == null || !r.isInHistory())
			return false;
		Task task = r.getTask();
		ArrayList<ActivityRecord> below = task.topToBottom();
		for (int i = below.indexOf(r); i >= 0 && i < below.size(); i++) {
			ActivityRecord other = below.get(i);
			if (!Objects.equals(other.taskAffinity, r.taskAffinity))
				break;
			other.finishIfPossible("request-affinity");
		}
		return true;
	}

	static int getTaskForActivity(ActivityRecord r, boolean onlyRoot) {
		if (r == null || !r.isInRootTaskLocked())
			return INVALID_TASK_ID;
		Task task = r.task;
		if (onlyRoot) {
			ActivityRecord root = task.getRootActivity(false, true);
			if (task.mChildren.indexOf(r) > task.mChildren.indexOf(root))
				return INVALID_TASK_ID;
		}
		return task.mTaskId;
	}

	static boolean moveActivityTaskToBack(ActivityRecord r, boolean nonRoot) {
		checkThread();
		int taskId = getTaskForActivity(r, !nonRoot);
		Task task = ActivityTaskSupervisor.anyTaskForId(taskId);
		if (task == null)
			return false;
		boolean moved = r.getRootTask().moveTaskToBack(task);
		ActivityTaskSupervisor.windowsChanged();
		return moved;
	}

	static void onBackPressedOnTaskRoot(ActivityRecord r) {
		checkThread();
		if (r == null || !r.isInRootTaskLocked())
			return;
		Intent baseIntent = r.getTask().getBaseIntent();
		boolean activityIsBaseActivity = baseIntent != null && r.mActivityComponent.equals(baseIntent.getComponent());
		Intent baseActivityIntent = activityIsBaseActivity ? r.intent : null;
		boolean launchedFromHome = r.isLaunchSourceType(ActivityRecord.LAUNCH_SOURCE_TYPE_HOME);
		if (baseActivityIntent != null && ((launchedFromHome && isMainIntent(baseActivityIntent)) || isLauncherActivity(baseActivityIntent.getComponent()))) {
			moveActivityTaskToBack(r, false);
			return;
		}
		final Activity activity = r.activity;
		ActivityTaskSupervisor.handler().post(new Runnable() {
			@Override
			public void run() {
				if (activity != null)
					activity.finishAfterTransition();
			}
		});
	}

	static boolean isMainIntent(Intent intent) {
		return Intent.ACTION_MAIN.equals(intent.getAction()) && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
		    && intent.getCategories().size() == 1 && intent.getData() == null && intent.getType() == null;
	}

	private static boolean isLauncherActivity(ComponentName activity) {
		AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
		if (!app.pkg.packageName.equals(activity.getPackageName()))
			return false;
		for (PackageParser.Activity a : app.pkg.activities) {
			if (!a.className.equals(activity.getClassName()))
				continue;
			for (PackageParser.IntentInfo filter : a.intents)
				if (filter.hasAction(Intent.ACTION_MAIN) && filter.hasCategory(Intent.CATEGORY_LAUNCHER))
					return true;
		}
		return false;
	}

	static boolean isTopOfTask(ActivityRecord r) {
		return r != null && r.isInRootTaskLocked() && r.getTask().getTopNonFinishingActivity() == r;
	}

	static boolean convertFromTranslucent(ActivityRecord r) {
		checkThread();
		return r != null && r.isInRootTaskLocked() && r.setOccludesParent(true);
	}

	static boolean convertToTranslucent(ActivityRecord r, ActivityOptions options) {
		checkThread();
		if (r == null || !r.isInRootTaskLocked())
			return false;
		ActivityRecord under = r.getTask().getActivityBelow(r);
		if (under != null)
			under.returningOptions = options;
		return r.setOccludesParent(false);
	}

	static ComponentName getCallingActivity(ActivityRecord r) {
		return r != null && r.resultTo != null ? r.resultTo.intent.getComponent() : null;
	}

	static String getCallingPackage(ActivityRecord r) {
		return r != null && r.resultTo != null ? r.resultTo.info.packageName : null;
	}

	static void activityIdle(ActivityRecord r) {
		ActivityTaskSupervisor.activityIdleInternal(r, false, false);
	}

	static void activityResumed(ActivityRecord r) {
		ActivityTaskSupervisor.windowsChanged();
	}

	static void activityPaused(ActivityRecord r) {
		r.activityPaused();
	}

	static void activityStopped(ActivityRecord r, Bundle icicle) {
		r.activityStopped(icicle);
	}

	static void activityDestroyed(ActivityRecord r) {
		r.destroyed("activityDestroyed");
	}

	static boolean willActivityBeVisible(ActivityRecord r) {
		if (r.task == null)
			return false;
		for (int i = r.task.mChildren.size() - 1; i > r.task.mChildren.indexOf(r); i--) {
			ActivityRecord above = r.task.mChildren.get(i);
			if (!above.finishing && above.occludesParent())
				return false;
		}
		return !r.finishing;
	}
}
