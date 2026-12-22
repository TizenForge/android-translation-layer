package test.junit;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.os.Handler;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class GamepadActivity extends Activity implements InputManager.InputDeviceListener {
	static final int VENDOR = 0x045e;

	final List<KeyEvent> keys = Collections.synchronizedList(new ArrayList<KeyEvent>());
	final List<MotionEvent> motions = Collections.synchronizedList(new ArrayList<MotionEvent>());
	final StringBuffer dialogKeys = new StringBuffer();
	final StringBuffer order = new StringBuffer();
	volatile InputDevice pad;
	volatile boolean padIsListed;
	volatile boolean padIsEnabled;
	volatile boolean[] padHasKeys;
	volatile boolean removed;
	volatile boolean listedAfterRemoval;
	volatile boolean foundAfterRemoval;
	private InputManager manager;
	private boolean openDialog;

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		TextView text = new TextView(this);
		text.setText("gamepad");
		setContentView(text);
		manager = (InputManager) getSystemService(INPUT_SERVICE);
		manager.registerInputDeviceListener(this, new Handler());
		for (int id : manager.getInputDeviceIds())
			onInputDeviceAdded(id);
	}

	@Override
	protected void onDestroy() {
		manager.unregisterInputDeviceListener(this);
		super.onDestroy();
	}

	private boolean isListed(int id) {
		for (int listed : manager.getInputDeviceIds())
			if (listed == id)
				return true;
		return false;
	}

	@Override
	public void onInputDeviceAdded(int id) {
		InputDevice device = manager.getInputDevice(id);
		if (pad != null || device == null || device.getVendorId() != VENDOR)
			return;
		padIsListed = isListed(id);
		padIsEnabled = device.isEnabled();
		padHasKeys = device.hasKeys(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_START,
			KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_A);
		pad = device;
	}

	@Override
	public void onInputDeviceChanged(int id) {}

	@Override
	public void onInputDeviceRemoved(int id) {
		if (pad == null || id != pad.getId())
			return;
		listedAfterRemoval = isListed(id);
		foundAfterRemoval = manager.getInputDevice(id) != null;
		removed = true;
	}

	static String describe(KeyEvent event) {
		String action = event.getAction() == KeyEvent.ACTION_DOWN ? "+" : "-";
		return action + KeyEvent.keyCodeToString(event.getKeyCode()).substring(8) + (event.isCanceled() ? "*" : "") + " ";
	}

	@Override
	public boolean dispatchKeyEvent(KeyEvent event) {
		keys.add(new KeyEvent(event));
		order.append(describe(event));
		int code = event.getKeyCode();
		if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BUTTON_START)
			return true;
		if (code == KeyEvent.KEYCODE_BUTTON_MODE) {
			openDialog = true;
			return true;
		}
		if (openDialog && code == KeyEvent.KEYCODE_DPAD_RIGHT && event.getAction() == KeyEvent.ACTION_DOWN) {
			openDialog = false;
			showDialog();
		}
		return super.dispatchKeyEvent(event);
	}

	@Override
	public boolean dispatchGenericMotionEvent(MotionEvent event) {
		motions.add(MotionEvent.obtain(event));
		order.append(event.getActionMasked() == MotionEvent.ACTION_CANCEL ? "cancel " : "motion ");
		return super.dispatchGenericMotionEvent(event);
	}

	private void showDialog() {
		TextView text = new TextView(this);
		text.setText("dialog");
		Dialog dialog = new Dialog(this);
		dialog.setContentView(text);
		dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
			@Override
			public boolean onKey(DialogInterface d, int code, KeyEvent event) {
				dialogKeys.append(describe(event));
				return false;
			}
		});
		dialog.show();
	}
}
