package test.junit;

import android.app.Dialog;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager.LayoutParams;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;
import android.widget.PopupWindow;

public class InputMethodManagerTest extends InputTestCase {
	private static class Editor extends View {
		final StringBuffer log = new StringBuffer();
		int created;
		int closed;

		Editor(Context context) {
			super(context);
			setFocusable(true);
			setFocusableInTouchMode(true);
		}

		@Override
		public boolean onCheckIsTextEditor() {
			return true;
		}

		@Override
		public InputConnection onCreateInputConnection(EditorInfo info) {
			info.inputType = InputType.TYPE_CLASS_TEXT;
			final int id = ++created;
			log.append("create").append(id).append(';');
			return new BaseInputConnection(this, false) {
				@Override
				public void closeConnection() {
					closed++;
					log.append("close").append(id).append(';');
					super.closeConnection();
				}
			};
		}
	}

	private InputMethodManager manager;
	private Editor first;
	private Editor second;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		manager = (InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
		first = new Editor(activity);
		second = new Editor(activity);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.root.addView(first, 400, 100);
				activity.root.addView(second, 400, 100);
				first.requestFocus();
			}
		});
		waitForActive(first);
	}

	@Override
	protected void tearDown() throws Exception {
		hide(0);
		super.tearDown();
	}

	private boolean active(final View view) {
		final boolean[] result = new boolean[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				result[0] = manager.isActive(view);
			}
		});
		return result[0];
	}

	private void waitForActive(final View view) {
		waitFor("active view", new Condition() {
			@Override
			public boolean holds() {
				return active(view);
			}
		});
	}

	private boolean show(final View view, final int flags) {
		final boolean[] result = new boolean[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				result[0] = manager.showSoftInput(view, flags);
			}
		});
		return result[0];
	}

	private boolean hide(final int flags) {
		final boolean[] result = new boolean[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				result[0] = manager.hideSoftInputFromWindow(activity.root.getWindowToken(), flags);
			}
		});
		return result[0];
	}

	private void restart(final View view) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				manager.restartInput(view);
			}
		});
		getInstrumentation().waitForIdleSync();
	}

	public void testFocusedEditorIsActive() throws Throwable {
		assertFalse(active(second));
		focus(second);
		waitForActive(second);
		assertFalse(active(first));
		assertTrue(manager.isActive());
	}

	public void testOnlyTheFocusedEditorOpensTheKeyboard() {
		assertFalse(show(second, 0));
		assertFalse(keyboardShown());
		assertTrue(show(first, 0));
		waitForKeyboard(true);
		assertTrue(hide(0));
		waitForKeyboard(false);
		assertFalse(hide(0));
	}

	public void testHideNeedsTheTokenOfTheWindow() {
		assertTrue(show(first, 0));
		waitForKeyboard(true);
		assertFalse(manager.hideSoftInputFromWindow(null, 0));
		assertTrue(keyboardShown());
	}

	public void testExplicitKeyboardStaysWhenOnlyAnImplicitOneMustHide() {
		assertTrue(show(first, 0));
		waitForKeyboard(true);
		assertFalse(hide(InputMethodManager.HIDE_IMPLICIT_ONLY));
		assertTrue(keyboardShown());
		assertTrue(hide(InputMethodManager.HIDE_NOT_ALWAYS));
		waitForKeyboard(false);
	}

	public void testForcedKeyboardStaysUnlessItMustHide() {
		assertTrue(show(first, InputMethodManager.SHOW_FORCED));
		waitForKeyboard(true);
		assertFalse(hide(InputMethodManager.HIDE_NOT_ALWAYS));
		assertFalse(hide(InputMethodManager.HIDE_IMPLICIT_ONLY));
		assertTrue(keyboardShown());
		assertTrue(hide(0));
		waitForKeyboard(false);
	}

	public void testRemovedEditorIsNotActive() throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.root.removeAllViews();
			}
		});
		waitFor("inactive view", new Condition() {
			@Override
			public boolean holds() {
				return !active(first);
			}
		});
		assertFalse(manager.isActive());
	}

	public void testRestartReplacesTheConnection() throws Throwable {
		int before = first.created;
		first.log.setLength(0);
		restart(first);
		assertEquals(before + 1, first.created);
		assertEquals("create" + (before + 1) + ";close" + before + ";", first.log.toString());
		assertTrue(active(first));
	}

	public void testRestartOfAnotherViewDoesNothing() throws Throwable {
		int before = first.created;
		restart(second);
		assertEquals(0, second.created);
		assertEquals(before, first.created);
	}

	public void testConnectionStaysOpenWhileTheKeyboardIsHidden() {
		assertTrue(show(first, 0));
		waitForKeyboard(true);
		assertTrue(hide(0));
		waitForKeyboard(false);
		assertEquals(1, first.created - first.closed);
		assertTrue(active(first));
	}

	public void testConnectionClosesWhenTheFocusLeaves() throws Throwable {
		focus(second);
		waitForActive(second);
		assertEquals(0, first.created - first.closed);
		assertEquals(1, second.created - second.closed);
		View plain = new View(activity);
		plain.setFocusable(true);
		plain.setFocusableInTouchMode(true);
		add(plain);
		focus(plain);
		waitFor("closed connection", new Condition() {
			@Override
			public boolean holds() {
				return second.created == second.closed;
			}
		});
	}

	private PopupWindow showPopup(final View content, final boolean focusable, final int inputMode) throws Throwable {
		final PopupWindow popup = new PopupWindow(content, 300, 150, focusable);
		popup.setInputMethodMode(inputMode);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				popup.showAtLocation(activity.root, Gravity.TOP | Gravity.LEFT, 500, 300);
				content.requestFocus();
			}
		});
		waitForLayout(content);
		return popup;
	}

	private void dismiss(final PopupWindow popup) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				popup.dismiss();
			}
		});
	}

	public void testEditorInAPopupTakesTheInputAndGivesItBack() throws Throwable {
		Editor inPopup = new Editor(activity);
		PopupWindow popup = showPopup(inPopup, true, PopupWindow.INPUT_METHOD_FROM_FOCUSABLE);
		waitForActive(inPopup);
		assertFalse(active(first));
		dismiss(popup);
		waitForActive(first);
		assertTrue(show(first, 0));
		waitForKeyboard(true);
	}

	public void testEditorInAPopupWithoutFocusGetsNoInput() throws Throwable {
		Editor inPopup = new Editor(activity);
		assertTrue(show(first, 0));
		waitForKeyboard(true);
		PopupWindow popup = showPopup(inPopup, false, PopupWindow.INPUT_METHOD_FROM_FOCUSABLE);
		assertTrue(inPopup.isFocused());
		assertFalse(active(inPopup));
		assertTrue(active(first));
		assertTrue(keyboardShown());
		dismiss(popup);
	}

	public void testPopupThatNeedsNoInputMethodLeavesTheEditorActive() throws Throwable {
		Editor inPopup = new Editor(activity);
		PopupWindow popup = showPopup(inPopup, true, PopupWindow.INPUT_METHOD_NOT_NEEDED);
		waitForFocus(inPopup);
		assertTrue(active(first));
		assertEquals(0, inPopup.created);
		dismiss(popup);
		waitForFocus(activity.root);
		assertTrue(active(first));
	}

	public void testDropDownKeepsTheInputOfItsField() throws Throwable {
		final AutoCompleteTextView field = new AutoCompleteTextView(activity);
		add(field);
		focus(field);
		waitForActive(field);
		assertTrue(show(field, 0));
		waitForKeyboard(true);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				field.setAdapter(new ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, new String[] {"one", "two"}));
				field.setThreshold(1);
				field.setText("o");
				field.showDropDown();
			}
		});
		waitFor("drop-down", new Condition() {
			@Override
			public boolean holds() {
				return field.isPopupShowing();
			}
		});
		assertTrue(field.isInputMethodTarget());
		assertTrue(active(field));
		assertTrue(keyboardShown());
	}

	private EditText field(int inputType, boolean softInput) throws Throwable {
		EditText edit = new EditText(activity);
		edit.setInputType(inputType);
		edit.setShowSoftInputOnFocus(softInput);
		add(edit);
		focus(edit);
		return edit;
	}

	public void testCenterKeyOpensTheKeyboard() throws Throwable {
		EditText edit = field(InputType.TYPE_CLASS_TEXT, true);
		waitForActive(edit);
		assertFalse(keyboardShown());
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		waitForKeyboard(true);
	}

	public void testTapOpensTheKeyboard() throws Throwable {
		EditText edit = field(InputType.TYPE_CLASS_TEXT, true);
		waitForActive(edit);
		focus(first);
		tap(edit);
		assertTrue(edit.isFocused());
		waitForKeyboard(true);
	}

	public void testFieldWithoutSoftInputOpensNoKeyboard() throws Throwable {
		EditText edit = field(InputType.TYPE_CLASS_TEXT, false);
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		tap(edit);
		assertTrue(edit.isFocused());
		assertFalse(keyboardShown());
	}

	public void testFieldWithoutAnInputTypeIsNoEditor() throws Throwable {
		EditText edit = field(InputType.TYPE_NULL, true);
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		tap(edit);
		assertFalse(edit.onCheckIsTextEditor());
		assertFalse(keyboardShown());
	}

	public void testDialogCanOpenWithTheKeyboard() throws Throwable {
		Editor inDialog = new Editor(activity);
		Dialog dialog = showDialog(inDialog, LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
		waitForActive(inDialog);
		waitForKeyboard(true);
		dismiss(dialog);
	}

	public void testDialogWithoutAnEditorHidesTheKeyboard() throws Throwable {
		assertTrue(show(first, 0));
		waitForKeyboard(true);
		View plain = new View(activity);
		plain.setFocusable(true);
		Dialog dialog = showDialog(plain, 0);
		waitForKeyboard(false);
		assertFalse(active(first));
		dismiss(dialog);
		waitForActive(first);
	}

	public void testDialogCanHideTheKeyboard() throws Throwable {
		assertTrue(show(first, 0));
		waitForKeyboard(true);
		Editor inDialog = new Editor(activity);
		Dialog dialog = showDialog(inDialog, LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
		waitForKeyboard(false);
		waitForActive(inDialog);
		dismiss(dialog);
	}
}
