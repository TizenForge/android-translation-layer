package test.junit;

import android.app.Dialog;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

import java.io.IOException;

public class KeyDispatchTest extends InputTestCase {
	private static class KeyView extends View {
		final StringBuffer events = new StringBuffer();
		final StringBuffer longPresses = new StringBuffer();
		KeyEvent last;
		int handledKey;

		KeyView(Context context) {
			super(context);
			setFocusable(true);
			setFocusableInTouchMode(true);
		}

		private static String describe(KeyEvent event) {
			return KeyEvent.keyCodeToString(event.getKeyCode()).substring(8) + (event.isCanceled() ? "*" : "") + (event.getRepeatCount() > 0 ? event.getRepeatCount() : "");
		}

		@Override
		public boolean onKeyDown(int keyCode, KeyEvent event) {
			last = new KeyEvent(event);
			events.append("+").append(describe(event));
			if (keyCode != handledKey)
				return super.onKeyDown(keyCode, event);
			event.startTracking();
			return true;
		}

		@Override
		public boolean onKeyLongPress(int keyCode, KeyEvent event) {
			longPresses.append(describe(event));
			return true;
		}

		@Override
		public boolean onKeyUp(int keyCode, KeyEvent event) {
			events.append("-").append(describe(event));
			return keyCode == handledKey || super.onKeyUp(keyCode, event);
		}
	}

	private KeyView view;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		view = new KeyView(activity);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.root.addView(view, 400, 100);
				view.requestFocus();
			}
		});
		waitForLayout(view);
	}

	public void testKeyReachesTheFocusedView() {
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		assertEquals("+DPAD_CENTER-DPAD_CENTER", view.events.toString());
		assertEquals(-1, view.last.getDeviceId());
		assertEquals(0, view.last.getRepeatCount());
	}

	public void testHeldKeyIsALongPress() {
		view.handledKey = KeyEvent.KEYCODE_DPAD_CENTER;
		for (int repeat = 0; repeat < 3; repeat++)
			key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, repeat, 0);
		key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0);
		assertEquals("DPAD_CENTER1", view.longPresses.toString());
		assertEquals("+DPAD_CENTER+DPAD_CENTER1+DPAD_CENTER2-DPAD_CENTER*", view.events.toString());
	}

	public void testMetaDeleteIsBack() {
		view.handledKey = KeyEvent.KEYCODE_BACK;
		press(KeyEvent.KEYCODE_DEL, KeyEvent.META_META_ON | KeyEvent.META_META_LEFT_ON);
		assertEquals("+BACK-BACK", view.events.toString());
		assertEquals(0, view.last.getMetaState());
	}

	public void testInjectedKeyThatNobodyHandlesComesOnce() {
		press(KeyEvent.KEYCODE_ESCAPE, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON);
		assertEquals("+ESCAPE-ESCAPE", view.events.toString());
	}

	public void testKeyOfTheShellThatNobodyHandlesMakesAFallbackKey() {
		UiAutomation automation = getInstrumentation().getUiAutomation();
		long now = SystemClock.uptimeMillis();
		int meta = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;
		automation.injectInputEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, 0, meta), true);
		automation.injectInputEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE, 0, meta), true);
		getInstrumentation().waitForIdleSync();
		assertEquals("+ESCAPE+MENU-ESCAPE-MENU", view.events.toString());
	}

	public void testHeldKeyIsCanceledWhenADialogOpens() throws Throwable {
		view.handledKey = KeyEvent.KEYCODE_DPAD_CENTER;
		key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0);
		KeyView inDialog = new KeyView(activity);
		Dialog dialog = showDialog(inDialog, 0);
		waitFor("canceled key", new Condition() {
			@Override
			public boolean holds() {
				return view.events.toString().endsWith("-DPAD_CENTER*");
			}
		});
		assertEquals("+DPAD_CENTER-DPAD_CENTER*", view.events.toString());
		assertEquals("", inDialog.events.toString());
		dismiss(dialog);
	}

	public void testBackFinishesTheActivity() {
		sendKeys(KeyEvent.KEYCODE_BACK);
		waitFor("finish", new Condition() {
			@Override
			public boolean holds() {
				return activity.isFinishing();
			}
		});
	}

	public void testBackClosesTheDialogOnly() throws Throwable {
		Dialog dialog = showDialog(new KeyView(activity), 0);
		sendKeys(KeyEvent.KEYCODE_BACK);
		waitForFocus(activity.root);
		assertFalse(dialog.isShowing());
		assertFalse(activity.isFinishing());
		assertEquals("", view.events.toString());
	}

	public void testEditorActionInADialogSendsNoKeyToTheActivity() throws Throwable {
		final EditText edit = new EditText(activity);
		final StringBuffer keys = new StringBuffer();
		edit.setOnKeyListener(new View.OnKeyListener() {
			@Override
			public boolean onKey(View v, int keyCode, KeyEvent event) {
				keys.append(event.getAction()).append(KeyEvent.keyCodeToString(keyCode).substring(8)).append((event.getFlags() & KeyEvent.FLAG_EDITOR_ACTION) != 0 ? "e;" : ";");
				return true;
			}
		});
		Dialog dialog = showDialog(edit, WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				edit.requestFocus();
				edit.onEditorAction(EditorInfo.IME_ACTION_GO);
			}
		});
		waitFor("editor key", new Condition() {
			@Override
			public boolean holds() {
				return keys.length() >= 16;
			}
		});
		assertEquals("0ENTERe;1ENTERe;", keys.toString());
		assertEquals("", view.events.toString());
		dismiss(dialog);
	}

	public void testSearchKeyAsksTheActivity() {
		activity.handlesSearch = true;
		sendKeys(KeyEvent.KEYCODE_SEARCH);
		assertEquals("+SEARCH-SEARCH", view.events.toString());
		assertEquals(1, activity.searches);
		assertTrue(activity.searchHasEvent);
	}

	public void testSearchKeyWithoutASearchActivityKeepsTheAppOpen() throws IOException {
		sendKeys(KeyEvent.KEYCODE_SEARCH);
		assertEquals("+SEARCH-SEARCH", view.events.toString());
		assertEquals(1, activity.searches);
		assertFalse(activity.isFinishing());
		closeAssistant();
	}

	private void closeAssistant() throws IOException {
		ResolveInfo assistant = activity.getPackageManager().resolveActivity(new Intent(Intent.ACTION_ASSIST), 0);
		if (assistant == null)
			return;
		long end = SystemClock.uptimeMillis() + 5000;
		while (activity.root.hasWindowFocus() && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(20);
		ParcelFileDescriptor output = getInstrumentation().getUiAutomation().executeShellCommand("am force-stop " + assistant.activityInfo.packageName);
		new ParcelFileDescriptor.AutoCloseInputStream(output).read();
		waitForFocus(activity.root);
	}
}
