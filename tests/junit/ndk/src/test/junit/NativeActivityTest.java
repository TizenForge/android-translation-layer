package test.junit;

import android.app.Activity;
import android.app.Dialog;
import android.app.NativeActivity;
import android.content.DialogInterface;
import android.graphics.PixelFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class NativeActivityTest extends InstrumentationTestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static final int KEEP_SCREEN_ON = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
	private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER;
	private static final int UNHANDLED = KeyEvent.KEYCODE_A;

	private static native void setFlagsOnCreate(int flags);
	private static native void setWindowFlags(int flags, int mask);
	private static native void setWindowFormat(int format);
	private static native void finishActivity();
	private static native int createdFormat();
	private static native int windowFormat();
	private static native int drawFrame();
	private static native int contentRect(int edge);
	private static native String readAsset(boolean missing);
	private static native void readQueue();
	private static native boolean readsQueue();
	private static native int keyCount();
	private static native int key(int i, int field);

	public static class TestActivity extends NativeActivity {
		static boolean keepScreenOn;
		static boolean postInOnCreate;

		final List<String> events = Collections.synchronizedList(new ArrayList<String>());
		final List<KeyEvent> keys = Collections.synchronizedList(new ArrayList<KeyEvent>());
		volatile boolean refuseFinish;
		volatile int finishCalls;
		volatile boolean finishOnMain;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			if (keepScreenOn)
				getWindow().addFlags(KEEP_SCREEN_ON);
			if (postInOnCreate) {
				new Handler(Looper.getMainLooper()).post(new Runnable() {
					@Override
					public void run() {
						boolean flag = (getWindow().getAttributes().flags & KEEP_SCREEN_ON) != 0;
						events.add(flag ? "post with flag" : "post without flag");
					}
				});
			}
		}

		@Override
		protected void onDestroy() {
			super.onDestroy();
			events.add("destroyed");
		}

		void report(String event) {
			events.add(event);
			if (event.equals("queue created")) {
				new Thread(new Runnable() {
					@Override
					public void run() {
						readQueue();
					}
				}).start();
			}
		}

		@Override
		public boolean onKeyDown(int code, KeyEvent event) {
			keys.add(new KeyEvent(event));
			return true;
		}

		@Override
		public boolean onKeyUp(int code, KeyEvent event) {
			keys.add(new KeyEvent(event));
			return true;
		}

		@Override
		public void finish() {
			if (!refuseFinish) {
				super.finish();
				return;
			}
			finishOnMain = Looper.myLooper() == Looper.getMainLooper();
			finishCalls++;
		}
	}

	public static class TranslucentActivity extends TestActivity {}

	public static class ContentActivity extends TestActivity {
		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			TextView text = new TextView(this);
			text.setText("content");
			setContentView(text);
		}
	}

	public static class TopActivity extends Activity {
		final StringBuffer keys = new StringBuffer();

		@Override
		public boolean dispatchKeyEvent(KeyEvent event) {
			keys.append(describe(event.getKeyCode(), event.getAction(), event.getFlags()));
			return true;
		}
	}

	private TestActivity activity;

	@Override
	protected void tearDown() throws Exception {
		setFlagsOnCreate(0);
		TestActivity.keepScreenOn = false;
		TestActivity.postInOnCreate = false;
		if (activity != null) {
			activity.refuseFinish = false;
			activity.finish();
			await("destroyed");
		}
		super.tearDown();
	}

	private static String describe(int code, int action, int flags) {
		return (action == KeyEvent.ACTION_DOWN ? "+" : "-") + code + ((flags & KeyEvent.FLAG_CANCELED) != 0 ? "*" : "");
	}

	private void launch(Class<? extends TestActivity> type) throws Exception {
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), type, null);
		await("window resized");
		awaitFocus(activity);
		Wait.until("input queue", new Wait() {
			@Override
			boolean done() {
				return readsQueue();
			}
		});
	}

	private void await(final String event) throws Exception {
		Wait.until(event, new Wait() {
			@Override
			boolean done() {
				return activity.events.contains(event);
			}
		});
	}

	private static void awaitFocus(final Activity focused) throws Exception {
		Wait.until("window focus", new Wait() {
			@Override
			boolean done() {
				return focused.hasWindowFocus();
			}
		});
	}

	private List<String> events(String... names) {
		List<String> found = new ArrayList<String>(activity.events);
		found.retainAll(Arrays.asList(names));
		return found;
	}

	private int attributesFormat() {
		return activity.getWindow().getAttributes().format;
	}

	private boolean keepsScreenOn() {
		return (activity.getWindow().getAttributes().flags & KEEP_SCREEN_ON) != 0;
	}

	private void checkFormats(int created, int window, int attributes) {
		assertEquals(created, createdFormat());
		assertEquals(window, windowFormat());
		assertEquals(attributes, attributesFormat());
		assertEquals(window, drawFrame());
	}

	private void awaitFormats(final int window, final int attributes) throws Exception {
		Wait.until("format " + window + " with " + attributes, new Wait() {
			@Override
			boolean done() {
				return windowFormat() == window && attributesFormat() == attributes;
			}
		});
		assertEquals(window, drawFrame());
		assertEquals(Arrays.asList("window created"), events("window created", "window destroyed"));
	}

	private void changeFormat(int format, int window, int attributes) throws Exception {
		setWindowFormat(format);
		awaitFormats(window, attributes);
	}

	private void sendKey(int action, int code, int repeat) {
		long now = SystemClock.uptimeMillis();
		getInstrumentation().sendKeySync(new KeyEvent(now, now, action, code, repeat));
	}

	private static String nativeKeys(int from) {
		StringBuilder keys = new StringBuilder();
		for (int i = from; i < keyCount(); i++)
			keys.append(describe(key(i, 0), key(i, 1), key(i, 3)));
		return keys.toString();
	}

	private static void awaitNativeKeys(final int from, final String expected) throws Exception {
		Wait.until("native keys " + expected, new Wait() {
			@Override
			boolean done() {
				return nativeKeys(from).length() >= expected.length();
			}

			@Override
			String state() {
				return nativeKeys(from);
			}
		});
		assertEquals(expected, nativeKeys(from));
	}

	private Dialog showDialog(final StringBuffer keys) throws Exception {
		final Dialog[] dialog = {null};
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				TextView text = new TextView(activity);
				text.setText("dialog");
				dialog[0] = new Dialog(activity);
				dialog[0].setContentView(text);
				dialog[0].setOnKeyListener(new DialogInterface.OnKeyListener() {
					@Override
					public boolean onKey(DialogInterface d, int code, KeyEvent event) {
						keys.append(describe(code, event.getAction(), event.getFlags()));
						return true;
					}
				});
				dialog[0].show();
			}
		});
		Wait.until("dialog focus", new Wait() {
			@Override
			boolean done() {
				return dialog[0].getWindow().getDecorView().hasWindowFocus();
			}
		});
		return dialog[0];
	}

	private void dismiss(final Dialog dialog) throws Exception {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				dialog.dismiss();
			}
		});
		awaitFocus(activity);
	}

	public void testCallbacksFollowTheLifecycle() throws Exception {
		launch(TestActivity.class);
		assertEquals(Arrays.asList("create", "start", "resume", "queue created"), events("create", "start", "resume", "queue created"));
		assertEquals(Arrays.asList("window created", "window resized"), events("window created", "window resized", "window destroyed"));
	}

	public void testLayoutWithTheSameSizeGivesNoWindowCallback() throws Exception {
		launch(TestActivity.class);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.getWindow().getDecorView().requestLayout();
			}
		});
		getInstrumentation().waitForIdleSync();
		assertEquals(Arrays.asList("window created", "window resized"), events("window created", "window resized", "window destroyed"));
	}

	public void testContentRectIsTheContentView() throws Exception {
		launch(TestActivity.class);
		await("rect");
		View content = activity.findViewById(android.R.id.content);
		int[] location = new int[2];
		content.getLocationInWindow(location);
		assertEquals(location[0], contentRect(0));
		assertEquals(location[1], contentRect(1));
		assertEquals(location[0] + content.getWidth(), contentRect(2));
		assertEquals(location[1] + content.getHeight(), contentRect(3));
		assertTrue(content.getWidth() > 0 && content.getHeight() > 0);
	}

	public void testAssetManagerReadsTheAssetsOfTheApp() throws Exception {
		launch(TestActivity.class);
		assertEquals("native asset text", readAsset(false));
		assertNull(readAsset(true));
	}

	public void testFlagsAndFormatChangeLater() throws Exception {
		launch(TestActivity.class);
		final boolean[] atOnce = {false, false};
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				setWindowFlags(KEEP_SCREEN_ON, KEEP_SCREEN_ON);
				setWindowFormat(PixelFormat.RGBX_8888);
				atOnce[0] = keepsScreenOn();
				atOnce[1] = attributesFormat() == PixelFormat.RGBX_8888;
			}
		});
		assertFalse(atOnce[0]);
		assertFalse(atOnce[1]);
		Wait.until("flag and format", new Wait() {
			@Override
			boolean done() {
				return keepsScreenOn() && attributesFormat() == PixelFormat.RGBX_8888;
			}
		});
		setWindowFlags(0, KEEP_SCREEN_ON);
		Wait.until("no flag", new Wait() {
			@Override
			boolean done() {
				return !keepsScreenOn();
			}
		});
	}

	private void checkFinish(final int count, Runnable finish) throws Exception {
		final int[] atOnce = {-1};
		final Runnable call = finish;
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				call.run();
				atOnce[0] = activity.finishCalls;
			}
		});
		assertEquals(count - 1, atOnce[0]);
		Wait.until("finish", new Wait() {
			@Override
			boolean done() {
				return activity.finishCalls == count;
			}
		});
		assertTrue(activity.finishOnMain);
	}

	public void testNativeFinishCallsFinishLaterOnTheMainThread() throws Exception {
		launch(TestActivity.class);
		activity.refuseFinish = true;
		final Runnable finish = new Runnable() {
			@Override
			public void run() {
				finishActivity();
			}
		};
		checkFinish(1, finish);
		checkFinish(2, new Runnable() {
			@Override
			public void run() {
				Thread thread = new Thread(finish);
				thread.start();
				try {
					thread.join();
				} catch (InterruptedException e) {
					throw new RuntimeException(e);
				}
			}
		});
	}

	public void testWindowFormatFollowsTheActivity() throws Exception {
		launch(TestActivity.class);
		checkFormats(PixelFormat.RGB_565, PixelFormat.RGB_565, PixelFormat.OPAQUE);
		setWindowFlags(KEEP_SCREEN_ON, KEEP_SCREEN_ON);
		awaitFormats(PixelFormat.RGBX_8888, PixelFormat.OPAQUE);
		changeFormat(PixelFormat.RGBA_8888, PixelFormat.RGBA_8888, PixelFormat.RGBA_8888);
		changeFormat(PixelFormat.UNKNOWN, PixelFormat.RGBX_8888, PixelFormat.OPAQUE);
		changeFormat(PixelFormat.TRANSLUCENT, PixelFormat.RGBA_8888, PixelFormat.TRANSLUCENT);
		changeFormat(PixelFormat.OPAQUE, PixelFormat.RGBX_8888, PixelFormat.OPAQUE);
		changeFormat(PixelFormat.RGB_565, PixelFormat.RGB_565, PixelFormat.RGB_565);
	}

	public void testWindowFormatOfATranslucentActivity() throws Exception {
		launch(TranslucentActivity.class);
		checkFormats(PixelFormat.RGB_565, PixelFormat.RGB_565, PixelFormat.TRANSPARENT);
		setWindowFlags(KEEP_SCREEN_ON, KEEP_SCREEN_ON);
		awaitFormats(PixelFormat.RGBA_8888, PixelFormat.TRANSPARENT);
		changeFormat(PixelFormat.OPAQUE, PixelFormat.RGBX_8888, PixelFormat.OPAQUE);
		changeFormat(PixelFormat.UNKNOWN, PixelFormat.RGBA_8888, PixelFormat.TRANSPARENT);
	}

	public void testJavaFlagsInOnCreateKeepTheFormat() throws Exception {
		TestActivity.keepScreenOn = true;
		launch(TestActivity.class);
		checkFormats(PixelFormat.RGB_565, PixelFormat.RGB_565, PixelFormat.OPAQUE);
	}

	public void testNativeFlagsInOnCreateChangeTheFormat() throws Exception {
		setFlagsOnCreate(KEEP_SCREEN_ON);
		launch(TestActivity.class);
		checkFormats(PixelFormat.RGBX_8888, PixelFormat.RGBX_8888, PixelFormat.OPAQUE);
	}

	public void testHandledKeyDoesNotReachTheActivity() throws Exception {
		launch(TestActivity.class);
		sendKey(KeyEvent.ACTION_DOWN, OK, 0);
		sendKey(KeyEvent.ACTION_DOWN, OK, 1);
		sendKey(KeyEvent.ACTION_UP, OK, 0);
		awaitNativeKeys(0, "+23+23-23");
		assertEquals(0, key(0, 2));
		assertEquals(0, key(0, 3) & KeyEvent.FLAG_LONG_PRESS);
		assertEquals(1, key(1, 2));
		assertEquals(KeyEvent.FLAG_LONG_PRESS, key(1, 3) & KeyEvent.FLAG_LONG_PRESS);
		assertEquals(0, activity.keys.size());
	}

	public void testUnhandledKeyReachesTheActivity() throws Exception {
		launch(TestActivity.class);
		sendKey(KeyEvent.ACTION_DOWN, UNHANDLED, 0);
		sendKey(KeyEvent.ACTION_UP, UNHANDLED, 0);
		awaitNativeKeys(0, "+29-29");
		Wait.until("Java keys", new Wait() {
			@Override
			boolean done() {
				return activity.keys.size() >= 2;
			}
		});
		assertEquals(2, activity.keys.size());
		for (int i = 0; i < 2; i++) {
			KeyEvent event = activity.keys.get(i);
			assertEquals(event.getKeyCode(), key(i, 0));
			assertEquals(event.getAction(), key(i, 1));
			assertEquals(event.getRepeatCount(), key(i, 2));
			assertEquals(event.getFlags(), key(i, 3));
			assertEquals(event.getDeviceId(), key(i, 4));
			assertEquals(event.getSource(), key(i, 5));
			assertEquals(event.getMetaState(), key(i, 6));
			assertEquals(event.getScanCode(), key(i, 7));
		}
	}

	public void testDialogTakesTheKeys() throws Exception {
		launch(TestActivity.class);
		StringBuffer keys = new StringBuffer();
		Dialog dialog = showDialog(keys);
		sendKeys(OK);
		assertEquals("+23-23", keys.toString());
		dismiss(dialog);
		sendKeys(KeyEvent.KEYCODE_DPAD_LEFT);
		awaitNativeKeys(0, "+21-21");
	}

	public void testHeldKeyIsCanceledWhenADialogOpens() throws Exception {
		launch(TestActivity.class);
		sendKey(KeyEvent.ACTION_DOWN, OK, 0);
		awaitNativeKeys(0, "+23");
		StringBuffer keys = new StringBuffer();
		Dialog dialog = showDialog(keys);
		awaitNativeKeys(0, "+23-23*");
		sendKey(KeyEvent.ACTION_UP, OK, 0);
		dismiss(dialog);
		assertEquals("+23-23*", nativeKeys(0));
	}

	public void testActivityOnTopTakesTheKeys() throws Exception {
		launch(TestActivity.class);
		TopActivity top = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TopActivity.class, null);
		awaitFocus(top);
		sendKeys(OK);
		assertEquals("+23-23", top.keys.toString());
		top.finish();
		awaitFocus(activity);
		sendKeys(KeyEvent.KEYCODE_DPAD_LEFT);
		awaitNativeKeys(0, "+21-21");
	}

	public void testOneNativeCommandRunsBetweenTwoJavaMessages() throws Exception {
		launch(TestActivity.class);
		activity.refuseFinish = true;
		final Handler handler = new Handler(Looper.getMainLooper());
		final StringBuffer seen = new StringBuffer();
		final Runnable record = new Runnable() {
			@Override
			public void run() {
				seen.append(activity.finishCalls);
			}
		};
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				for (int i = 0; i < 3; i++) {
					finishActivity();
					handler.post(record);
				}
			}
		});
		Wait.until("three messages", new Wait() {
			@Override
			boolean done() {
				return seen.length() == 3;
			}
		});
		assertEquals("123", seen.toString());
	}

	public void testCommandOfOnCreateRunsBeforeAPostOfOnCreate() throws Exception {
		setFlagsOnCreate(KEEP_SCREEN_ON);
		TestActivity.postInOnCreate = true;
		launch(TestActivity.class);
		Wait.until("post", new Wait() {
			@Override
			boolean done() {
				return !events("post with flag", "post without flag").isEmpty();
			}
		});
		assertEquals(Arrays.asList("post with flag"), events("post with flag", "post without flag"));
	}

	public void testSubclassWithItsOwnContentViewGetsTheNativeWindow() throws Exception {
		launch(ContentActivity.class);
		assertEquals(Arrays.asList("window created", "window resized"), events("window created", "window resized", "window destroyed"));
		assertTrue(activity.findViewById(android.R.id.content) != null);
		checkFormats(PixelFormat.RGB_565, PixelFormat.RGB_565, PixelFormat.OPAQUE);
	}
}
