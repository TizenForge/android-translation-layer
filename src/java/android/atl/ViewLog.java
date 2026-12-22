package android.atl;

import android.graphics.drawable.Drawable;
import android.text.method.PasswordTransformationMethod;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManagerGlobal;
import android.widget.Checkable;
import android.widget.TextView;

// The logs of the view tree and of the focused view, which the TV tools read.
public final class ViewLog {
	private ViewLog() {}

	public static void logTree() {
		for (View root : WindowManagerGlobal.getInstance().getWindowViews())
			logTree(root, "");
	}

	private static void logTree(View view, String indent) {
		Log.i("AtlViewTree", indent + view.getClass().getName() + " " + name(view) + " " + view.getLeft() + "," + view.getTop() + " " + view.getWidth() + "x" + view.getHeight() + (view.getVisibility() != View.VISIBLE ? " hidden" : "") + (view.isFocused() ? " FOCUSED" : view.hasFocus() ? " has-focus" : "") + (view.isFocusable() ? " focusable" : "") + state(view));
		if (view instanceof ViewGroup) {
			ViewGroup group = (ViewGroup)view;
			for (int i = 0; i < group.getChildCount(); i++)
				logTree(group.getChildAt(i), indent + "  ");
		}
	}

	private static String state(View view) {
		StringBuilder state = new StringBuilder();
		if (!view.isEnabled())
			state.append(" disabled");
		if (view instanceof Checkable && ((Checkable)view).isChecked())
			state.append(" checked");
		if (view instanceof TextView && !(((TextView)view).getTransformationMethod() instanceof PasswordTransformationMethod))
			state.append(" text=").append(((TextView)view).getText().toString().replace("\n", "\\n"));
		return state.toString();
	}

	private static View focusedView() {
		for (View root : WindowManagerGlobal.getInstance().getWindowViews())
			if (root.hasWindowFocus())
				return root.findFocus();
		return null;
	}

	public static void logFocus(final int key) {
		final View focus = focusedView();
		if (focus == null) {
			Log.i("AtlFocus", "key " + key + " focus none");
			return;
		}
		int[] location = new int[2];
		focus.getLocationOnScreen(location);
		StringBuilder chain = new StringBuilder();
		View view = focus;
		for (int i = 0; i < 3 && view != null; i++) {
			chain.append(i == 0 ? "" : " < ").append(view.getClass().getSimpleName()).append(name(view));
			view = view.getParent() instanceof View ? (View)view.getParent() : null;
		}
		Drawable background = focus.getBackground();
		boolean drawableFocused = false;
		if (background != null)
			for (int state : background.getState())
				drawableFocused |= state == android.R.attr.state_focused;
		Log.i("AtlFocus", "key " + key + " focus " + chain + " at " + location[0] + "," + location[1] + " " + focus.getWidth() + "x" + focus.getHeight()
			+ " scale " + focus.getScaleX() + (focus.isSelected() ? " selected" : "") + " background " + (background == null ? "none" : background.getClass().getSimpleName() + (drawableFocused ? " focused" : " unfocused")));
		focus.postDelayed(new Runnable() {
			@Override
			public void run() {
				Log.i("AtlFocus", "key " + key + " after 500 ms " + focus.getClass().getSimpleName() + name(focus) + " scale " + focus.getScaleX() + " alpha " + focus.getAlpha() + (focus.isFocused() ? " focused" : " not focused"));
			}
		}, 500);
	}

	private static String name(View view) {
		try {
			if (view.getId() > 0)
				return "#" + view.getResources().getResourceEntryName(view.getId());
		} catch (Exception e) {}
		return "";
	}
}
