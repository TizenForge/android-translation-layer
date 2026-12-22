package test.junit;

import android.content.Intent;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import java.util.ArrayList;

public abstract class TaskCase extends InstrumentationTestCase {
	@Override
	protected void setUp() throws Exception {
		super.setUp();
		TaskActivity.reset();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), TaskActivity.Root.class);
		getInstrumentation().startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
		awaitEvents("Root1.create:0,Root1.start,Root1.resume:0");
	}

	@Override
	protected void tearDown() throws Exception {
		onMain(new Runnable() {
			@Override
			public void run() {
				for (TaskActivity activity : new ArrayList<TaskActivity>(TaskActivity.live.values()))
					activity.finish();
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return TaskActivity.live.isEmpty();
			}
		}.await();
		super.tearDown();
	}

	void onMain(Runnable action) {
		getInstrumentation().runOnMainSync(action);
	}

	void awaitEvents(String expected) {
		TaskActivity.events.await(expected);
		TaskActivity.events.clear();
	}

	TaskActivity at(String name) {
		TaskActivity activity = TaskActivity.live.get(name);
		assertNotNull(name, activity);
		return activity;
	}

	void start(Class<? extends TaskActivity> type, int number) {
		start(type, number, 0);
	}

	void start(final Class<? extends TaskActivity> type, final int number, final int flags) {
		onMain(new Runnable() {
			@Override
			public void run() {
				TaskActivity.top.startActivity(new Intent(TaskActivity.top, type).putExtra("n", number).addFlags(flags));
			}
		});
	}

	void startForResult(final Class<? extends TaskActivity> type, final int number, final int flags) {
		onMain(new Runnable() {
			@Override
			public void run() {
				TaskActivity.top.startActivityForResult(new Intent(TaskActivity.top, type).putExtra("n", number).addFlags(flags), number);
			}
		});
	}

	void startStandardOn(String below, String name, int number) {
		start(TaskActivity.Standard.class, number);
		awaitEvents(opened(below, name, number));
	}

	static String opened(String below, String name, int number) {
		return below + ".pause:false," + name + ".create:" + number + "," + name + ".start," + name + ".resume:" + number + "," + below + ".stop:false";
	}

	static String closed(String name, String below, int number) {
		return name + ".pause:true," + below + ".restart," + below + ".start," + below + ".resume:" + number + "," + name + ".stop:true," + name + ".destroy:true";
	}

	void finish(String name) {
		final TaskActivity activity = at(name);
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
	}

	void finishWithResult(String name, final int result) {
		final TaskActivity activity = at(name);
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.setResult(result);
				activity.finish();
			}
		});
	}

	void pressBack() {
		new Condition() {
			@Override
			boolean met() {
				TaskActivity top = TaskActivity.top;
				return top != null && top.hasWindowFocus();
			}
		}.await();
		sendKeys(KeyEvent.KEYCODE_BACK);
	}

	void assertTasks(String expected) {
		final String[] tasks = {null};
		onMain(new Runnable() {
			@Override
			public void run() {
				tasks[0] = TaskActivity.describeTasks();
			}
		});
		assertEquals(expected, tasks[0]);
	}
}
