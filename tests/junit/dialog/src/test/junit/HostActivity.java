package test.junit;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;

public class HostActivity extends Activity {
	public static class Translucent extends HostActivity {}

	public static class Floating extends HostActivity {}

	final EventLog events = new EventLog();
	final EventLog keys = new EventLog();
	FrameLayout root;
	int backs;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		root = new FrameLayout(this);
		root.addView(new View(this), new FrameLayout.LayoutParams(10, 10));
		setContentView(root);
	}

	@Override
	protected void onRestart() {
		super.onRestart();
		events.add("restart");
	}

	@Override
	protected void onStart() {
		super.onStart();
		events.add("start");
	}

	@Override
	protected void onResume() {
		super.onResume();
		events.add("resume");
	}

	@Override
	protected void onPause() {
		super.onPause();
		events.add("pause");
	}

	@Override
	protected void onStop() {
		super.onStop();
		events.add("stop");
	}

	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		events.add(hasFocus ? "focus" : "noFocus");
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		if (event.getKeyCode() == KeyEvent.KEYCODE_A)
			keys.add("activity" + event.getAction());
		return super.dispatchKeyEvent(event);
	}

	@Override
	public void onBackPressed() {
		backs++;
	}
}
