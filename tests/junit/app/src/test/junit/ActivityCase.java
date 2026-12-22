package test.junit;

import android.content.Context;
import android.content.Intent;
import android.test.InstrumentationTestCase;

public abstract class ActivityCase extends InstrumentationTestCase {
	static final String CREATED = "create:null,start,postCreate:null,resume";
	Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		LogActivity.reset();
	}

	@Override
	protected void tearDown() throws Exception {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				for (LogActivity activity : LogActivity.created())
					activity.finish();
			}
		});
		new Condition() {
			@Override
			boolean met() {
				for (LogActivity activity : LogActivity.created()) {
					if (!activity.isDestroyed())
						return false;
				}
				return true;
			}
		}.await();
		super.tearDown();
	}

	LogActivity launch(Class<? extends LogActivity> type, String name) {
		return launch(LogActivity.intent(context, type, name), name);
	}

	LogActivity launch(Intent intent, String name) {
		getInstrumentation().startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
		LogActivity.log(name).await(CREATED);
		return LogActivity.last(name);
	}

	LogActivity awaitCreated(final String name) {
		new Condition() {
			@Override
			boolean met() {
				return LogActivity.last(name) != null;
			}
		}.await();
		return LogActivity.last(name);
	}

	void onMain(Runnable action) {
		getInstrumentation().runOnMainSync(action);
	}

	void startFrom(final LogActivity from, final Intent intent) {
		onMain(new Runnable() {
			@Override
			public void run() {
				from.startActivity(intent);
			}
		});
	}

	void finish(final LogActivity activity) {
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
	}

	void awaitLog(String name, String expected) {
		LogActivity.log(name).await(expected);
	}

	void clearLog(String name) {
		LogActivity.log(name).clear();
	}
}
