package test.junit;

import android.content.Intent;
import android.graphics.Rect;
import android.test.InstrumentationTestCase;
import android.transition.Transition;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Locale;

public abstract class TransitionCase extends InstrumentationTestCase {
	final EventLog events = new EventLog();
	StageActivity activity;
	FrameLayout stage;
	View box;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(getInstrumentation().getTargetContext(), StageActivity.class);
		activity = (StageActivity)getInstrumentation().startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
		stage = activity.stage;
	}

	@Override
	protected void tearDown() throws Exception {
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return activity.isDestroyed();
			}
		}.await();
		super.tearDown();
	}

	void onMain(final Runnable action) {
		final Throwable[] failure = new Throwable[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				try {
					action.run();
				} catch (Throwable error) {
					failure[0] = error;
				}
			}
		});
		if (failure[0] instanceof Error)
			throw (Error)failure[0];
		if (failure[0] != null)
			throw (RuntimeException)failure[0];
	}

	void addBox() {
		onMain(new Runnable() {
			@Override
			public void run() {
				box = activity.addBox(100, 100, 50, 50);
			}
		});
		awaitLayout();
	}

	void awaitLayout() {
		new Condition() {
			@Override
			boolean met() {
				return stage.isLaidOut() && !stage.isLayoutRequested() && stage.getWidth() > 0;
			}
		}.await();
		getInstrumentation().waitForIdleSync();
	}

	static String text(Rect rect) {
		return rect == null ? "none" : rect.left + " " + rect.top + " " + rect.right + " " + rect.bottom;
	}

	static String bounds(View view) {
		return view.getLeft() + " " + view.getTop() + " " + view.getRight() + " " + view.getBottom();
	}

	static String number(float value) {
		return String.format(Locale.ROOT, "%.2f", Math.round(value * 100) / 100f + 0f);
	}

	static Transition.TransitionListener log(final EventLog log, final String name) {
		return new Transition.TransitionListener() {
			@Override
			public void onTransitionStart(Transition transition) {
				log.add(name + ".start");
			}

			@Override
			public void onTransitionEnd(Transition transition) {
				log.add(name + ".end");
			}

			@Override
			public void onTransitionCancel(Transition transition) {
				log.add(name + ".cancel");
			}

			@Override
			public void onTransitionPause(Transition transition) {
				log.add(name + ".pause");
			}

			@Override
			public void onTransitionResume(Transition transition) {
				log.add(name + ".resume");
			}
		};
	}
}
