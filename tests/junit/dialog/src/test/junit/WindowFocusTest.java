package test.junit;

import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

public class WindowFocusTest extends WindowCase {
	private class KeyView extends FrameLayout {
		final EventLog events = new EventLog();
		final EventLog keys = new EventLog();

		KeyView() {
			super(activity);
			setFocusable(true);
			setFocusableInTouchMode(true);
		}

		@Override
		public void onWindowFocusChanged(boolean hasFocus) {
			super.onWindowFocusChanged(hasFocus);
			events.add(hasFocus ? "focus" : "noFocus");
		}

		@Override
		public boolean dispatchKeyEvent(KeyEvent event) {
			if (event.getKeyCode() == KeyEvent.KEYCODE_A)
				keys.add("window" + event.getAction());
			return super.dispatchKeyEvent(event);
		}
	}

	private void pressA() {
		getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_A);
	}

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		idle();
		activity.events.clear();
	}

	public void testDialogThatIsNotFocusableLeavesKeysToTheActivity() {
		final LogDialog dialog = newDialog();
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
				dialog.show();
			}
		});
		awaitLayout(dialog.decor());
		pressA();
		activity.keys.await("activity0,activity1");
		assertEquals("", activity.events.toString());
		assertEquals("start,attach", dialog.events.toString());
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
			}
		});
		awaitFocus(dialog.decor());
		activity.events.await("noFocus");
		pressA();
		dialog.keys.await("dialog0,dialog1");
		assertEquals("activity0,activity1", activity.keys.toString());
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.dismiss();
			}
		});
		activity.events.await("noFocus,focus");
	}

	public void testAddedWindowGetsTheKeysWhileItIsFocusable() {
		final KeyView[] view = new KeyView[1];
		final View corner = new View(activity);
		WindowManager.LayoutParams cornerParams = new WindowManager.LayoutParams(50, 50, WindowManager.LayoutParams.TYPE_APPLICATION, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, 0);
		cornerParams.gravity = Gravity.TOP | Gravity.LEFT;
		cornerParams.x = 10;
		cornerParams.y = 20;
		final WindowManager.LayoutParams params = new WindowManager.LayoutParams(200, 100, WindowManager.LayoutParams.TYPE_APPLICATION, 0, 0);
		assertEquals(Gravity.NO_GRAVITY, params.gravity);
		onMain(new Runnable() {
			@Override
			public void run() {
				view[0] = new KeyView();
			}
		});
		addWindow(view[0], params);
		addWindow(corner, cornerParams);
		awaitFocus(view[0]);
		assertCentered(view[0]);
		assertEquals(10, location(corner)[0]);
		assertEquals(20, location(corner)[1]);
		assertFalse(corner.hasWindowFocus());
		pressA();
		view[0].keys.await("window0,window1");
		activity.events.await("noFocus");
		onMain(new Runnable() {
			@Override
			public void run() {
				params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
				activity.getWindowManager().updateViewLayout(view[0], params);
			}
		});
		activity.events.await("noFocus,focus");
		view[0].events.await("focus,noFocus");
		pressA();
		activity.keys.await("activity0,activity1");
		assertEquals("window0,window1", view[0].keys.toString());
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.getWindowManager().removeView(view[0]);
				activity.getWindowManager().removeView(corner);
			}
		});
	}

	public void testFloatingActivityIsCenteredOverTheOtherOne() {
		HostActivity floating = launch(HostActivity.Floating.class);
		WindowManager.LayoutParams params = floating.getWindow().getAttributes();
		View decor = floating.getWindow().getDecorView();
		View screen = activity.getWindow().getDecorView();
		assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.width);
		assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height);
		assertEquals(Gravity.NO_GRAVITY, params.gravity);
		assertEquals(0.6f, params.dimAmount);
		assertTrue((params.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0);
		assertTrue(decor.getWidth() < screen.getWidth());
		assertCentered(decor);
		assertTrue(screen.isShown());
		pressA();
		floating.keys.await("activity0,activity1");
		activity.events.await("pause,noFocus");
		finish(floating);
		activity.events.await("pause,noFocus,resume,focus");
		assertEquals("", activity.keys.toString());
	}
}
