package test.junit;

import android.app.Activity;
import android.content.Context;
import android.content.res.TypedArray;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import android.widget.TextView;

public class DecorThemeTest extends InstrumentationTestCase {
	// The manifest gives this activity a theme with a title.
	public static class ThemedActivity extends Activity {
		@Override
		protected void onCreate(Bundle state) {
			setTheme(android.R.style.Theme_DeviceDefault_NoActionBar);
			super.onCreate(state);
			setContentView(new TextView(this));
		}
	}

	private static boolean noTitle(Context context) {
		TypedArray a = context.obtainStyledAttributes(new int[] {android.R.attr.windowNoTitle});
		try {
			return a.getBoolean(0, false);
		} finally {
			a.recycle();
		}
	}

	// A Snackbar of Material on the decor view takes the theme from it and fails without the theme that the activity set.
	public void testDecorViewHasTheThemeThatTheActivitySet() {
		ThemedActivity activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), ThemedActivity.class, null);
		try {
			Context decor = activity.getWindow().getDecorView().getContext();
			assertTrue(noTitle(activity));
			assertTrue(noTitle(decor));
		} finally {
			activity.finish();
		}
	}
}
