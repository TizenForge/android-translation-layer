package test.junit;

import android.app.Activity;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SurfaceViewTest extends InstrumentationTestCase {
	public static class TestActivity extends Activity {
		FrameLayout root;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			root = new FrameLayout(this);
			setContentView(root);
		}
	}

	private static final class Events implements SurfaceHolder.Callback {
		private final List<String> events = Collections.synchronizedList(new ArrayList<String>());
		private volatile int format;
		private volatile Rect frame;

		@Override
		public void surfaceCreated(SurfaceHolder holder) {
			events.add("created " + holder.getSurface().isValid());
		}

		@Override
		public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
			this.format = format;
			frame = new Rect(holder.getSurfaceFrame());
			events.add("changed " + width + "x" + height);
		}

		@Override
		public void surfaceDestroyed(SurfaceHolder holder) {
			events.add("destroyed");
		}

		void await(final String... expected) throws Exception {
			Wait.until(Arrays.toString(expected), new Wait() {
				@Override
				boolean done() {
					return events.size() >= expected.length;
				}
			});
			assertEquals(Arrays.asList(expected), events);
			events.clear();
		}
	}

	private TestActivity activity;
	private SurfaceView view;
	private Events events;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
		events = new Events();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				view = new SurfaceView(activity);
				view.getHolder().addCallback(events);
			}
		});
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		super.tearDown();
	}

	private void attach() throws Exception {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.root.addView(view, new FrameLayout.LayoutParams(200, 100));
			}
		});
		events.await("created true", "changed 200x100");
	}

	private void setVisibility(final int visibility) {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				view.setVisibility(visibility);
			}
		});
	}

	public void testSurfaceIsNotValidBeforeTheViewIsAttached() {
		assertFalse(view.getHolder().getSurface().isValid());
	}

	public void testSurfaceHasTheSizeOfTheView() throws Exception {
		attach();
		assertEquals(new Rect(0, 0, 200, 100), events.frame);
		assertEquals(PixelFormat.RGB_565, events.format);
	}

	public void testGoneViewLosesItsSurface() throws Exception {
		attach();
		setVisibility(View.GONE);
		events.await("destroyed");
		assertFalse(view.getHolder().getSurface().isValid());
		setVisibility(View.VISIBLE);
		events.await("created true", "changed 200x100");
	}

	public void testRemovedViewLosesItsSurface() throws Exception {
		attach();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.root.removeView(view);
			}
		});
		events.await("destroyed");
		assertFalse(view.getHolder().getSurface().isValid());
	}

	public void testFrameRateDoesNotChangeTheDisplayMode() throws Exception {
		attach();
		int mode = activity.getWindowManager().getDefaultDisplay().getMode().getModeId();
		Surface surface = view.getHolder().getSurface();
		surface.setFrameRate(24f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
		surface.setFrameRate(50f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS);
		getInstrumentation().waitForIdleSync();
		assertEquals(mode, activity.getWindowManager().getDefaultDisplay().getMode().getModeId());
	}
}
