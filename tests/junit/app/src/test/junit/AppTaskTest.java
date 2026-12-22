package test.junit;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import java.util.List;

public class AppTaskTest extends ActivityCase {
	private ActivityManager manager;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
	}

	private ActivityManager.AppTask task(Activity activity) {
		for (ActivityManager.AppTask task : manager.getAppTasks()) {
			if (task.getTaskInfo().taskId == activity.getTaskId())
				return task;
		}
		return null;
	}

	public void testTaskInfoNamesTheActivities() {
		LogActivity root = launch(LogActivity.class, "root");
		startFrom(root, LogActivity.intent(context, ActivityResultTest.RootActivity.class, "top"));
		awaitLog("top", CREATED);
		ActivityManager.RecentTaskInfo info = task(root).getTaskInfo();
		assertEquals(2, info.numActivities);
		assertEquals(LogActivity.class.getName(), info.baseActivity.getClassName());
		assertEquals(ActivityResultTest.RootActivity.class.getName(), info.topActivity.getClassName());
		List<ActivityManager.RunningTaskInfo> running = manager.getRunningTasks(1);
		assertEquals(root.getTaskId(), running.get(0).taskId);
		assertEquals(info.topActivity, running.get(0).topActivity);
	}

	public void testMoveToFrontResumesTheTask() {
		LogActivity first = launch(LogActivity.class, "first");
		launch(LogActivity.class, "second");
		awaitLog("first", CREATED + ",pause,stop,save");
		clearLog("first");
		task(first).moveToFront();
		awaitLog("first", "restart,start,resume");
	}

	public void testFinishAndRemoveTaskFinishesAll() {
		LogActivity root = launch(LogActivity.class, "root");
		startFrom(root, LogActivity.intent(context, LogActivity.class, "top"));
		awaitLog("top", CREATED);
		awaitLog("root", CREATED + ",pause,stop,save");
		task(root).finishAndRemoveTask();
		awaitLog("top", CREATED + ",pause,stop,destroy");
		awaitLog("root", CREATED + ",pause,stop,save,destroy");
	}

	public void testNavigateUpGoesBackToTheParent() {
		LogActivity root = launch(LogActivity.class, "root");
		startFrom(root, LogActivity.intent(context, ActivityResultTest.RootActivity.class, "top"));
		awaitLog("top", CREATED);
		awaitLog("root", CREATED + ",pause,stop,save");
		clearLog("root");
		final LogActivity top = LogActivity.last("top");
		final boolean[] found = new boolean[1];
		final Intent up = LogActivity.intent(context, LogActivity.class, "root").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("n", 4);
		onMain(new Runnable() {
			@Override
			public void run() {
				found[0] = top.navigateUpTo(up);
			}
		});
		assertTrue(found[0]);
		awaitLog("root", "restart,start,newIntent:4,resume");
		awaitLog("top", CREATED + ",pause,stop,destroy");
	}
}
