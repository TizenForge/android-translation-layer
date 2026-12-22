package test.junit;

import android.graphics.Insets;
import android.graphics.Rect;
import android.test.InstrumentationTestCase;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

public class InsetsTest extends InstrumentationTestCase {
	public void testCutoutKeepsInsetsAndRects() {
		Rect top = new Rect(40, 0, 60, 10);
		DisplayCutout cutout = new DisplayCutout(Insets.of(0, 10, 0, 0), null, top, null, null);
		assertEquals(0, cutout.getSafeInsetLeft());
		assertEquals(10, cutout.getSafeInsetTop());
		assertEquals(1, cutout.getBoundingRects().size());
		assertEquals(top, cutout.getBoundingRectTop());
		assertTrue(cutout.getBoundingRectLeft().isEmpty());
		assertEquals(Insets.NONE, cutout.getWaterfallInsets());
		assertEquals(cutout, new DisplayCutout(Insets.of(0, 10, 0, 0), null, top, null, null));
	}

	public void testInsetsBuilder() {
		WindowInsets insets = new WindowInsets.Builder()
		                          .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 24, 0, 0))
		                          .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, 300))
		                          .setVisible(WindowInsets.Type.ime(), true)
		                          .build();
		assertEquals(Insets.of(0, 24, 0, 0), insets.getInsets(WindowInsets.Type.systemBars()));
		assertEquals(Insets.of(0, 24, 0, 300), insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()));
		assertTrue(insets.isVisible(WindowInsets.Type.ime()));
		WindowInsets smaller = insets.inset(0, 10, 0, 0);
		assertEquals(Insets.of(0, 14, 0, 0), smaller.getInsets(WindowInsets.Type.statusBars()));
	}

	public void testViewWithoutAWindowHasNoController() {
		View view = new View(getInstrumentation().getTargetContext());
		assertNull(view.getWindowInsetsController());
		assertNull(view.getRootWindowInsets());
	}

	public void testControllerOfAWindowKeepsTheBehavior() throws Throwable {
		final SplashScreenTest.TestActivity activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), SplashScreenTest.TestActivity.class, null);
		final int[] seen = {-1, -1};
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				WindowInsetsController controller = activity.getWindow().getInsetsController();
				controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
				seen[0] = controller.getSystemBarsBehavior();
				controller.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
				seen[1] = controller.getSystemBarsAppearance();
				controller.hide(WindowInsets.Type.systemBars());
			}
		});
		activity.finish();
		assertEquals(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE, seen[0]);
		assertEquals(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS, seen[1]);
	}
}
