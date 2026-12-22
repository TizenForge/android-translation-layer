package test.junit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Binder;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.widget.PopupWindow;

public class WindowManagerTest extends WindowTestCase {
	private Throwable addFails(final WindowManager manager, final View view, final LayoutParams params) throws Throwable {
		final Throwable[] error = new Throwable[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				try {
					manager.addView(view, params);
					manager.removeViewImmediate(view);
				} catch (RuntimeException e) {
					error[0] = e;
				}
			}
		});
		assertNotNull("the window was added", error[0]);
		return error[0];
	}

	private void assertBadToken(String message, Throwable error) {
		assertEquals(WindowManager.BadTokenException.class, error.getClass());
		assertTrue(error.getMessage(), error.getMessage().endsWith(message));
	}

	private WindowManager applicationManager() {
		return (WindowManager)activity.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
	}

	private static LayoutParams typed(int type) {
		return new LayoutParams(100, 100, type, 0, PixelFormat.TRANSLUCENT);
	}

	public void testAppWindowNeedsTheTokenOfAnActivity() throws Throwable {
		assertBadToken("token null is not valid; is your activity running?", addFails(applicationManager(), new View(activity), typed(LayoutParams.TYPE_APPLICATION)));
		LayoutParams unknown = typed(LayoutParams.TYPE_APPLICATION);
		unknown.token = new Binder();
		assertBadToken("is not valid; is your activity running?", addFails(applicationManager(), new View(activity), unknown));
	}

	public void testPanelNeedsTheTokenOfAWindow() throws Throwable {
		LayoutParams unknown = typed(LayoutParams.TYPE_APPLICATION_PANEL);
		unknown.token = new Binder();
		assertBadToken("is not valid; is your activity running?", addFails(applicationManager(), new View(activity), unknown));
	}

	public void testPanelCannotBeInAPanel() throws Throwable {
		final View panel = new View(activity);
		addWindow(panel, panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 300, 300, 200, 100));
		LayoutParams params = typed(LayoutParams.TYPE_APPLICATION_PANEL);
		params.token = panel.getWindowToken();
		assertNotSame(activity.root.getWindowToken(), panel.getWindowToken());
		assertSame(activity.root.getWindowToken(), panel.getApplicationWindowToken());
		assertBadToken("is not valid; is your activity running?", addFails(activity.getWindowManager(), new View(activity), params));
		removeWindow(panel);
	}

	public void testDropDownOfAPopupOpensInTheWindowOfTheActivity() throws Throwable {
		final View content = new View(activity);
		final PopupWindow outer = new PopupWindow(content, 200, 100, false);
		final View innerContent = new View(activity);
		final PopupWindow inner = new PopupWindow(innerContent, 50, 50, false);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				outer.showAtLocation(activity.root, Gravity.TOP | Gravity.LEFT, 300, 300);
			}
		});
		waitForLayout(content);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				inner.showAsDropDown(content);
			}
		});
		waitForLayout(innerContent);
		assertLocation(innerContent, 300, 400);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				inner.dismiss();
				outer.dismiss();
			}
		});
	}

	public void testSystemWindowNeedsAPermission() throws Throwable {
		assertBadToken("permission denied for window type 2003", addFails(applicationManager(), new View(activity), typed(LayoutParams.TYPE_SYSTEM_ALERT)));
		assertBadToken("permission denied for window type 2000", addFails(applicationManager(), new View(activity), typed(LayoutParams.TYPE_STATUS_BAR)));
	}

	public void testToastWindowNeedsATokenOfTheSystem() throws Throwable {
		assertBadToken("token null is not valid; is your activity running?", addFails(applicationManager(), new View(activity), typed(LayoutParams.TYPE_TOAST)));
	}

	public void testWindowTypeMustExist() throws Throwable {
		assertEquals(WindowManager.InvalidDisplayException.class, addFails(applicationManager(), new View(activity), typed(5000)).getClass());
	}

	public void testViewIsInOneWindowOnly() throws Throwable {
		assertEquals(IllegalStateException.class, addFails(activity.getWindowManager(), activity.getWindow().getDecorView(), typed(LayoutParams.TYPE_APPLICATION)).getClass());
	}

	public void testWindowTypeCannotChange() throws Throwable {
		final View panel = new View(activity);
		final LayoutParams params = panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 300, 300, 200, 100);
		addWindow(panel, params);
		final Throwable[] error = new Throwable[1];
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				params.type = LayoutParams.TYPE_APPLICATION_SUB_PANEL;
				try {
					activity.getWindowManager().updateViewLayout(panel, params);
				} catch (IllegalArgumentException e) {
					error[0] = e;
				}
			}
		});
		removeWindow(panel);
		assertEquals("Window type can not be changed after the window is added.", error[0].getMessage());
	}

	private void assertLocation(final View view, final int x, final int y) {
		final int[] at = new int[2];
		final long end = android.os.SystemClock.uptimeMillis() + WAIT_MILLIS;
		do {
			getInstrumentation().runOnMainSync(new Runnable() {
				@Override
				public void run() {
					view.getLocationOnScreen(at);
				}
			});
		} while ((at[0] != x || at[1] != y) && android.os.SystemClock.uptimeMillis() < end);
		assertEquals(x + "," + y, at[0] + "," + at[1]);
	}

	private void assertFrame(LayoutParams params, int x, int y, int width, int height) throws Throwable {
		View panel = new View(activity);
		addWindow(panel, params);
		assertLocation(panel, x, y);
		assertEquals(width + "x" + height, panel.getWidth() + "x" + panel.getHeight());
		removeWindow(panel);
	}

	public void testGravityAndOffsetPlaceAPanel() throws Throwable {
		int width = activity.root.getWidth();
		int height = activity.root.getHeight();
		LayoutParams params = panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 30, 40, 200, 100);
		assertFrame(params, 30, 40, 200, 100);
		params.gravity = Gravity.BOTTOM | Gravity.RIGHT;
		assertFrame(params, width - 230, height - 140, 200, 100);
		params.gravity = Gravity.CENTER;
		assertFrame(params, (width - 200) / 2 + 30, (height - 100) / 2 + 40, 200, 100);
		params.x = 0;
		params.y = 0;
		params.gravity = Gravity.TOP | Gravity.LEFT;
		params.horizontalMargin = 0.25f;
		params.verticalMargin = 0.5f;
		assertFrame(params, width / 4, height / 2, 200, 100);
	}

	public void testPanelStaysOnTheScreen() throws Throwable {
		int width = activity.root.getWidth();
		int height = activity.root.getHeight();
		assertFrame(panelParams(LayoutParams.TYPE_APPLICATION_PANEL, width, height, 200, 100), width - 200, height - 100, 200, 100);
		assertFrame(panelParams(LayoutParams.TYPE_APPLICATION_PANEL, -50, -60, 200, 100), 0, 0, 200, 100);
	}

	public void testPanelWithoutLimitsLeavesTheScreen() throws Throwable {
		LayoutParams params = panelParams(LayoutParams.TYPE_APPLICATION_PANEL, -50, -60, 200, 100);
		params.flags = LayoutParams.FLAG_LAYOUT_NO_LIMITS;
		assertFrame(params, -50, -60, 200, 100);
	}

	public void testPanelFillsTheWindowOfTheActivity() throws Throwable {
		assertFrame(panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 0, 0, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT), 0, 0, activity.root.getWidth(), activity.root.getHeight());
	}

	public void testPanelMovesAndGrowsAfterAnUpdate() throws Throwable {
		final View panel = new View(activity);
		final LayoutParams params = panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 300, 300, 200, 100);
		addWindow(panel, params);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				params.x = 500;
				params.y = 400;
				params.width = 250;
				params.height = 150;
				activity.getWindowManager().updateViewLayout(panel, params);
			}
		});
		assertLocation(panel, 500, 400);
		waitFor("new size", new Condition() {
			@Override
			public boolean holds() {
				return panel.getWidth() == 250 && panel.getHeight() == 150;
			}
		});
		removeWindow(panel);
	}

	private View colored(int color) {
		View view = new View(activity);
		view.setBackgroundColor(color);
		return view;
	}

	public void testTypeOfAPanelSetsItsOrder() throws Throwable {
		View sub = colored(Color.GREEN);
		View panel = colored(Color.RED);
		View media = colored(Color.BLUE);
		addWindow(sub, panelParams(LayoutParams.TYPE_APPLICATION_SUB_PANEL, 300, 300, 100, 100));
		addWindow(panel, panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 300, 300, 200, 100));
		addWindow(media, panelParams(LayoutParams.TYPE_APPLICATION_MEDIA, 300, 300, 300, 100));
		assertPixel(350, 350, Color.GREEN);
		assertPixel(450, 350, Color.RED);
		assertPixel(550, 350, Color.WHITE);
		removeWindow(sub);
		assertPixel(350, 350, Color.RED);
		removeWindow(panel);
		removeWindow(media);
		assertPixel(350, 350, Color.WHITE);
	}

	public void testLaterPanelOfTheSameTypeIsAbove() throws Throwable {
		View first = colored(Color.GREEN);
		View second = colored(Color.RED);
		addWindow(first, panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 300, 300, 100, 100));
		addWindow(second, panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 300, 300, 100, 100));
		assertPixel(350, 350, Color.RED);
		removeWindow(second);
		assertPixel(350, 350, Color.GREEN);
		removeWindow(first);
	}

	public void testWindowDimsWhatIsBehindIt() throws Throwable {
		View panel = colored(Color.GREEN);
		LayoutParams params = panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 300, 300, 100, 100);
		params.flags = LayoutParams.FLAG_DIM_BEHIND;
		params.dimAmount = 0.6f;
		addWindow(panel, params);
		assertPixel(350, 350, Color.GREEN);
		assertPixel(800, 600, Color.rgb(102, 102, 102));
		removeWindow(panel);
		assertPixel(800, 600, Color.WHITE);
	}

	public void testAlphaOfAWindowBlendsIt() throws Throwable {
		View panel = colored(Color.BLACK);
		LayoutParams params = panelParams(LayoutParams.TYPE_APPLICATION_PANEL, 300, 300, 100, 100);
		params.alpha = 0.4f;
		addWindow(panel, params);
		assertPixel(350, 350, Color.rgb(153, 153, 153));
		removeWindow(panel);
	}
}
