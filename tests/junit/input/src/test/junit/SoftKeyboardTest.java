package test.junit;

import android.app.Dialog;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

public class SoftKeyboardTest extends InputTestCase {
	private EditText edit;
	private final StringBuffer actions = new StringBuffer();

	private void openKeyboard(int imeOptions, String text) throws Throwable {
		edit = new EditText(activity);
		edit.setInputType(InputType.TYPE_CLASS_TEXT);
		edit.setImeOptions(imeOptions);
		edit.setText(text);
		edit.setOnEditorActionListener(new TextView.OnEditorActionListener() {
			@Override
			public boolean onEditorAction(TextView view, int actionId, KeyEvent event) {
				actions.append(actionId).append(event == null ? ";" : "k;");
				return true;
			}
		});
		add(edit);
		focus(edit);
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		waitForKeyboard(true);
	}

	private void waitForText(final String text) {
		waitFor("text " + text, new Condition() {
			@Override
			public boolean holds() {
				return edit.getText().toString().equals(text);
			}
		});
	}

	private void pressCenterAfterRight(int count) {
		for (int i = 0; i < count; i++)
			sendKeys(KeyEvent.KEYCODE_DPAD_RIGHT);
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
	}

	public void testArrowsAndCenterTypeLetters() throws Throwable {
		openKeyboard(EditorInfo.IME_ACTION_SEARCH, "");
		pressCenterAfterRight(0);
		waitForText("t");
		pressCenterAfterRight(1);
		waitForText("ty");
		assertEquals(2, edit.getSelectionStart());
		assertEquals("", actions.toString());
	}

	public void testDeleteKeyTakesTheLastLetter() throws Throwable {
		openKeyboard(EditorInfo.IME_ACTION_SEARCH, "");
		pressCenterAfterRight(0);
		waitForText("t");
		sendKeys("2*DPAD_UP");
		pressCenterAfterRight(6);
		waitForText("");
	}

	private void assertActionKeySends(int action) throws Throwable {
		openKeyboard(action, "");
		pressCenterAfterRight(7);
		waitFor("editor action", new Condition() {
			@Override
			public boolean holds() {
				return actions.length() > 0;
			}
		});
		assertEquals(action + ";", actions.toString());
	}

	public void testSearchKeyOfTheKeyboardSendsTheAction() throws Throwable {
		assertActionKeySends(EditorInfo.IME_ACTION_SEARCH);
	}

	public void testGoKeyOfTheKeyboardSendsTheAction() throws Throwable {
		assertActionKeySends(EditorInfo.IME_ACTION_GO);
	}

	public void testNextKeyOfTheKeyboardSendsTheAction() throws Throwable {
		assertActionKeySends(EditorInfo.IME_ACTION_NEXT);
	}

	public void testKeyboardKeepsTheTextOfTheField() throws Throwable {
		openKeyboard(EditorInfo.IME_ACTION_DONE, "ab");
		pressCenterAfterRight(0);
		waitFor("longer text", new Condition() {
			@Override
			public boolean holds() {
				return edit.length() == 3;
			}
		});
		assertEquals("abt", edit.getText().toString());
	}

	public void testBackClosesTheKeyboardOnly() throws Throwable {
		openKeyboard(EditorInfo.IME_ACTION_SEARCH, "");
		sendKeys(KeyEvent.KEYCODE_BACK);
		waitForKeyboard(false);
		assertFalse(activity.isFinishing());
		assertTrue(edit.isFocused());
	}

	public void testDialogTakesTheKeysFromTheKeyboard() throws Throwable {
		openKeyboard(EditorInfo.IME_ACTION_SEARCH, "");
		final int[] clicks = new int[1];
		final Button button = new Button(activity);
		button.setOnClickListener(new android.view.View.OnClickListener() {
			@Override
			public void onClick(android.view.View view) {
				clicks[0]++;
			}
		});
		Dialog dialog = showDialog(button, 0);
		waitForKeyboard(false);
		focusInDialog(button);
		sendKeys(KeyEvent.KEYCODE_DPAD_CENTER);
		assertEquals(1, clicks[0]);
		assertEquals("", edit.getText().toString());
		dismiss(dialog);
	}

	private void focusInDialog(final Button button) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				button.setFocusableInTouchMode(true);
				button.requestFocus();
			}
		});
	}
}
