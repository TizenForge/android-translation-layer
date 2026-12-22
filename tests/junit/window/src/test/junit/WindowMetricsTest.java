package test.junit;

import android.content.Context;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.Rect;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

public class WindowMetricsTest extends WindowTestCase {
	private Rect screen() {
		Point size = new Point();
		activity.getDisplay().getRealSize(size);
		return new Rect(0, 0, size.x, size.y);
	}

	private void assertNoInsets(WindowInsets insets) {
		int[] types = {WindowInsets.Type.statusBars(), WindowInsets.Type.navigationBars(), WindowInsets.Type.captionBar(), WindowInsets.Type.systemGestures(),
		    WindowInsets.Type.mandatorySystemGestures(), WindowInsets.Type.tappableElement(), WindowInsets.Type.displayCutout(), WindowInsets.Type.systemBars()};
		for (int type : types) {
			assertEquals(Insets.NONE, insets.getInsets(type));
			assertEquals(Insets.NONE, insets.getInsetsIgnoringVisibility(type));
		}
		assertEquals(Insets.NONE, insets.getInsets(WindowInsets.Type.ime()));
		assertFalse(insets.isVisible(WindowInsets.Type.ime()));
		assertEquals(Insets.NONE, insets.getSystemWindowInsets());
		assertEquals(Insets.NONE, insets.getStableInsets());
		assertNull(insets.getDisplayCutout());
		assertFalse(insets.isRound());
		assertFalse(insets.isConsumed());
	}

	public void testWindowFillsTheScreenWithoutInsets() {
		WindowManager[] managers = {activity.getWindowManager(), activity.getSystemService(WindowManager.class), (WindowManager)activity.root.getContext().getSystemService(Context.WINDOW_SERVICE)};
		for (WindowManager manager : managers) {
			assertEquals(screen(), manager.getCurrentWindowMetrics().getBounds());
			assertEquals(screen(), manager.getMaximumWindowMetrics().getBounds());
			assertNoInsets(manager.getCurrentWindowMetrics().getWindowInsets());
			assertNoInsets(manager.getMaximumWindowMetrics().getWindowInsets());
		}
	}

	public void testMetricsOfTheApplicationAreTheScreen() {
		WindowManager manager = (WindowManager)activity.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
		assertEquals(screen(), manager.getCurrentWindowMetrics().getBounds());
		assertEquals(screen(), manager.getMaximumWindowMetrics().getBounds());
	}

	public void testRootOfTheActivityGetsNoInsets() {
		assertNoInsets(activity.root.getRootWindowInsets());
		assertNull(new View(activity).getRootWindowInsets());
	}

	public void testInsetsOfAnInvisibleKeyboardHaveNoMaximum() {
		try {
			activity.root.getRootWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.ime());
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testDisplayHasTheSizeOfTheMetricsAndNoCutout() {
		Display display = activity.getWindowManager().getDefaultDisplay();
		DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
		assertEquals(screen(), new Rect(0, 0, metrics.widthPixels, metrics.heightPixels));
		assertNull(display.getCutout());
		assertEquals(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT, activity.getWindow().getAttributes().layoutInDisplayCutoutMode);
	}

	public void testMetricsKeepACopyOfTheBounds() {
		Rect bounds = new Rect(1, 2, 3, 4);
		WindowInsets insets = new WindowInsets.Builder().setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 5, 0, 0)).build();
		WindowMetrics metrics = new WindowMetrics(bounds, insets);
		bounds.setEmpty();
		assertEquals(new Rect(1, 2, 3, 4), metrics.getBounds());
		assertSame(insets, metrics.getWindowInsets());
	}
}
