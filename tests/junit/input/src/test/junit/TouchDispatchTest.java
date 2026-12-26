package test.junit;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager.LayoutParams;
import android.widget.PopupWindow;

public class TouchDispatchTest extends InputTestCase {
	private static class TouchView extends View {
		final StringBuffer events = new StringBuffer();

		TouchView(Context context) {
			super(context);
		}

		private boolean record(MotionEvent event) {
			events.append(MotionEvent.actionToString(event.getAction()).substring(7)).append('@').append((int)event.getX()).append(',').append((int)event.getY()).append(';');
			return true;
		}

		@Override
		public boolean onTouchEvent(MotionEvent event) {
			return record(event);
		}

		@Override
		public boolean onGenericMotionEvent(MotionEvent event) {
			return record(event);
		}

		@Override
		public boolean onHoverEvent(MotionEvent event) {
			return record(event);
		}
	}

	private TouchView view;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		view = new TouchView(activity);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.root.addView(view, 1000, 1000);
			}
		});
		waitForLayout(view);
	}

	private TouchView addPanel(final int flags) throws Throwable {
		final TouchView panel = new TouchView(activity);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				LayoutParams params = new LayoutParams(200, 100, LayoutParams.TYPE_APPLICATION_PANEL, flags, PixelFormat.TRANSLUCENT);
				params.gravity = Gravity.TOP | Gravity.LEFT;
				params.x = 300;
				params.y = 400;
				params.token = activity.root.getWindowToken();
				activity.getWindowManager().addView(panel, params);
			}
		});
		waitForLayout(panel);
		return panel;
	}

	private void remove(final View panel) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.getWindowManager().removeViewImmediate(panel);
			}
		});
	}

	private void tapAt(int x, int y) {
		pointer(MotionEvent.ACTION_DOWN, x, y);
		pointer(MotionEvent.ACTION_UP, x, y);
	}

	private void mouse(int action, int x, int y) {
		long now = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
		event.setSource(InputDevice.SOURCE_MOUSE);
		getInstrumentation().sendPointerSync(event);
		event.recycle();
	}

	public void testTouchGoesToTheWindowUnderIt() throws Throwable {
		TouchView panel = addPanel(LayoutParams.FLAG_NOT_TOUCH_MODAL);
		tapAt(350, 420);
		tapAt(100, 120);
		assertEquals("DOWN@50,20;UP@50,20;", panel.events.toString());
		assertEquals("DOWN@100,120;UP@100,120;", view.events.toString());
		remove(panel);
	}

	public void testGestureStaysInItsWindow() throws Throwable {
		TouchView panel = addPanel(LayoutParams.FLAG_NOT_TOUCH_MODAL);
		pointer(MotionEvent.ACTION_DOWN, 350, 420);
		// Android predicts a position from two samples that are at most 20 ms apart.
		SystemClock.sleep(30);
		pointer(MotionEvent.ACTION_MOVE, 100, 120);
		pointer(MotionEvent.ACTION_UP, 100, 120);
		assertEquals("DOWN@50,20;MOVE@-200,-280;UP@-200,-280;", panel.events.toString());
		assertEquals("", view.events.toString());
		remove(panel);
	}

	public void testWindowThatIsNotTouchableLetsTheTouchThrough() throws Throwable {
		TouchView panel = addPanel(LayoutParams.FLAG_NOT_TOUCHABLE);
		tapAt(350, 420);
		assertEquals("", panel.events.toString());
		assertEquals("DOWN@350,420;UP@350,420;", view.events.toString());
		remove(panel);
	}

	public void testModalWindowTakesTheTouchesOutside() throws Throwable {
		TouchView panel = addPanel(0);
		tapAt(100, 120);
		assertEquals("", view.events.toString());
		assertEquals("DOWN@-200,-280;UP@-200,-280;", panel.events.toString());
		remove(panel);
	}

	public void testWatchingWindowSeesATouchOutside() throws Throwable {
		TouchView panel = addPanel(LayoutParams.FLAG_NOT_TOUCH_MODAL | LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH);
		tapAt(100, 120);
		assertEquals("OUTSIDE@-200,-280;", panel.events.toString());
		assertEquals("DOWN@100,120;UP@100,120;", view.events.toString());
		remove(panel);
	}

	public void testLongGestureReachesASlowWindow() throws Throwable {
		final int[] samples = new int[1];
		final float[] last = new float[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				view.setOnTouchListener(new View.OnTouchListener() {
					@Override
					public boolean onTouch(View touched, MotionEvent event) {
						if (event.getAction() == MotionEvent.ACTION_MOVE) {
							samples[0] += event.getHistorySize() + 1;
							last[0] = event.getX();
						}
						return true;
					}
				});
			}
		});
		long down = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 1, 1, 0);
		getInstrumentation().sendPointerSync(event);
		event.recycle();
		event = MotionEvent.obtain(down, down + 1, MotionEvent.ACTION_MOVE, 100, 1, 0);
		for (int i = 1; i <= 300; i++)
			event.addBatch(down + 1 + i, 100 + i, 1, 1, 1, 0);
		activity.root.post(new Runnable() {
			@Override
			public void run() {
				SystemClock.sleep(500);
			}
		});
		getInstrumentation().sendPointerSync(event);
		event.recycle();
		pointer(MotionEvent.ACTION_UP, 400, 1);
		assertEquals(400f, last[0]);
		assertTrue("only " + samples[0] + " samples", samples[0] >= 301);
	}

	public void testTouchOutsideClosesAPopup() throws Throwable {
		final View content = new View(activity);
		final PopupWindow popup = new PopupWindow(content, 200, 100, true);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				popup.setOutsideTouchable(true);
				popup.showAtLocation(activity.root, Gravity.TOP | Gravity.LEFT, 300, 400);
			}
		});
		waitForFocus(content);
		tapAt(350, 420);
		assertTrue(popup.isShowing());
		tapAt(100, 120);
		assertFalse(popup.isShowing());
		assertEquals("", view.events.toString());
		waitForFocus(activity.root);
	}

	public void testMouseHoversOverTheWindows() throws Throwable {
		TouchView panel = addPanel(LayoutParams.FLAG_NOT_TOUCH_MODAL);
		mouse(MotionEvent.ACTION_HOVER_MOVE, 100, 120);
		mouse(MotionEvent.ACTION_HOVER_MOVE, 110, 120);
		mouse(MotionEvent.ACTION_HOVER_MOVE, 350, 420);
		assertEquals("HOVER_ENTER@100,120;HOVER_MOVE@100,120;HOVER_MOVE@110,120;HOVER_EXIT@350,420;", view.events.toString());
		assertEquals("HOVER_ENTER@50,20;HOVER_MOVE@50,20;", panel.events.toString());
		mouse(MotionEvent.ACTION_HOVER_EXIT, 350, 420);
		remove(panel);
	}

	public void testWheelGoesToTheWindowUnderIt() {
		mouse(MotionEvent.ACTION_SCROLL, 100, 120);
		assertEquals("SCROLL@100,120;", view.events.toString());
	}
}
