package test.junit;

import android.app.Dialog;
import android.content.Context;
import android.view.KeyEvent;
import android.view.View;

class LogDialog extends Dialog {
	final EventLog events = new EventLog();
	final EventLog keys = new EventLog();

	LogDialog(Context context) {
		super(context);
		View content = new View(context);
		content.setFocusable(true);
		content.setFocusableInTouchMode(true);
		content.setMinimumWidth(100);
		content.setMinimumHeight(50);
		setContentView(content);
	}

	@Override
	protected void onStart() {
		super.onStart();
		events.add("start");
	}

	@Override
	protected void onStop() {
		super.onStop();
		events.add("stop");
	}

	@Override
	public void onAttachedToWindow() {
		super.onAttachedToWindow();
		events.add("attach");
	}

	@Override
	public void onDetachedFromWindow() {
		super.onDetachedFromWindow();
		events.add("detach");
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		events.add(hasFocus ? "focus" : "noFocus");
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		if (event.getKeyCode() == KeyEvent.KEYCODE_A)
			keys.add("dialog" + event.getAction());
		return super.dispatchKeyEvent(event);
	}

	View decor() {
		return getWindow().getDecorView();
	}
}
