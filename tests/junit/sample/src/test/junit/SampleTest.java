package test.junit;

import android.content.Context;
import android.graphics.Rect;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

public class SampleTest extends InstrumentationTestCase {
	private Context context() {
		return getInstrumentation().getTargetContext();
	}

	public void testRect() {
		Rect rect = new Rect(10, 20, 110, 70);
		assertEquals(100, rect.width());
		assertEquals(50, rect.height());
		assertTrue(rect.intersect(new Rect(50, 0, 200, 40)));
		assertEquals(new Rect(50, 20, 110, 40), rect);
		rect.union(new Rect(0, 0, 5, 5));
		assertEquals(new Rect(0, 0, 110, 40), rect);
	}

	public void testViewLayout() throws Throwable {
		final int[] bounds = new int[5];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				FrameLayout parent = new FrameLayout(context());
				View child = new View(context());
				parent.addView(child, new FrameLayout.LayoutParams(120, 80));
				parent.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
				               View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST));
				parent.layout(0, 0, parent.getMeasuredWidth(), parent.getMeasuredHeight());
				bounds[0] = child.getLeft();
				bounds[1] = child.getTop();
				bounds[2] = child.getWidth();
				bounds[3] = child.getHeight();
				bounds[4] = Looper.myLooper() == Looper.getMainLooper() ? 1 : 0;
			}
		});
		assertEquals(0, bounds[0]);
		assertEquals(0, bounds[1]);
		assertEquals(120, bounds[2]);
		assertEquals(80, bounds[3]);
		assertEquals(1, bounds[4]);
	}

	public void testTextView() throws Throwable {
		final String[] result = new String[2];
		getInstrumentation().runOnMainSync(new Runnable() {
			public void run() {
				TextView text = new TextView(context());
				text.setText("hello");
				text.setTextSize(20);
				text.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
				             View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST));
				result[0] = text.getText().toString();
				result[1] = text.getLineCount() + "," + (text.getMeasuredWidth() > 0) + "," + (text.getMeasuredHeight() > 0);
			}
		});
		assertEquals("hello", result[0]);
		assertEquals("1,true,true", result[1]);
	}

	public void testFailsOnPurpose() {
		assertEquals("the sum", 3, 1 + 1);
	}

	public void testThrows() {
		throw new IllegalStateException("thrown on purpose");
	}
}
