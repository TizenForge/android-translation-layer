package test.junit;

import android.content.Intent;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.WindowManager;

public abstract class WindowCase extends InstrumentationTestCase {
	static final String NO_WINDOW = " not attached to window manager";
	HostActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launch(HostActivity.class);
	}

	@Override
	protected void tearDown() throws Exception {
		finish(activity);
		super.tearDown();
	}

	HostActivity launch(Class<? extends HostActivity> type) {
		Intent intent = new Intent(getInstrumentation().getTargetContext(), type);
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | (activity != null ? Intent.FLAG_ACTIVITY_MULTIPLE_TASK : Intent.FLAG_ACTIVITY_CLEAR_TASK));
		HostActivity launched = (HostActivity)getInstrumentation().startActivitySync(intent);
		awaitFocus(launched.getWindow().getDecorView());
		return launched;
	}

	void finish(final HostActivity finished) {
		onMain(new Runnable() {
			@Override
			public void run() {
				finished.finish();
			}
		});
		new Condition() {
			@Override
			boolean met() {
				return finished.isDestroyed();
			}
		}.await();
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

	void idle() {
		getInstrumentation().waitForIdleSync();
	}

	void awaitFocus(final View view) {
		new Condition() {
			@Override
			boolean met() {
				return view.hasWindowFocus() && view.isLaidOut();
			}
		}.await();
	}

	void awaitLayout(final View view) {
		new Condition() {
			@Override
			boolean met() {
				return view.isAttachedToWindow() && view.isLaidOut() && view.getWidth() > 0;
			}
		}.await();
		idle();
	}

	<T extends LogDialog> T show(final T dialog) {
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.show();
			}
		});
		awaitFocus(dialog.decor());
		return dialog;
	}

	LogDialog newDialog() {
		final LogDialog[] dialog = new LogDialog[1];
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog[0] = new LogDialog(activity);
			}
		});
		return dialog[0];
	}

	void addWindow(final View view, final WindowManager.LayoutParams params) {
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.getWindowManager().addView(view, params);
			}
		});
		awaitLayout(view);
	}

	static WindowManager.LayoutParams params(int type) {
		return new WindowManager.LayoutParams(100, 100, type, 0, 0);
	}

	static int[] location(View view) {
		int[] location = new int[2];
		view.getLocationOnScreen(location);
		return location;
	}

	void assertCentered(View view) {
		View screen = activity.getWindow().getDecorView();
		assertEquals(screen.getWidth() / 2f, location(view)[0] + view.getWidth() / 2f, 1);
		assertEquals(screen.getHeight() / 2f, location(view)[1] + view.getHeight() / 2f, 1);
	}

	static void assertFails(Class<? extends RuntimeException> type, String message, Runnable action) {
		RuntimeException error = null;
		try {
			action.run();
		} catch (RuntimeException e) {
			error = e;
		}
		assertNotNull("nothing was thrown", error);
		assertEquals(type, error.getClass());
		assertTrue(error.getMessage(), error.getMessage().endsWith(message));
	}
}
