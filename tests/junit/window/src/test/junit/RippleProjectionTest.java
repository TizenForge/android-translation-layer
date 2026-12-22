package test.junit;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;

public class RippleProjectionTest extends WindowTestCase {
	private FrameLayout receiver;
	private View ripple;

	private static FrameLayout.LayoutParams at(int x, int y, int width, int height) {
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height);
		params.leftMargin = x;
		params.topMargin = y;
		return params;
	}

	private void addViews() throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				FrameLayout outer = new FrameLayout(activity);
				outer.setBackgroundColor(Color.BLUE);
				receiver = new FrameLayout(activity);
				receiver.setBackgroundColor(Color.WHITE);
				View sibling = new View(activity);
				sibling.setBackgroundColor(Color.BLACK);
				FrameLayout middle = new FrameLayout(activity);
				ripple = new View(activity);
				RippleDrawable background = new RippleDrawable(ColorStateList.valueOf(Color.RED), null, null);
				background.setRadius(30);
				ripple.setBackground(background);
				ripple.setFocusableInTouchMode(true);
				middle.addView(ripple, at(10, 10, 20, 20));
				receiver.addView(sibling, at(10, 10, 30, 30));
				receiver.addView(middle, at(20, 0, 60, 40));
				outer.addView(receiver, at(20, 20, 200, 120));
				activity.root.addView(outer, at(0, 0, 240, 160));
				ripple.requestFocus();
			}
		});
		waitForLayout(ripple);
	}

	private static boolean isRedOnWhite(int color) {
		return Color.red(color) > 240 && Color.green(color) < 200 && Color.green(color) > 60 && Color.green(color) == Color.blue(color);
	}

	private Bitmap waitForRipple(int x, int y) {
		long end = SystemClock.uptimeMillis() + WAIT_MILLIS;
		int last = 0;
		while (SystemClock.uptimeMillis() < end) {
			Bitmap screen = getInstrumentation().getUiAutomation().takeScreenshot();
			int color = screen.getPixel(x, y);
			if (isRedOnWhite(color) && color == last)
				return screen;
			last = color;
			SystemClock.sleep(50);
		}
		fail("no ripple, the pixel is " + Integer.toHexString(last));
		return null;
	}

	public void testRippleWithoutAMaskDrawsOnTheBackgroundOfTheParents() throws Throwable {
		addViews();
		int[] origin = new int[2];
		receiver.getLocationOnScreen(origin);
		int x = origin[0];
		int y = origin[1];
		assertTrue(ripple.getBackground().isProjected());
		Bitmap screen = waitForRipple(x + 45, y + 20);
		int tint = screen.getPixel(x + 45, y + 20);
		assertEquals(tint, screen.getPixel(x + 60, y + 20));
		assertEquals(tint, screen.getPixel(x + 45, y + 45));
		assertEquals(Color.BLACK, screen.getPixel(x + 35, y + 25));
		assertEquals(Color.WHITE, screen.getPixel(x + 77, y + 20));
		assertEquals(Color.BLUE, screen.getPixel(x + 45, y - 5));
	}
}
