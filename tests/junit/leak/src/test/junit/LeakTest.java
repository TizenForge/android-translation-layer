package test.junit;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Debug;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.util.Log;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/** A closed activity, dialog or popup must not stay in memory. */
public class LeakTest extends InstrumentationTestCase {
	private static final int ROUNDS = 10;
	private static final int WAIT_MILLIS = 20000;

	public static class PlainActivity extends Activity {
		volatile boolean focused;

		View content() {
			ImageView image = new ImageView(this);
			Bitmap bitmap = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888);
			bitmap.eraseColor(Color.BLUE);
			image.setImageBitmap(bitmap);
			ObjectAnimator animator = ObjectAnimator.ofFloat(image, View.ALPHA, 0, 1);
			animator.setRepeatCount(ValueAnimator.INFINITE);
			animator.start();
			return image;
		}

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			FrameLayout root = new FrameLayout(this);
			root.addView(content());
			root.addView(new EditText(this), new FrameLayout.LayoutParams(300, 100));
			setContentView(root);
		}

		@Override
		public void onWindowFocusChanged(boolean hasFocus) {
			super.onWindowFocusChanged(hasFocus);
			focused |= hasFocus;
		}
	}

	public static class SurfaceActivity extends PlainActivity {
		@Override
		View content() {
			return new SurfaceView(this);
		}
	}

	public static class TextureActivity extends PlainActivity {
		@Override
		View content() {
			return new TextureView(this);
		}
	}

	interface Use {
		void run(PlainActivity activity, List<WeakReference<Object>> closed) throws Exception;
	}

	private void use(Class<? extends PlainActivity> type, Use use, List<WeakReference<Object>> closed) throws Exception {
		Context context = getInstrumentation().getTargetContext();
		final PlainActivity activity = (PlainActivity)getInstrumentation().startActivitySync(
		    new Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
		long end = SystemClock.uptimeMillis() + WAIT_MILLIS;
		while (!activity.focused && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(20);
		assertTrue("no window focus", activity.focused);
		if (use != null)
			use.run(activity, closed);
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				activity.finish();
			}
		});
		while (!activity.isDestroyed() && SystemClock.uptimeMillis() < end)
			SystemClock.sleep(20);
		assertTrue("not destroyed", activity.isDestroyed());
		closed.add(new WeakReference<Object>(activity));
	}

	private static int alive(List<WeakReference<Object>> closed) {
		int count = 0;
		for (WeakReference<Object> reference : closed)
			count += reference.get() != null ? 1 : 0;
		return count;
	}

	// The system can keep the newest object of a kind until the next one replaces it.
	private void check(Class<? extends PlainActivity> type, Use use, int kinds) throws Exception {
		List<WeakReference<Object>> closed = new ArrayList<>();
		for (int i = 0; i < ROUNDS; i++) {
			use(type, use, closed);
			if (i == 1 || i == ROUNDS - 1) {
				collect(closed, kinds);
				Log.i("LeakTest", getName() + " round " + i + " alive " + alive(closed) + " of " + closed.size() + " native KB " + Debug.getNativeHeapAllocatedSize() / 1024);
			}
		}
		StringBuilder names = new StringBuilder();
		for (int i = 0; i < closed.size(); i++) {
			Object object = closed.get(i).get();
			if (object != null)
				names.append(i).append(' ').append(object.getClass().getName()).append(", ");
		}
		if (alive(closed) > kinds) {
			Debug.dumpHprofData(getInstrumentation().getTargetContext().getFilesDir() + "/" + getName() + ".hprof");
			fail("in memory: " + names);
		}
	}

	private void collect(List<WeakReference<Object>> closed, int kinds) {
		long end = SystemClock.uptimeMillis() + 10000;
		do {
			getInstrumentation().waitForIdleSync();
			Runtime.getRuntime().gc();
			System.runFinalization();
			SystemClock.sleep(100);
		} while (alive(closed) > kinds && SystemClock.uptimeMillis() < end);
	}

	public void testActivity() throws Exception {
		check(PlainActivity.class, null, 1);
	}

	public void testSurfaceView() throws Exception {
		check(SurfaceActivity.class, null, 1);
	}

	public void testTextureView() throws Exception {
		check(TextureActivity.class, null, 1);
	}

	public void testDialog() throws Exception {
		check(PlainActivity.class, new Use() {
			@Override
			public void run(final PlainActivity activity, final List<WeakReference<Object>> closed) {
				getInstrumentation().runOnMainSync(new Runnable() {
					@Override
					public void run() {
						AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("a").setItems(new String[] {"b", "c"}, null).show();
						closed.add(new WeakReference<Object>(dialog));
						dialog.dismiss();
					}
				});
			}
		}, 2);
	}

	public void testPopupWindow() throws Exception {
		check(PlainActivity.class, new Use() {
			@Override
			public void run(final PlainActivity activity, final List<WeakReference<Object>> closed) {
				getInstrumentation().runOnMainSync(new Runnable() {
					@Override
					public void run() {
						TextView text = new TextView(activity);
						PopupWindow popup = new PopupWindow(text, 200, 100, true);
						popup.showAtLocation(activity.getWindow().getDecorView(), 0, 0, 0);
						closed.add(new WeakReference<Object>(text));
						popup.dismiss();
					}
				});
			}
		}, 2);
	}

	public void testToast() throws Exception {
		check(PlainActivity.class, new Use() {
			@Override
			public void run(final PlainActivity activity, List<WeakReference<Object>> closed) {
				getInstrumentation().runOnMainSync(new Runnable() {
					@Override
					public void run() {
						Toast toast = Toast.makeText(activity, "a", Toast.LENGTH_SHORT);
						toast.show();
						toast.cancel();
					}
				});
			}
		}, 1);
	}
}
