package test.junit;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

// On the desktop build, the events of actions.txt come from the host keyboard at fixed times, so the tests must run in this order.
// The emulator has no host keyboard: there the test does the same change through the Android API.
public class HostKeyboardTest extends InstrumentationTestCase {
	private static final int WAIT_MILLIS = 30000;

	public static class TestActivity extends Activity {
		LinearLayout root;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			root = new LinearLayout(this);
			root.setOrientation(LinearLayout.VERTICAL);
			root.setGravity(Gravity.BOTTOM);
			setContentView(root);
		}
	}

	interface Condition {
		boolean holds();
	}

	private TestActivity activity;
	private EditText edit;
	private TextView.OnEditorActionListener listener;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		getInstrumentation().setInTouchMode(false);
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
		waitFor("window focus", new Condition() {
			@Override
			public boolean holds() {
				return activity.root.hasWindowFocus();
			}
		});
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		super.tearDown();
	}

	private static boolean hostKeyboard() {
		try {
			Class.forName("com.android.server.inputmethod.AtlHostKeyboard");
			return true;
		} catch (ClassNotFoundException e) {
			return false;
		}
	}

	private void waitFor(String what, Condition condition) {
		long end = SystemClock.uptimeMillis() + WAIT_MILLIS;
		while (!condition.holds()) {
			if (SystemClock.uptimeMillis() > end)
				fail("no " + what);
			SystemClock.sleep(20);
		}
		getInstrumentation().waitForIdleSync();
	}

	private void openField(final String text, final int cursor) throws Throwable {
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				edit = new EditText(activity);
				edit.setInputType(InputType.TYPE_CLASS_TEXT);
				edit.setText(text);
				if (listener != null) {
					edit.setImeOptions(EditorInfo.IME_ACTION_GO);
					edit.setOnEditorActionListener(listener);
				}
				activity.root.addView(edit, new LinearLayout.LayoutParams(400, 100));
				assertTrue(edit.requestFocus());
				edit.setSelection(cursor);
			}
		});
		waitFor("layout", new Condition() {
			@Override
			public boolean holds() {
				return edit.isLaidOut() && edit.hasWindowFocus();
			}
		});
	}

	private void assertDelete(String text, int cursor, final int start, final int end, final String result, int resultCursor) throws Throwable {
		openField(text, cursor);
		if (!hostKeyboard()) {
			runTestOnUiThread(new Runnable() {
				@Override
				public void run() {
					edit.getText().delete(start, end);
				}
			});
		}
		waitFor("text " + result, new Condition() {
			@Override
			public boolean holds() {
				return edit.getText().toString().equals(result);
			}
		});
		assertEquals(resultCursor, edit.getSelectionStart());
		assertEquals(resultCursor, edit.getSelectionEnd());
	}

	public void testADeleteAfterTheCursorKeepsTheCursor() throws Throwable {
		assertDelete("abcdef", 2, 3, 5, "abcf", 2);
	}

	public void testBDeleteBeforeTheCursorMovesTheCursor() throws Throwable {
		assertDelete("abcdef", 5, 1, 3, "adef", 3);
	}

	public void testCDeleteAroundTheCursor() throws Throwable {
		assertDelete("abcdef", 3, 2, 4, "abef", 2);
	}

	public void testDDeleteCountsBytesOfUtf8() throws Throwable {
		assertDelete("a\u00e4b\u20acc", 1, 2, 4, "a\u00e4c", 1);
	}

	private int[] fieldAndPanel() {
		final int[] values = new int[2];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				View decor = activity.getWindow().getDecorView();
				WindowInsets insets = decor.getRootWindowInsets();
				int panel = insets == null ? 0 : insets.getInsets(WindowInsets.Type.ime()).bottom;
				int[] at = new int[2];
				edit.getLocationInWindow(at);
				values[0] = at[1] + edit.getHeight();
				values[1] = decor.getHeight() - panel;
			}
		});
		return values;
	}

	public void testEPanelMovesTheFieldAboveIt() throws Throwable {
		openField("", 0);
		final int bottom = fieldAndPanel()[0];
		getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
		waitFor("field above the panel", new Condition() {
			@Override
			public boolean holds() {
				int[] values = fieldAndPanel();
				return values[1] < bottom && values[0] <= values[1];
			}
		});
		if (!hostKeyboard())
			getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
		waitFor("field at the bottom", new Condition() {
			@Override
			public boolean holds() {
				int[] values = fieldAndPanel();
				return values[0] == bottom && values[1] >= bottom;
			}
		});
	}

	public void testFSelectKeyRunsTheEditorAction() throws Throwable {
		final int[] action = { EditorInfo.IME_NULL };
		listener = new TextView.OnEditorActionListener() {
			@Override
			public boolean onEditorAction(TextView view, int id, KeyEvent event) {
				action[0] = id;
				return true;
			}
		};
		openField("kodi", 4);
		if (!hostKeyboard()) {
			runTestOnUiThread(new Runnable() {
				@Override
				public void run() {
					edit.onEditorAction(EditorInfo.IME_ACTION_GO);
				}
			});
		}
		waitFor("editor action", new Condition() {
			@Override
			public boolean holds() {
				return action[0] == EditorInfo.IME_ACTION_GO;
			}
		});
	}
}
