package test.junit;

import android.view.View;
import android.view.WindowManager;
import android.widget.PopupWindow;

public class WindowLifeTest extends WindowCase {
	private HostActivity other;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		idle();
		activity.events.clear();
	}

	public void testWindowsCloseWithTheirActivity() {
		other = launch(HostActivity.class);
		final LogDialog[] dialog = new LogDialog[1];
		final PopupWindow popup = new PopupWindow(new View(other), 50, 50);
		final View window = new View(other);
		final WindowManager manager = other.getWindowManager();
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog[0] = new LogDialog(other);
				dialog[0].show();
				popup.showAtLocation(other.root, 0, 0, 0);
				manager.addView(window, params(WindowManager.LayoutParams.TYPE_APPLICATION));
			}
		});
		awaitLayout(window);
		finish(other);
		activity.events.await("pause,noFocus,stop,restart,start,resume,focus");
		idle();
		assertTrue(dialog[0].isShowing());
		assertFalse(dialog[0].decor().isAttachedToWindow());
		assertTrue(popup.isShowing());
		assertFalse(popup.getContentView().isAttachedToWindow());
		assertFalse(window.isAttachedToWindow());
		onMain(new Runnable() {
			@Override
			public void run() {
				assertFails(IllegalArgumentException.class, NO_WINDOW, new Runnable() {
					@Override
					public void run() {
						dialog[0].dismiss();
					}
				});
				assertFalse(dialog[0].isShowing());
				popup.dismiss();
				assertFalse(popup.isShowing());
				assertFails(IllegalArgumentException.class, NO_WINDOW, new Runnable() {
					@Override
					public void run() {
						manager.removeView(window);
					}
				});
			}
		});
	}

	public void testDialogOfAStoppedActivityStaysOpen() {
		final LogDialog dialog = show(newDialog());
		activity.events.await("noFocus");
		other = launch(HostActivity.class);
		activity.events.await("noFocus,pause,stop");
		assertTrue(dialog.isShowing());
		assertTrue(dialog.decor().isAttachedToWindow());
		assertEquals("start,attach,focus,noFocus", dialog.events.toString());
		finish(other);
		activity.events.await("noFocus,pause,stop,restart,start,resume");
		dialog.events.await("start,attach,focus,noFocus,focus");
		assertFalse(activity.hasWindowFocus());
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.dismiss();
			}
		});
	}

	private void setTranslucent(final boolean translucent, final boolean changes) {
		onMain(new Runnable() {
			@Override
			public void run() {
				assertEquals(changes, other.setTranslucent(translucent));
			}
		});
	}

	public void testOpaqueWindowStopsTheActivityBehindIt() {
		other = launch(HostActivity.Translucent.class);
		activity.events.await("pause,noFocus");
		setTranslucent(false, true);
		activity.events.await("pause,noFocus,stop");
		setTranslucent(false, false);
		setTranslucent(true, true);
		activity.events.await("pause,noFocus,stop,restart,start");
		finish(other);
		activity.events.await("pause,noFocus,stop,restart,start,resume,focus");
	}
}
