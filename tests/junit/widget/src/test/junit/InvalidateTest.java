package test.junit;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.widget.ProgressBar;

public class InvalidateTest extends InstrumentationTestCase {
	static class BackgroundView extends View {
		int calls;

		BackgroundView(Context context) {
			super(context);
		}

		@Override
		public void invalidate() {
			calls++;
			super.invalidate();
			if (getBackground() != null)
				getBackground().invalidateSelf();
		}
	}

	static class IndicatorView extends ProgressBar {
		int calls;

		IndicatorView(Context context) {
			super(context, null, android.R.attr.progressBarStyleHorizontal);
		}

		@Override
		public void invalidate() {
			calls++;
			super.invalidate();
			Drawable drawable = getProgressDrawable();
			if (drawable != null)
				drawable.invalidateSelf();
		}
	}

	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testBackgroundDoesNotCallTheOverride() {
		BackgroundView view = new BackgroundView(context());
		view.setBackground(new ColorDrawable(0xff112233));
		view.calls = 0;
		view.invalidate();
		assertEquals(1, view.calls);
		view.getBackground().invalidateSelf();
		assertEquals(1, view.calls);
	}

	public void testProgressDrawableDoesNotCallTheOverride() {
		IndicatorView view = new IndicatorView(context());
		view.setProgressDrawable(new ColorDrawable(0xff112233));
		view.calls = 0;
		view.invalidate();
		assertEquals(1, view.calls);
	}

	@SuppressWarnings("deprecation")
	public void testDirtyAreaDoesNotCallTheOverride() {
		BackgroundView view = new BackgroundView(context());
		view.invalidate(0, 0, 5, 5);
		view.invalidate(new Rect(0, 0, 5, 5));
		assertEquals(0, view.calls);
	}
}
