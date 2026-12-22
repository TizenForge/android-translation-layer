package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.widget.ImageView;

public class DrawableCrashTest extends InstrumentationTestCase {
	private static final RuntimeException ERROR = new IllegalStateException("broken");

	private static class BrokenDrawable extends ColorDrawable {
		private boolean hasSize = true;

		@Override
		public void draw(Canvas canvas) {
			throw ERROR;
		}

		@Override
		public int getIntrinsicWidth() {
			if (!hasSize)
				throw ERROR;
			return 4;
		}
	}

	private static void assertBroken(Runnable action) {
		RuntimeException error = null;
		try {
			action.run();
		} catch (RuntimeException e) {
			error = e;
		}
		assertSame(ERROR, error);
	}

	private final Canvas canvas = new Canvas(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888));

	private void assertDrawFails(final Drawable drawable) {
		drawable.setBounds(0, 0, 10, 10);
		assertBroken(new Runnable() {
			@Override
			public void run() {
				drawable.draw(canvas);
			}
		});
	}

	private void assertDrawFails(final View view) {
		view.layout(0, 0, 10, 10);
		assertBroken(new Runnable() {
			@Override
			public void run() {
				view.draw(canvas);
			}
		});
	}

	private ImageView newImage() {
		return new ImageView(getInstrumentation().getTargetContext());
	}

	public void testErrorInDrawReachesTheCaller() {
		StateListDrawable list = new StateListDrawable();
		list.addState(new int[0], new BrokenDrawable());
		assertDrawFails(list);
		View view = new View(getInstrumentation().getTargetContext());
		view.setBackground(new BrokenDrawable());
		assertDrawFails(view);
		ImageView image = newImage();
		image.setImageDrawable(new BrokenDrawable());
		assertDrawFails(image);
	}

	public void testImageReadsTheSizeOnlyOnce() {
		final BrokenDrawable drawable = new BrokenDrawable();
		drawable.hasSize = false;
		assertBroken(new Runnable() {
			@Override
			public void run() {
				newImage().setImageDrawable(drawable);
			}
		});
		drawable.hasSize = true;
		ImageView image = newImage();
		image.setImageDrawable(drawable);
		drawable.hasSize = false;
		image.measure(0, 0);
		assertEquals(4, image.getMeasuredWidth());
	}
}
