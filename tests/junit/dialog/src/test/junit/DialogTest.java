package test.junit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.TypedArray;
import android.os.Bundle;
import android.test.UiThreadTest;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;

public class DialogTest extends WindowCase {
	private static final int OTHER_ID = 0x7f0a0002;

	private static boolean floating(Context context) {
		TypedArray array = context.obtainStyledAttributes(new int[] {android.R.attr.windowIsFloating});
		boolean floating = array.getBoolean(0, false);
		array.recycle();
		return floating;
	}

	private static String dim(Window window) {
		WindowManager.LayoutParams params = window.getAttributes();
		return ((params.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0) + " " + params.dimAmount;
	}

	private static void back(Dialog dialog) {
		dialog.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0));
		dialog.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0));
	}

	private static DialogInterface.OnDismissListener dismissLog(final EventLog log) {
		return new DialogInterface.OnDismissListener() {
			@Override
			public void onDismiss(DialogInterface dialog) {
				log.add("dismissed");
			}
		};
	}

	@UiThreadTest
	public void testThemeSetsIfTheWindowFloats() {
		Dialog plain = new Dialog(activity);
		assertNotSame(activity, plain.getContext());
		assertFalse(floating(activity));
		assertTrue(floating(plain.getContext()));
		assertTrue(floating(new Dialog(activity, android.R.style.Theme_Material_Light_Dialog).getContext()));
		assertFalse(floating(new Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar).getContext()));
	}

	@UiThreadTest
	public void testThemeAndAppSetTheDim() {
		assertEquals("false 1.0", dim(activity.getWindow()));
		assertEquals("false 1.0", dim(new Dialog(activity, android.R.style.Theme_Panel).getWindow()));
		Window window = new LogDialog(activity).getWindow();
		assertEquals("true 0.6", dim(window));
		window.setDimAmount(0.25f);
		assertEquals("true 0.25", dim(window));
		window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
		assertEquals("false 0.25", dim(window));
		window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
		assertEquals("true 0.25", dim(window));
	}

	@UiThreadTest
	public void testContentKeepsTheParamsOfItsLayout() {
		WindowManager.LayoutParams host = activity.getWindow().getAttributes();
		assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, host.width);
		assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, host.height);
		Dialog dialog = new Dialog(activity);
		dialog.setContentView(android.R.layout.simple_list_item_1);
		ViewGroup.LayoutParams params = dialog.findViewById(android.R.id.text1).getLayoutParams();
		assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, params.width);
		assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, params.height);
	}

	@UiThreadTest
	public void testRequiredViewMustExist() {
		final Dialog dialog = new LogDialog(activity);
		View extra = new View(activity);
		extra.setId(OTHER_ID);
		assertFails(IllegalArgumentException.class, "ID does not reference a View inside this Dialog", new Runnable() {
			@Override
			public void run() {
				dialog.requireViewById(OTHER_ID);
			}
		});
		dialog.addContentView(extra, new ViewGroup.LayoutParams(10, 10));
		assertSame(extra, dialog.requireViewById(OTHER_ID));
	}

	@UiThreadTest
	public void testBuilderMakesANewDialogEachTime() {
		AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle("title").setMessage("message");
		AlertDialog first = builder.create();
		assertNotSame(first, builder.create());
		assertSame(builder.getContext(), first.getContext());
		TypedArray array = first.getContext().obtainStyledAttributes(new int[] {android.R.attr.windowIsFloating, android.R.attr.windowMinWidthMajor});
		assertTrue(array.getBoolean(0, false));
		assertEquals(TypedValue.TYPE_FRACTION, array.peekValue(1).type);
		array.recycle();
	}

	@UiThreadTest
	public void testDialogIsCreatedOnce() {
		final int[] created = new int[1];
		Dialog dialog = new Dialog(activity) {
			@Override
			protected void onCreate(Bundle state) {
				super.onCreate(state);
				created[0]++;
				setContentView(new View(getContext()));
			}
		};
		dialog.show();
		dialog.show();
		dialog.hide();
		dialog.show();
		dialog.dismiss();
		dialog.show();
		dialog.dismiss();
		assertEquals(1, created[0]);
	}

	@UiThreadTest
	public void testHiddenDialogIsNotShowing() {
		Dialog dialog = new LogDialog(activity);
		dialog.show();
		assertTrue(dialog.isShowing());
		dialog.hide();
		assertFalse(dialog.isShowing());
		dialog.show();
		assertTrue(dialog.isShowing());
		dialog.dismiss();
		assertFalse(dialog.isShowing());
		dialog.show();
		assertTrue(dialog.isShowing());
		dialog.dismiss();
	}

	public void testEventsOfADialog() {
		final LogDialog dialog = show(newDialog());
		dialog.events.await("start,attach,focus");
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.dismiss();
				assertFalse(dialog.decor().isAttachedToWindow());
			}
		});
		dialog.events.await("start,attach,focus,detach,stop");
	}

	public void testCancelTellsTheListenerLaterAndOnce() {
		final LogDialog dialog = newDialog();
		final EventLog log = new EventLog();
		dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
			@Override
			public void onCancel(DialogInterface canceled) {
				log.add("canceled");
			}
		});
		dialog.setOnDismissListener(dismissLog(log));
		show(dialog);
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.cancel();
				dialog.cancel();
				dialog.dismiss();
				log.add("returned");
			}
		});
		idle();
		assertEquals("returned,canceled,dismissed", log.toString());
	}

	public void testShowTellsTheListenerLater() {
		final LogDialog dialog = newDialog();
		final EventLog log = new EventLog();
		dialog.setOnShowListener(new DialogInterface.OnShowListener() {
			@Override
			public void onShow(DialogInterface shown) {
				log.add("shown");
			}
		});
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.show();
				log.add("returned");
			}
		});
		log.await("returned,shown");
		dialog.dismiss();
	}

	public void testDialogThatWasNeverShownHasNoDismissEvent() {
		final LogDialog dialog = newDialog();
		final EventLog log = new EventLog();
		dialog.setOnDismissListener(dismissLog(log));
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.dismiss();
				dialog.cancel();
			}
		});
		idle();
		assertEquals("", log.toString());
	}

	public void testBackNeedsBothKeyEvents() {
		final LogDialog dialog = show(newDialog());
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0));
				assertTrue(dialog.isShowing());
				back(dialog);
				assertFalse(dialog.isShowing());
			}
		});
	}

	public void testBackLeavesADialogThatIsNotCancelable() {
		final LogDialog dialog = show(newDialog());
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.setCancelable(false);
				back(dialog);
				assertTrue(dialog.isShowing());
				dialog.setCanceledOnTouchOutside(true);
				back(dialog);
				assertFalse(dialog.isShowing());
			}
		});
	}

	@UiThreadTest
	public void testKeyListenerComesFirst() {
		final int[] calls = new int[1];
		Dialog dialog = new LogDialog(activity);
		dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
			@Override
			public boolean onKey(DialogInterface source, int code, KeyEvent event) {
				calls[0]++;
				return code == KeyEvent.KEYCODE_DPAD_CENTER;
			}
		});
		assertTrue(dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)));
		assertEquals(1, calls[0]);
	}

	public void testDialogIsWiderThanItsContent() {
		LogDialog dialog = show(newDialog());
		assertTrue(dialog.decor().getWidth() > 100);
		assertTrue(dialog.decor().getWidth() < activity.getWindow().getDecorView().getWidth());
		dialog.dismiss();
	}

	public void testLayoutAndGravityPlaceTheDialog() {
		final LogDialog dialog = newDialog();
		onMain(new Runnable() {
			@Override
			public void run() {
				dialog.getWindow().setGravity(Gravity.TOP | Gravity.LEFT);
				dialog.getWindow().setLayout(300, 200);
			}
		});
		show(dialog);
		awaitLayout(dialog.decor());
		assertEquals(300, dialog.decor().getWidth());
		assertEquals(200, dialog.decor().getHeight());
		assertEquals(0, location(dialog.decor())[0]);
		assertEquals(0, location(dialog.decor())[1]);
		dialog.dismiss();
	}

	private static View focusable(Context context) {
		View view = new View(context);
		view.setFocusableInTouchMode(true);
		return view;
	}

	public void testEachWindowHasItsOwnCurrentFocus() {
		final View first = focusable(activity);
		final View second = focusable(activity);
		final LogDialog dialog = newDialog();
		onMain(new Runnable() {
			@Override
			public void run() {
				activity.root.addView(first, 10, 10);
				activity.root.addView(second, 10, 10);
			}
		});
		awaitLayout(second);
		onMain(new Runnable() {
			@Override
			public void run() {
				second.requestFocus();
				assertSame(second, activity.getCurrentFocus());
				assertSame(second, activity.getWindow().getCurrentFocus());
				first.requestFocus();
				assertSame(first, activity.getCurrentFocus());
				assertNull(dialog.getCurrentFocus());
			}
		});
		show(dialog);
		onMain(new Runnable() {
			@Override
			public void run() {
				View content = ((ViewGroup)dialog.findViewById(android.R.id.content)).getChildAt(0);
				content.requestFocus();
				assertSame(content, dialog.getCurrentFocus());
				assertSame(first, activity.getCurrentFocus());
				dialog.dismiss();
			}
		});
	}

	public void testDialogNeedsAnOpenActivity() {
		final HostActivity closed = launch(HostActivity.Floating.class);
		finish(closed);
		onMain(new Runnable() {
			@Override
			public void run() {
				assertCannotShow(closed, "");
				assertCannotShow(activity.getApplicationContext(), "token null is not valid; is your activity running?");
			}
		});
	}

	private static void assertCannotShow(Context context, String message) {
		final Dialog dialog = new Dialog(context);
		assertFails(WindowManager.BadTokenException.class, message, new Runnable() {
			@Override
			public void run() {
				dialog.show();
			}
		});
		assertTrue(dialog.isShowing());
	}

	@UiThreadTest
	public void testDecorOfAWindowIsMadeLate() {
		Dialog dialog = new Dialog(activity);
		assertNull(dialog.getWindow().peekDecorView());
		View decor = dialog.getWindow().getDecorView();
		assertSame(decor, dialog.getWindow().peekDecorView());
		assertSame(activity.getWindow().getDecorView(), activity.getWindow().peekDecorView());
	}
}
