package test.junit;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PreferredDisplayModeTest extends InstrumentationTestCase {
	public static class TestActivity extends Activity {
	}

	private static final int UNKNOWN_MODE = 9999;

	private final List<Integer> changes = Collections.synchronizedList(new ArrayList<Integer>());
	private volatile String listenerFault;
	private TestActivity activity;
	private Display display;
	private Display.Mode first;
	private Display.Mode other;

	private final DisplayManager.DisplayListener listener = new DisplayManager.DisplayListener() {
		@Override
		public void onDisplayAdded(int id) {
		}

		@Override
		public void onDisplayRemoved(int id) {
		}

		@Override
		public void onDisplayChanged(int id) {
			if (id != Display.DEFAULT_DISPLAY)
				listenerFault = "display " + id;
			if (Looper.myLooper() != Looper.getMainLooper())
				listenerFault = "thread " + Thread.currentThread().getName();
			changes.add(display.getMode().getModeId());
		}
	};

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
		DisplayManager manager = (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
		display = manager.getDisplay(Display.DEFAULT_DISPLAY);
		first = display.getMode();
		other = first;
		for (Display.Mode mode : display.getSupportedModes())
			if (mode.getModeId() != first.getModeId())
				other = mode;
		manager.registerDisplayListener(listener, new Handler(Looper.getMainLooper()));
	}

	@Override
	protected void tearDown() throws Exception {
		((DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE)).unregisterDisplayListener(listener);
		request(activity.getWindow(), 0, 0);
		awaitMode(first);
		activity.finish();
		super.tearDown();
	}

	private void request(final Window window, final int id, final float rate) {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				WindowManager.LayoutParams attributes = window.getAttributes();
				attributes.preferredDisplayModeId = id;
				attributes.preferredRefreshRate = rate;
				window.setAttributes(attributes);
			}
		});
	}

	private void awaitMode(final Display.Mode mode) throws Exception {
		Wait.until(mode.toString(), new Wait() {
			@Override
			boolean done() {
				return display.getMode().getModeId() == mode.getModeId();
			}
		});
		getInstrumentation().waitForIdleSync();
	}

	private void requestAndAwait(int id, float rate, Display.Mode expected) throws Exception {
		request(activity.getWindow(), id, rate);
		awaitMode(expected);
		assertEquals(expected.getRefreshRate(), display.getRefreshRate());
	}

	public void testWindowSelectsAModeWithItsId() throws Exception {
		for (Display.Mode mode : display.getSupportedModes())
			requestAndAwait(mode.getModeId(), 0, mode);
	}

	public void testWindowSelectsAModeWithItsRefreshRate() throws Exception {
		for (Display.Mode mode : display.getSupportedModes())
			if (mode.getPhysicalWidth() == first.getPhysicalWidth() && mode.getPhysicalHeight() == first.getPhysicalHeight())
				requestAndAwait(0, mode.getRefreshRate(), mode);
	}

	public void testIdIsStrongerThanTheRefreshRate() throws Exception {
		requestAndAwait(other.getModeId(), first.getRefreshRate(), other);
	}

	public void testUnknownRequestSelectsTheFirstMode() throws Exception {
		requestAndAwait(other.getModeId(), 0, other);
		requestAndAwait(UNKNOWN_MODE, 0, first);
		requestAndAwait(other.getModeId(), 0, other);
		requestAndAwait(0, 59.5f, first);
	}

	public void testListenerIsCalledOnceForEachChange() throws Exception {
		requestAndAwait(other.getModeId(), 0, other);
		requestAndAwait(0, 0, first);
		final List<Integer> expected = new ArrayList<Integer>();
		if (other != first) {
			expected.add(other.getModeId());
			expected.add(first.getModeId());
		}
		Wait.until("changes", new Wait() {
			@Override
			boolean done() {
				return changes.size() >= expected.size();
			}
		});
		assertEquals(expected, changes);
		assertNull(listenerFault);
	}

	public void testShownDialogIsStrongerThanTheActivity() throws Exception {
		requestAndAwait(first.getModeId(), 0, first);
		final Dialog[] dialog = new Dialog[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				dialog[0] = new Dialog(activity);
				dialog[0].setContentView(new FrameLayout(activity));
				WindowManager.LayoutParams attributes = dialog[0].getWindow().getAttributes();
				attributes.preferredDisplayModeId = other.getModeId();
				dialog[0].getWindow().setAttributes(attributes);
				dialog[0].show();
			}
		});
		awaitMode(other);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				dialog[0].hide();
			}
		});
		awaitMode(first);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				dialog[0].show();
			}
		});
		awaitMode(other);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				dialog[0].dismiss();
			}
		});
		awaitMode(first);
	}
}
