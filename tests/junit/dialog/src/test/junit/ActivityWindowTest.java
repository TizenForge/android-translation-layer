package test.junit;

import android.content.Context;
import android.test.UiThreadTest;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.widget.FrameLayout;

public class ActivityWindowTest extends WindowCase {
	private String name;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		name = activity.getPackageName() + "/" + HostActivity.class.getName();
	}

	private WindowManager applicationManager() {
		return (WindowManager)activity.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
	}

	private String title(WindowManager manager, LayoutParams params) {
		View view = new View(activity);
		try {
			manager.addView(view, params);
			manager.removeViewImmediate(view);
		} catch (WindowManager.BadTokenException e) {
			return "refused " + params.getTitle();
		}
		return params.getTitle().toString();
	}

	@UiThreadTest
	public void testWindowWithoutATitleGetsOne() {
		WindowManager manager = activity.getWindowManager();
		assertEquals(name, activity.getWindow().getAttributes().getTitle());
		assertEquals(name, title(manager, params(LayoutParams.TYPE_APPLICATION)));
		assertEquals("Panel:" + name, title(manager, params(LayoutParams.TYPE_APPLICATION_PANEL)));
		assertEquals("refused Sys2003:" + name, title(manager, params(LayoutParams.TYPE_SYSTEM_ALERT)));
		assertEquals("refused ", title(applicationManager(), params(LayoutParams.TYPE_APPLICATION_PANEL)));
		LayoutParams named = params(LayoutParams.TYPE_APPLICATION_PANEL);
		named.setTitle("Mine");
		assertEquals("Mine", title(manager, named));
	}

	public void testWindowsOfADialog() {
		final LogDialog dialog = show(newDialog());
		assertEquals(name, dialog.getWindow().getAttributes().getTitle());
		onMain(new Runnable() {
			@Override
			public void run() {
				assertEquals("Panel", title(dialog.getWindow().getWindowManager(), params(LayoutParams.TYPE_APPLICATION_PANEL)));
				dialog.dismiss();
			}
		});
	}

	public void testTokensOfTheWindowsOfAnActivity() {
		final View window = new View(activity);
		final View panel = new View(activity);
		View decor = activity.getWindow().getDecorView();
		addWindow(window, params(LayoutParams.TYPE_APPLICATION));
		addWindow(panel, params(LayoutParams.TYPE_APPLICATION_PANEL));
		assertSame(activity.getWindow().getAttributes().token, ((LayoutParams)window.getLayoutParams()).token);
		assertSame(decor.getWindowToken(), ((LayoutParams)panel.getLayoutParams()).token);
		assertNotSame(decor.getWindowToken(), window.getWindowToken());
		assertNotSame(decor.getWindowToken(), window.getApplicationWindowToken());
		assertNotSame(decor.getWindowToken(), panel.getWindowToken());
		assertSame(decor.getWindowToken(), panel.getApplicationWindowToken());
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.getWindowManager().removeView(panel);
				activity.getWindowManager().removeView(window);
			}
		});
	}

	private void assertRefused(Class<? extends RuntimeException> type, String message, final WindowManager manager, final View view, final ViewGroup.LayoutParams params) {
		assertFails(type, message, new Runnable() {
			@Override
			public void run() {
				manager.addView(view, params);
			}
		});
	}

	private void assertRefused(Class<? extends RuntimeException> type, String message, int windowType) {
		View view = new View(activity);
		assertRefused(type, message, activity.getWindowManager(), view, params(windowType));
		assertFalse(view.isAttachedToWindow());
		assertNull(view.getParent());
	}

	@UiThreadTest
	public void testReservedTypesAreRefused() {
		String noToken = "token null is not valid; is your activity running?";
		assertRefused(WindowManager.BadTokenException.class, noToken, LayoutParams.TYPE_WALLPAPER);
		assertRefused(WindowManager.BadTokenException.class, noToken, LayoutParams.TYPE_INPUT_METHOD);
		assertRefused(WindowManager.BadTokenException.class, "permission denied for window type 2002", LayoutParams.TYPE_PHONE);
		assertRefused(WindowManager.BadTokenException.class, "permission denied for window type 2000", LayoutParams.TYPE_STATUS_BAR);
		assertRefused(WindowManager.BadTokenException.class, " has already been added", LayoutParams.TYPE_APPLICATION_STARTING);
		assertRefused(WindowManager.InvalidDisplayException.class, "the specified display can not be found", 2037);
		assertRefused(SecurityException.class, "does not have android.permission.STATUS_BAR_SERVICE.", 2024);
	}

	@UiThreadTest
	public void testAppWindowCannotUseTheTokenOfAWindow() {
		LayoutParams params = params(LayoutParams.TYPE_APPLICATION);
		params.token = activity.getWindow().getDecorView().getWindowToken();
		assertRefused(WindowManager.BadTokenException.class, "is not valid; is your activity running?", activity.getWindowManager(), new View(activity), params);
		params = params(LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG);
		params.token = activity.getWindow().getAttributes().token;
		assertRefused(WindowManager.BadTokenException.class, "is not valid; is your activity running?", activity.getWindowManager(), new View(activity), params);
	}

	@UiThreadTest
	public void testParamsMustBeOfAWindow() {
		final WindowManager manager = activity.getWindowManager();
		assertRefused(IllegalArgumentException.class, "Params must be WindowManager.LayoutParams", manager, new View(activity), new FrameLayout.LayoutParams(10, 10));
		assertFails(IllegalArgumentException.class, NO_WINDOW, new Runnable() {
			@Override
			public void run() {
				manager.updateViewLayout(new View(activity), params(LayoutParams.TYPE_APPLICATION));
			}
		});
	}
}
