package test.junit;

import android.app.Activity;
import android.os.Bundle;
import android.test.ActivityInstrumentationTestCase2;
import android.view.View;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import java.util.concurrent.Callable;

public class WindowTest extends ActivityInstrumentationTestCase2<WindowTest.TestActivity> {
	private static final int KEEP = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
	private static final int FULLSCREEN = WindowManager.LayoutParams.FLAG_FULLSCREEN;

	public static class TestActivity extends Activity {
		private final StringBuilder changes = new StringBuilder();

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			setContentView(new View(this));
		}

		@Override
		public void onWindowAttributesChanged(WindowManager.LayoutParams params) {
			super.onWindowAttributesChanged(params);
			changes.append(params == getWindow().getAttributes() ? "" : "copy ").append(params.flags & (KEEP | FULLSCREEN)).append(' ');
		}
	}

	private TestActivity activity;
	private Throwable failure;

	private interface Body {
		void run() throws Exception;
	}

	public WindowTest() {
		super(TestActivity.class);
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = getActivity();
	}

	private void onMain(final Body body) throws Throwable {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				try {
					body.run();
				} catch (Throwable t) {
					failure = t;
				}
			}
		});
		if (failure != null)
			throw failure;
	}

	private int flags() {
		return activity.getWindow().getAttributes().flags & (KEEP | FULLSCREEN);
	}

	public void testFlagsChangeOnlyInTheirMask() throws Throwable {
		onMain(new Body() {
			@Override
			public void run() {
				Window window = activity.getWindow();
				window.clearFlags(KEEP | FULLSCREEN);
				activity.changes.setLength(0);
				window.addFlags(KEEP);
				window.addFlags(FULLSCREEN);
				window.clearFlags(KEEP);
				window.setFlags(KEEP, KEEP);
				window.setFlags(0, 0);
				window.setFlags(0, KEEP | FULLSCREEN);
				assertEquals("128 1152 1024 1152 1152 0 ", activity.changes.toString());
			}
		});
	}

	public void testFlagAndViewKeepTheScreenOnSeparately() throws Throwable {
		onMain(new Body() {
			@Override
			public void run() {
				Window window = activity.getWindow();
				window.addFlags(KEEP);
				assertFalse(window.getDecorView().getKeepScreenOn());
				window.clearFlags(KEEP);
				window.getDecorView().setKeepScreenOn(true);
				assertEquals(0, flags() & KEEP);
			}
		});
	}

	public void testParentOfAWindowIsNoView() throws Throwable {
		final View view = new View(activity);
		onMain(new Body() {
			@Override
			public void run() {
				activity.getWindowManager().addView(view, new WindowManager.LayoutParams());
				ViewParent parent = view.getParent();
				assertFalse(parent instanceof View);
				assertTrue(parent.isLayoutRequested());
			}
		});
		Wait.until("layout", new Callable<Boolean>() {
			@Override
			public Boolean call() {
				return !view.getParent().isLayoutRequested();
			}
		});
		onMain(new Body() {
			@Override
			public void run() {
				ViewParent parent = view.getParent();
				int[] consumed = new int[2];
				parent.requestDisallowInterceptTouchEvent(true);
				assertFalse(parent.onStartNestedScroll(view, view, View.SCROLL_AXIS_VERTICAL));
				parent.onNestedScrollAccepted(view, view, View.SCROLL_AXIS_VERTICAL);
				parent.onNestedPreScroll(view, 1, 2, consumed);
				parent.onNestedScroll(view, 1, 2, 3, 4);
				parent.onStopNestedScroll(view);
				assertEquals(0, consumed[0] + consumed[1]);
				assertFalse(parent.onNestedPreFling(view, 1, 1));
				assertFalse(parent.onNestedFling(view, 1, 1, false));
				view.setNestedScrollingEnabled(true);
				assertFalse(view.startNestedScroll(View.SCROLL_AXIS_VERTICAL));
				activity.getWindowManager().removeViewImmediate(view);
			}
		});
	}
}
