package test.junit;

import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.test.InstrumentationTestCase;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;

public class PresentationTest extends InstrumentationTestCase {
	public static class TestActivity extends Activity {}

	private Activity activity;
	private Display display;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
		display = activity.getWindowManager().getDefaultDisplay();
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		super.tearDown();
	}

	private void checkRefused(final Context context, final Display display, String message) {
		final String[] refused = {null};
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				try {
					new Presentation(context, display);
				} catch (IllegalArgumentException e) {
					refused[0] = e.getMessage();
				}
			}
		});
		assertEquals(message, refused[0]);
	}

	public void testContextAndDisplayAreNecessary() {
		checkRefused(activity, null, "display must not be null");
		checkRefused(null, display, "outerContext must not be null");
	}

	public void testDefaultDisplayIsNotForPresentations() throws Throwable {
		assertEquals(0, display.getFlags() & Display.FLAG_PRESENTATION);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				Presentation presentation = new Presentation(activity, display);
				WindowManager.LayoutParams attributes = presentation.getWindow().getAttributes();
				assertEquals(2037, attributes.type);
				assertEquals(Gravity.FILL, attributes.gravity);
				assertEquals(Display.DEFAULT_DISPLAY, presentation.getDisplay().getDisplayId());
				assertNotSame(activity, presentation.getContext());
				try {
					presentation.show();
					fail();
				} catch (WindowManager.InvalidDisplayException expected) {
					assertEquals("Unable to add window android.view.ViewRootImpl$W@H -- the specified display can not be found",
						expected.getMessage().replaceAll("@[0-9a-f]+", "@H"));
				}
				assertTrue(presentation.isShowing());
			}
		});
	}
}
