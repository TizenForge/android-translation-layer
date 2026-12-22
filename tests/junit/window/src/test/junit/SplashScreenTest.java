package test.junit;

import android.app.Activity;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.window.SplashScreen;
import android.window.SplashScreenView;
import java.lang.reflect.Modifier;

public class SplashScreenTest extends InstrumentationTestCase {
	public static class TestActivity extends Activity implements SplashScreen.OnExitAnimationListener {
		int splashViews;

		@Override
		protected void onCreate(Bundle state) {
			super.onCreate(state);
			((ViewGroup)getWindow().getDecorView()).setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
				@Override
				public void onChildViewAdded(View parent, View child) {
					if (child instanceof SplashScreenView)
						splashViews++;
				}

				@Override
				public void onChildViewRemoved(View parent, View child) {}
			});
			setContentView(new View(this));
		}

		@Override
		public void onSplashScreenExit(SplashScreenView view) {
			view.remove();
		}
	}

	private TestActivity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		activity = launchActivity(getInstrumentation().getTargetContext().getPackageName(), TestActivity.class, null);
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		super.tearDown();
	}

	public void testActivityKeepsOneSplashScreen() {
		assertNotNull(activity.getSplashScreen());
		assertSame(activity.getSplashScreen(), activity.getSplashScreen());
	}

	public void testExitListenerCanBeSetAndCleared() {
		SplashScreen splash = activity.getSplashScreen();
		splash.setOnExitAnimationListener(activity);
		splash.clearOnExitAnimationListener();
		splash.clearOnExitAnimationListener();
	}

	public void testContentViewIsNoSplashScreenView() {
		assertEquals(0, activity.splashViews);
	}

	public void testSplashScreenViewIsFinalFrameLayout() {
		assertEquals(FrameLayout.class, SplashScreenView.class.getSuperclass());
		assertTrue(Modifier.isFinal(SplashScreenView.class.getModifiers()));
	}
}
