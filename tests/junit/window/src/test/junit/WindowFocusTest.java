package test.junit;

import android.app.Dialog;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowId;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.PopupWindow;
import android.widget.Toast;

public class WindowFocusTest extends WindowTestCase {
	private static final String KEY = "KEYCODE_F5;";

	private FocusView inner;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.focusEvents.setLength(0);
				activity.view.focusEvents.setLength(0);
				activity.view.requestFocus();
				inner = new FocusView(activity);
			}
		});
	}

	private PopupWindow showPopup(final View content, final View parent, final boolean focusable) throws Throwable {
		final PopupWindow[] popup = new PopupWindow[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				popup[0] = new PopupWindow(content, 200, 100, focusable);
				popup[0].showAtLocation(parent, Gravity.TOP | Gravity.LEFT, 300, 300);
			}
		});
		waitForLayout(content);
		return popup[0];
	}

	private void dismiss(final PopupWindow popup) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				popup.dismiss();
			}
		});
	}

	private void dismiss(final Dialog dialog) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog.dismiss();
			}
		});
	}

	private void assertKeyGoesTo(FocusView target, FocusView... others) {
		target.keys.setLength(0);
		for (FocusView other : others)
			other.keys.setLength(0);
		sendKeys(KeyEvent.KEYCODE_F5);
		assertEquals(KEY, target.keys.toString());
		for (FocusView other : others)
			assertEquals("", other.keys.toString());
	}

	public void testFocusablePopupTakesTheFocusAndGivesItBack() throws Throwable {
		PopupWindow popup = showPopup(inner, activity.root, true);
		waitForFocus(inner);
		assertFalse(activity.view.hasWindowFocus());
		assertKeyGoesTo(inner, activity.view);
		dismiss(popup);
		waitForFocus(activity.view);
		assertKeyGoesTo(activity.view, inner);
		assertEquals("FT", activity.focusEvents.toString());
		assertEquals("FT", activity.view.focusEvents.toString());
		assertEquals("T", inner.focusEvents.toString());
	}

	public void testPopupThatIsNotFocusableLeavesTheFocus() throws Throwable {
		PopupWindow popup = showPopup(inner, activity.root, false);
		assertKeyGoesTo(activity.view, inner);
		dismiss(popup);
		assertKeyGoesTo(activity.view, inner);
		assertEquals("", activity.focusEvents.toString());
		assertEquals("", inner.focusEvents.toString());
	}

	public void testPopupTakesTheFocusAfterAnUpdate() throws Throwable {
		final PopupWindow popup = showPopup(inner, activity.root, false);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				popup.setFocusable(true);
				popup.update();
			}
		});
		waitForFocus(inner);
		assertKeyGoesTo(inner, activity.view);
		assertEquals("F", activity.focusEvents.toString());
		dismiss(popup);
		waitForFocus(activity.view);
	}

	public void testPanelWindowTakesTheFocus() throws Throwable {
		addWindow(inner, panelParams(WindowManager.LayoutParams.TYPE_APPLICATION_PANEL, 300, 300, 200, 100));
		waitForFocus(inner);
		assertFalse(activity.view.hasWindowFocus());
		removeWindow(inner);
		waitForFocus(activity.view);
		assertEquals("FT", activity.focusEvents.toString());
	}

	public void testObserverOfTheViewTreeSeesTheFocus() throws Throwable {
		final StringBuilder seen = new StringBuilder();
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.view.getViewTreeObserver().addOnWindowFocusChangeListener(new ViewTreeObserver.OnWindowFocusChangeListener() {
					@Override
					public void onWindowFocusChanged(boolean hasFocus) {
						seen.append(hasFocus ? "T" : "F");
					}
				});
			}
		});
		Dialog dialog = showDialog(inner);
		dismiss(dialog);
		waitForFocus(activity.view);
		assertEquals("FT", seen.toString());
	}

	public void testObserverOfTheWindowIdSeesTheFocus() throws Throwable {
		final StringBuffer seen = new StringBuffer();
		final WindowId id = activity.view.getWindowId();
		assertTrue(id.isFocused());
		assertEquals(id, activity.root.getWindowId());
		final WindowId.FocusObserver[] observer = new WindowId.FocusObserver[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				observer[0] = new WindowId.FocusObserver() {
					@Override
					public void onFocusGained(WindowId token) {
						seen.append(id.equals(token) ? "T" : "?");
					}

					@Override
					public void onFocusLost(WindowId token) {
						seen.append(id.equals(token) ? "F" : "?");
					}
				};
				id.registerFocusObserver(observer[0]);
			}
		});
		Dialog dialog = showDialog(inner);
		assertFalse(id.isFocused());
		assertTrue(inner.getWindowId().isFocused());
		dismiss(dialog);
		waitForFocus(activity.view);
		waitFor("focus events after " + seen, new Condition() {
			@Override
			public boolean holds() {
				return seen.length() == 2;
			}
		});
		id.unregisterFocusObserver(observer[0]);
		assertEquals("FT", seen.toString());
	}

	public void testToastNeverTakesTheFocus() throws Throwable {
		final FocusView view = new FocusView(activity);
		final Toast[] toast = new Toast[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				FrameLayout frame = new FrameLayout(activity);
				frame.addView(view, new FrameLayout.LayoutParams(600, 400));
				toast[0] = new Toast(activity);
				toast[0].setView(frame);
				toast[0].setDuration(Toast.LENGTH_LONG);
				toast[0].show();
			}
		});
		waitForLayout(view);
		Dialog dialog = showDialog(inner);
		assertFalse(view.hasWindowFocus());
		assertKeyGoesTo(inner, activity.view, view);
		dismiss(dialog);
		toast[0].cancel();
		waitForFocus(activity.view);
		assertEquals("", view.focusEvents.toString());
	}

	public void testDialogKeepsTheFocusWhenThePopupOfTheActivityOpens() throws Throwable {
		FocusView inDialog = new FocusView(activity);
		Dialog dialog = showDialog(inDialog);
		PopupWindow popup = showPopup(inner, activity.root, true);
		assertKeyGoesTo(inDialog, inner, activity.view);
		assertFalse(inner.hasWindowFocus());
		dismiss(popup);
		assertKeyGoesTo(inDialog, inner, activity.view);
		dismiss(dialog);
		waitForFocus(activity.view);
		assertEquals("FT", activity.focusEvents.toString());
		assertEquals("T", inDialog.focusEvents.toString());
	}

	public void testPopupOfADialogTakesTheFocusAndGivesItBack() throws Throwable {
		FocusView inDialog = new FocusView(activity);
		Dialog dialog = showDialog(inDialog);
		PopupWindow popup = showPopup(inner, inDialog, true);
		waitForFocus(inner);
		assertKeyGoesTo(inner, inDialog, activity.view);
		dismiss(popup);
		waitForFocus(inDialog);
		assertKeyGoesTo(inDialog, inner, activity.view);
		assertEquals("TFT", inDialog.focusEvents.toString());
		dismiss(dialog);
		waitForFocus(activity.view);
		assertEquals("FT", activity.focusEvents.toString());
	}

	public void testDialogOverAPopupGivesTheFocusBackToThePopup() throws Throwable {
		PopupWindow popup = showPopup(inner, activity.root, true);
		waitForFocus(inner);
		FocusView inDialog = new FocusView(activity);
		Dialog dialog = showDialog(inDialog);
		assertKeyGoesTo(inDialog, inner, activity.view);
		dismiss(dialog);
		waitForFocus(inner);
		assertKeyGoesTo(inner, inDialog, activity.view);
		assertEquals("TFT", inner.focusEvents.toString());
		assertEquals("F", activity.focusEvents.toString());
		dismiss(popup);
		waitForFocus(activity.view);
	}

	public void testPopupOfADismissedDialogIsStillOpenForTheApp() throws Throwable {
		FocusView inDialog = new FocusView(activity);
		Dialog dialog = showDialog(inDialog);
		PopupWindow popup = showPopup(inner, inDialog, true);
		waitForFocus(inner);
		dismiss(dialog);
		waitForFocus(activity.view);
		assertTrue(inner.isAttachedToWindow());
		assertTrue(popup.isShowing());
		assertKeyGoesTo(activity.view, inner);
		dismiss(popup);
		assertFalse(popup.isShowing());
	}

	public void testHiddenDialogGivesTheFocusBack() throws Throwable {
		final Dialog dialog = showDialog(inner);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog.hide();
			}
		});
		waitForFocus(activity.view);
		assertFalse(inner.hasWindowFocus());
		assertFalse(dialog.isShowing());
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				dialog.show();
			}
		});
		waitForFocus(inner);
		assertEquals("TFT", inner.focusEvents.toString());
		dismiss(dialog);
		waitForFocus(activity.view);
	}
}
