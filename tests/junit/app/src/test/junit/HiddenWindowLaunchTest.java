package test.junit;

import java.lang.reflect.Method;

// The method is the one that ATL calls when the TV hides or shows the window. The emulator has no such method, so the tests do nothing there.
public class HiddenWindowLaunchTest extends ActivityCase {
	public static class NoHistoryActivity extends LogActivity {}

	public static class LauncherActivity extends LogActivity {}

	private static Method hostVisibility() {
		try {
			Method method = Class.forName("android.app.ActivityTaskSupervisor").getDeclaredMethod("onHostVisibility", boolean.class);
			method.setAccessible(true);
			return method;
		} catch (ReflectiveOperationException e) {
			return null;
		}
	}

	private void setVisible(final Method method, final boolean visible) {
		onMain(new Runnable() {
			@Override
			public void run() {
				try {
					method.invoke(null, visible);
				} catch (ReflectiveOperationException e) {
					throw new AssertionError(e);
				}
			}
		});
	}

	public void testLauncherActivityStartsWhenNoActivityRemains() {
		Method method = hostVisibility();
		if (method == null)
			return;
		final LogActivity first = launch(NoHistoryActivity.class, "first");
		setVisible(method, false);
		try {
			new Condition() {
				@Override
				boolean met() {
					return first.isDestroyed();
				}
			}.await();
			assertNull(LogActivity.last("LauncherActivity"));
		} finally {
			setVisible(method, true);
		}
		awaitCreated("LauncherActivity");
		awaitLog("LauncherActivity", CREATED);
	}

	public void testRemainingActivityResumes() {
		Method method = hostVisibility();
		if (method == null)
			return;
		launch(LogActivity.class, "first");
		setVisible(method, false);
		try {
			awaitLog("first", CREATED + ",pause,stop,save");
			clearLog("first");
		} finally {
			setVisible(method, true);
		}
		awaitLog("first", "restart,start,resume");
		getInstrumentation().waitForIdleSync();
		assertNull(LogActivity.last("LauncherActivity"));
	}
}
