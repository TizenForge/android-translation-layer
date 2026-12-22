/* Copyright (C) 2010 The Android Open Source Project */
package com.android.server.input;

import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.InputChannel;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.InputEventSender;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import com.android.server.accessibility.AtlAccessibilityManagerService;
import com.android.server.wm.AtlWindowManagerService;
import com.android.server.wm.AtlWindowManagerService.WindowState;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;

// The input dispatcher of this process: InputDispatcher, InputState and the fallback keys of PhoneWindowManager.
public final class AtlInputDispatcher {
	private static final String TAG = "InputDispatcher";
	private static final long INPUT_DISPATCHING_TIMEOUT = 5000;
	private static final long KEY_WAITING_FOR_EVENTS_TIMEOUT = 500;
	private static final long STALE_EVENT_TIMEOUT = 10000;
	private static final int AXIS_COUNT = 48;

	public static final int INJECT_ASYNC = 0;
	public static final int INJECT_WAIT_FOR_RESULT = 1;
	public static final int INJECT_WAIT_FOR_FINISH = 2;
	private static final int INJECTION_TIMEOUT = 30000;

	private static final int CANCEL_ALL_EVENTS = 0;
	private static final int CANCEL_NON_POINTER_EVENTS = 1;
	private static final int CANCEL_FALLBACK_EVENTS = 2;

	private static final AtlInputDispatcher instance = new AtlInputDispatcher();
	private static long touchDownTime;

	private final AtlWindowManagerService windowManager = AtlWindowManagerService.getInstance();
	private final Object lock = windowManager.getLock();
	private final Handler handler = new Handler(Looper.getMainLooper(), null, true);
	private final HashMap<WindowState, Connection> connections = new HashMap<>();
	private final ArrayDeque<Entry> inbound = new ArrayDeque<>();
	private final HashMap<Long, Integer> replacedKeys = new HashMap<>();
	private final SparseArray<KeyCharacterMap.FallbackAction> fallbackActions = new SparseArray<>();
	private WindowState focusedWindow;
	private boolean pointerCaptured;
	private IBinder focusedApp;
	private WindowState touchedWindow;
	private WindowState hoverWindow;
	private long noFocusedWindowTimeout;
	private long keyWaitTimeout;
	private int unfinishedEvents;
	private int lastSeq;

	private final Runnable dispatch = new Runnable() {
		@Override
		public void run() {
			synchronized (lock) {
				dispatchInbound();
			}
		}
	};

	private AtlInputDispatcher() {}

	public static AtlInputDispatcher getInstance() {
		return instance;
	}

	private static native void nativeSendFocusEvent(InputChannel channel, boolean hasFocus, boolean inTouchMode);
	private static native void nativeSendCaptureEvent(InputChannel channel, boolean enabled);

	private static final class Injection {
		final boolean trusted;
		boolean dispatched;
		boolean succeeded;
		int pending;

		Injection(boolean trusted) {
			this.trusted = trusted;
		}
	}

	private static final class Entry {
		InputEvent event;
		int resolvedFlags;
		final Injection injection;

		Entry(InputEvent event, Injection injection) {
			this.event = event;
			this.injection = injection;
			if (event instanceof KeyEvent)
				resolvedFlags = ((KeyEvent)event).getFlags();
		}
	}

	private final class Connection extends InputEventSender {
		final WindowState win;
		final ArrayDeque<Entry> outbound = new ArrayDeque<>();
		final SparseArray<Entry> waiting = new SparseArray<>();
		final ArrayList<KeyEvent> keys = new ArrayList<>();
		final ArrayList<MotionEvent> motions = new ArrayList<>();
		final SparseIntArray fallbackKeys = new SparseIntArray();
		final Runnable publish = new Runnable() {
			@Override
			public void run() {
				synchronized (lock) {
					publish(Connection.this);
				}
			}
		};

		Connection(WindowState win) {
			super(win.inputChannel, Looper.getMainLooper());
			this.win = win;
		}

		@Override
		public void onInputEventFinished(int seq, boolean handled) {
			synchronized (lock) {
				Entry entry = waiting.get(seq);
				if (entry == null)
					return;
				waiting.remove(seq);
				boolean restart = false;
				if (entry.event instanceof KeyEvent) {
					KeyEvent key = (KeyEvent)entry.event;
					restart = afterKeyEvent(this, entry, key, handled);
					if (!restart && key.getAction() == KeyEvent.ACTION_DOWN && key.getUnicodeChar() == 0)
						android.atl.ViewLog.logFocus(key.getKeyCode());
				}
				if (restart)
					outbound.addFirst(entry);
				else
					finish(entry);
				publish(this);
				dispatchInbound();
			}
		}
	}

	private Connection connection(WindowState win) {
		Connection connection = connections.get(win);
		if (connection == null && !win.isRemoved() && win.inputChannel != null) {
			connection = new Connection(win);
			connections.put(win, connection);
		}
		return connection;
	}

	private void finish(Entry entry) {
		unfinishedEvents--;
		if (entry.injection == null)
			return;
		entry.injection.pending--;
		lock.notifyAll();
	}

	// startDispatchCycleLocked: a full channel keeps the next events until the window finishes an event.
	private void publish(Connection connection) {
		// The native sender loses the answer to an event that a different thread than that of its looper sends.
		if (!handler.getLooper().isCurrentThread()) {
			handler.post(connection.publish);
			return;
		}
		while (!connection.outbound.isEmpty()) {
			Entry entry = connection.outbound.peek();
			InputEvent event = entry.event;
			if (event instanceof KeyEvent && ((KeyEvent)event).getFlags() != entry.resolvedFlags)
				event = KeyEvent.changeFlags((KeyEvent)event, entry.resolvedFlags);
			if (++lastSeq <= 0)
				lastSeq = 1;
			boolean sent = connection.sendInputEvent(lastSeq, event);
			if (!sent && connection.waiting.size() > 0)
				return;
			connection.outbound.remove();
			if (sent) {
				connection.waiting.put(lastSeq, entry);
			} else {
				Log.e(TAG, "Dropped event because the channel of " + connection.win + " does not accept it.");
				finish(entry);
			}
		}
	}

	// InputState.trackKey and trackMotion, then startDispatchCycleLocked.
	private void send(Connection connection, Entry entry) {
		if (connection == null)
			return;
		if (entry.event instanceof KeyEvent)
			trackKey(connection, (KeyEvent)entry.event);
		else if (!trackMotion(connection, (MotionEvent)entry.event))
			return;
		if (entry.injection != null)
			entry.injection.pending++;
		unfinishedEvents++;
		connection.outbound.add(entry);
		publish(connection);
	}

	private static void trackKey(Connection connection, KeyEvent event) {
		if (event.getAction() == KeyEvent.ACTION_UP && (event.getFlags() & KeyEvent.FLAG_FALLBACK) != 0)
			for (int i = connection.fallbackKeys.size() - 1; i >= 0; i--)
				if (connection.fallbackKeys.valueAt(i) == event.getKeyCode())
					connection.fallbackKeys.removeAt(i);
		for (int i = 0; i < connection.keys.size(); i++) {
			KeyEvent key = connection.keys.get(i);
			if (key.getDeviceId() == event.getDeviceId() && key.getSource() == event.getSource() && key.getKeyCode() == event.getKeyCode() && key.getScanCode() == event.getScanCode()) {
				connection.keys.remove(i);
				break;
			}
		}
		if (event.getAction() == KeyEvent.ACTION_DOWN)
			connection.keys.add(event);
	}

	private static boolean isHovering(MotionEvent event) {
		int action = event.getActionMasked();
		return action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_HOVER_EXIT;
	}

	private static int findMotion(Connection connection, MotionEvent event, boolean hovering) {
		for (int i = 0; i < connection.motions.size(); i++) {
			MotionEvent motion = connection.motions.get(i);
			if (motion.getDeviceId() == event.getDeviceId() && motion.getSource() == event.getSource() && isHovering(motion) == hovering)
				return i;
		}
		return -1;
	}

	private static boolean isNeutral(MotionEvent event) {
		for (int axis = 0; axis < AXIS_COUNT; axis++)
			if (event.getAxisValue(axis) != 0)
				return false;
		return true;
	}

	private static boolean trackMotion(Connection connection, MotionEvent event) {
		boolean hovering = isHovering(event);
		int index = findMotion(connection, event, hovering);
		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_CANCEL:
			case MotionEvent.ACTION_HOVER_EXIT:
				if (index >= 0)
					connection.motions.remove(index);
				return index >= 0;
			case MotionEvent.ACTION_DOWN:
			case MotionEvent.ACTION_HOVER_ENTER:
			case MotionEvent.ACTION_HOVER_MOVE:
				if (index >= 0)
					connection.motions.remove(index);
				connection.motions.add(event);
				return true;
			case MotionEvent.ACTION_MOVE:
			case MotionEvent.ACTION_POINTER_DOWN:
			case MotionEvent.ACTION_POINTER_UP:
				if (event.isFromSource(InputDevice.SOURCE_CLASS_TRACKBALL))
					return true;
				if (event.isFromSource(InputDevice.SOURCE_CLASS_JOYSTICK)) {
					if (index >= 0)
						connection.motions.remove(index);
					if (!isNeutral(event))
						connection.motions.add(event);
					return true;
				}
				if (index >= 0)
					connection.motions.set(index, event);
				return index >= 0;
			default:
				return true;
		}
	}

	private static MotionEvent canceled(MotionEvent last, long now) {
		int count = last.getPointerCount();
		MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[count];
		MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
		for (int i = 0; i < count; i++) {
			last.getPointerProperties(i, properties[i] = new MotionEvent.PointerProperties());
			last.getPointerCoords(i, coords[i] = new MotionEvent.PointerCoords());
		}
		return MotionEvent.obtain(last.getDownTime(), now, isHovering(last) ? MotionEvent.ACTION_HOVER_EXIT : MotionEvent.ACTION_CANCEL, count, properties, coords, 0, 0, last.getXPrecision(), last.getYPrecision(), last.getDeviceId(), 0, last.getSource(), last.getFlags());
	}

	// InputState.synthesizeCancelationEvents. A null device or a null key code selects all of them.
	private void synthesizeCancelation(Connection connection, int mode, Integer deviceId, Integer keyCode) {
		if (connection == null)
			return;
		long now = SystemClock.uptimeMillis();
		ArrayList<InputEvent> events = new ArrayList<>();
		for (KeyEvent key : connection.keys) {
			if (keyCode != null && key.getKeyCode() != keyCode || deviceId != null && key.getDeviceId() != deviceId)
				continue;
			if (mode == CANCEL_FALLBACK_EVENTS && (key.getFlags() & KeyEvent.FLAG_FALLBACK) == 0)
				continue;
			events.add(new KeyEvent(key.getDownTime(), now, KeyEvent.ACTION_UP, key.getKeyCode(), 0, key.getMetaState(), key.getDeviceId(), key.getScanCode(), key.getFlags() | KeyEvent.FLAG_CANCELED, key.getSource()));
		}
		for (MotionEvent motion : connection.motions) {
			if (mode == CANCEL_FALLBACK_EVENTS || deviceId != null && motion.getDeviceId() != deviceId)
				continue;
			if (mode == CANCEL_NON_POINTER_EVENTS && motion.isFromSource(InputDevice.SOURCE_CLASS_POINTER))
				continue;
			events.add(canceled(motion, now));
		}
		for (InputEvent event : events)
			send(connection, new Entry(event, null));
	}

	public WindowState getFocusedWindow() {
		return focusedWindow;
	}

	// The window manager calls this with its lock.
	public void setFocusedWindow(WindowState win, boolean inTouchMode, IBinder app) {
		if (focusedApp != app) {
			focusedApp = app;
			noFocusedWindowTimeout = 0;
		}
		if (win != focusedWindow) {
			WindowState old = focusedWindow;
			focusedWindow = win;
			if (old != null && !old.isRemoved()) {
				synthesizeCancelation(connection(old), CANCEL_NON_POINTER_EVENTS, null, null);
				if (pointerCaptured)
					nativeSendCaptureEvent(old.inputChannel, false);
				nativeSendFocusEvent(old.inputChannel, false, inTouchMode);
			}
			pointerCaptured = false;
			if (win != null) {
				connection(win);
				nativeSendFocusEvent(win.inputChannel, true, inTouchMode);
			}
		}
		if (!inbound.isEmpty())
			handler.post(dispatch);
	}

	public void requestPointerCapture(IBinder token, boolean enabled) {
		synchronized (lock) {
			WindowState win = focusedWindow;
			if (win == null || win.inputChannel == null || win.inputChannel.getToken() != token || enabled == pointerCaptured)
				return;
			pointerCaptured = enabled;
			nativeSendCaptureEvent(win.inputChannel, enabled);
		}
	}

	// The window manager calls this with its lock before it disposes the channel.
	public void removeWindow(WindowState win) {
		if (win == focusedWindow) {
			focusedWindow = null;
			pointerCaptured = false;
		}
		if (win == touchedWindow)
			touchedWindow = null;
		if (win == hoverWindow)
			hoverWindow = null;
		Connection connection = connections.remove(win);
		if (connection == null)
			return;
		for (int i = 0; i < connection.waiting.size(); i++)
			finish(connection.waiting.valueAt(i));
		for (Entry entry : connection.outbound)
			finish(entry);
		connection.waiting.clear();
		connection.outbound.clear();
		connection.dispose();
		handler.post(dispatch);
	}

	private static void nativeKey(int deviceId, int source, int code, int scanCode, boolean pressed, int repeat, int metaState, int flags, long downTime, long eventTime) {
		instance.notifyKey(new KeyEvent(downTime, eventTime, pressed ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP, code, repeat, metaState, deviceId, scanCode, flags, source));
	}

	private static void nativeMotion(int deviceId, int source, int action, int metaState, int buttonState, long eventTime, int[] axes, float[] values) {
		MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
		for (int i = 0; i < axes.length; i++)
			coords.setAxisValue(axes[i], values[i]);
		instance.notifyMotion(motion(deviceId, source, action, metaState, buttonState, 0, eventTime, MotionEvent.TOOL_TYPE_UNKNOWN, coords));
	}

	private static void nativeTouch(int action, int x, int y) {
		long now = SystemClock.uptimeMillis();
		if (action == MotionEvent.ACTION_DOWN)
			touchDownTime = now;
		MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
		coords.x = x;
		coords.y = y;
		coords.pressure = 1;
		coords.size = 1;
		instance.notifyMotion(motion(0, InputDevice.SOURCE_TOUCHSCREEN, action, 0, 0, touchDownTime, now, MotionEvent.TOOL_TYPE_FINGER, coords));
	}

	private static MotionEvent motion(int deviceId, int source, int action, int metaState, int buttonState, long downTime, long eventTime, int toolType, MotionEvent.PointerCoords coords) {
		MotionEvent.PointerProperties properties = new MotionEvent.PointerProperties();
		properties.id = 0;
		properties.toolType = toolType;
		return MotionEvent.obtain(downTime, eventTime, action, 1, new MotionEvent.PointerProperties[] {properties}, new MotionEvent.PointerCoords[] {coords}, metaState, buttonState, 1, 1, deviceId, 0, source, 0);
	}

	public void notifyKey(KeyEvent event) {
		synchronized (lock) {
			KeyEvent resolved = resolveKey(event, event.getDeviceId());
			if (!AtlAccessibilityManagerService.filterKey(resolved))
				enqueue(new Entry(resolved, null));
		}
	}

	public void notifyMotion(MotionEvent event) {
		enqueue(new Entry(event, null));
	}

	public void notifyDeviceReset(int deviceId) {
		synchronized (lock) {
			for (Connection connection : connections.values().toArray(new Connection[0]))
				synthesizeCancelation(connection, CANCEL_ALL_EVENTS, deviceId, null);
		}
	}

	// accelerateMetaShortcuts, and the long press flag of dispatchKeyLocked.
	private KeyEvent resolveKey(KeyEvent event, int deviceId) {
		int keyCode = event.getKeyCode();
		int metaState = event.getMetaState();
		long replaced = (long)deviceId << 32 | keyCode;
		Integer replacement = null;
		if (event.getAction() == KeyEvent.ACTION_UP) {
			replacement = replacedKeys.remove(replaced);
		} else if ((metaState & KeyEvent.META_META_ON) != 0 && (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_ENTER)) {
			replacement = keyCode == KeyEvent.KEYCODE_DEL ? KeyEvent.KEYCODE_BACK : KeyEvent.KEYCODE_HOME;
			replacedKeys.put(replaced, replacement);
		}
		if (replacement != null) {
			keyCode = replacement;
			metaState &= ~KeyEvent.META_META_MASK;
		}
		int flags = event.getRepeatCount() == 1 ? event.getFlags() | KeyEvent.FLAG_LONG_PRESS : event.getFlags() & ~KeyEvent.FLAG_LONG_PRESS;
		return KeyEvent.obtain(event.getDownTime(), event.getEventTime(), event.getAction(), keyCode, event.getRepeatCount(), metaState, deviceId, event.getScanCode(), flags, event.getSource(), event.getDisplayId(), event.getCharacters());
	}

	private static MotionEvent.PointerCoords[] coords(MotionEvent event, int position) {
		MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[event.getPointerCount()];
		for (int i = 0; i < coords.length; i++) {
			coords[i] = new MotionEvent.PointerCoords();
			if (position < event.getHistorySize())
				event.getHistoricalPointerCoords(i, position, coords[i]);
			else
				event.getPointerCoords(i, coords[i]);
		}
		return coords;
	}

	// injectInputEvent: each sample is one event from the virtual device, and the last one has the result.
	private void addInjectedMotion(MotionEvent event, Injection injection) {
		int history = event.getHistorySize();
		MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[event.getPointerCount()];
		for (int i = 0; i < properties.length; i++)
			event.getPointerProperties(i, properties[i] = new MotionEvent.PointerProperties());
		for (int i = 0; i <= history; i++) {
			long time = i < history ? event.getHistoricalEventTime(i) : event.getEventTime();
			MotionEvent sample = MotionEvent.obtain(event.getDownTime(), time, event.getAction(), properties.length, properties, coords(event, i), event.getMetaState(), event.getButtonState(), event.getXPrecision(), event.getYPrecision(), KeyCharacterMap.VIRTUAL_KEYBOARD, event.getEdgeFlags(), event.getSource(), event.getDisplayId(), event.getFlags());
			sample.setActionButton(event.getActionButton());
			inbound.add(new Entry(sample, i < history ? null : injection));
		}
	}

	/** Continues with a key that no accessibility service kept. */
	public void resumeKey(KeyEvent event) {
		enqueue(new Entry(event, null));
	}

	private void enqueue(Entry entry) {
		synchronized (lock) {
			inbound.add(entry);
			dispatchInbound();
		}
	}

	public boolean injectInputEvent(InputEvent event, int mode) {
		return injectInputEvent(event, mode, false);
	}

	public boolean injectInputEvent(InputEvent event, int mode, boolean trusted) {
		Injection injection = new Injection(trusted);
		synchronized (lock) {
			if (event instanceof KeyEvent)
				inbound.add(new Entry(resolveKey((KeyEvent)event, KeyCharacterMap.VIRTUAL_KEYBOARD), injection));
			else
				addInjectedMotion((MotionEvent)event, injection);
			dispatchInbound();
		}
		if (mode == INJECT_ASYNC)
			return true;
		long end = SystemClock.uptimeMillis() + INJECTION_TIMEOUT;
		synchronized (lock) {
			while (!injection.dispatched || (mode == INJECT_WAIT_FOR_FINISH && injection.pending > 0)) {
				long left = end - SystemClock.uptimeMillis();
				if (left <= 0)
					return false;
				try {
					lock.wait(left);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return false;
				}
			}
			return injection.succeeded;
		}
	}

	private void dispatchInbound() {
		handler.removeCallbacks(dispatch);
		while (!inbound.isEmpty()) {
			Entry entry = inbound.peek();
			boolean succeeded;
			if (SystemClock.uptimeMillis() - entry.event.getEventTime() >= STALE_EVENT_TIMEOUT) {
				Log.i(TAG, "Dropped event because it is stale.");
				succeeded = false;
			} else if (entry.event instanceof KeyEvent && ((KeyEvent)entry.event).getKeyCode() == KeyEvent.KEYCODE_HOME) {
				// PhoneWindowManager.interceptKeyBeforeDispatching keeps this key.
				succeeded = true;
			} else if (entry.event instanceof MotionEvent && entry.event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) {
				succeeded = dispatchPointer(entry);
			} else {
				long wait = waitForFocus(entry);
				if (wait > 0) {
					handler.postDelayed(dispatch, wait);
					return;
				}
				succeeded = focusedWindow != null;
				if (succeeded)
					send(connection(focusedWindow), entry);
			}
			inbound.remove();
			if (entry.injection != null) {
				entry.injection.dispatched = true;
				entry.injection.succeeded = succeeded;
				lock.notifyAll();
			}
		}
	}

	// findFocusedWindowTargetsLocked: the time that the event must wait.
	private long waitForFocus(Entry entry) {
		long now = SystemClock.uptimeMillis();
		if (focusedWindow == null) {
			if (focusedApp == null) {
				Log.i(TAG, "Dropping event because there is no focused window or focused application.");
				return 0;
			}
			if (noFocusedWindowTimeout == 0)
				noFocusedWindowTimeout = now + INPUT_DISPATCHING_TIMEOUT;
			if (now > noFocusedWindowTimeout)
				Log.e(TAG, "Dropping event because there is no focused window");
			return Math.max(0, noFocusedWindowTimeout + 1 - now);
		}
		noFocusedWindowTimeout = 0;
		if (!(entry.event instanceof KeyEvent) || unfinishedEvents == 0) {
			keyWaitTimeout = 0;
			return 0;
		}
		if (keyWaitTimeout == 0)
			keyWaitTimeout = now + KEY_WAITING_FOR_EVENTS_TIMEOUT;
		if (now < keyWaitTimeout)
			return keyWaitTimeout - now;
		Log.w(TAG, "Dispatching key to " + focusedWindow + " even though there are other unprocessed events");
		keyWaitTimeout = 0;
		return 0;
	}

	private void sendPointer(WindowState win, Entry entry, int action) {
		MotionEvent event = MotionEvent.obtain((MotionEvent)entry.event);
		event.setAction(action);
		event.offsetLocation(-win.getFrame().left, -win.getFrame().top);
		send(connection(win), new Entry(event, entry.injection));
	}

	// findTouchedWindowTargetsLocked for one display without split touches.
	private boolean dispatchPointer(Entry entry) {
		MotionEvent event = (MotionEvent)entry.event;
		int action = event.getActionMasked();
		boolean hover = isHovering(event);
		WindowState target;
		if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_SCROLL || hover) {
			ArrayList<WindowState> outside = new ArrayList<>();
			target = windowManager.touchedWindow((int)event.getX(), (int)event.getY(), action == MotionEvent.ACTION_DOWN ? outside : null);
			WindowState entered = hover ? target : null;
			boolean enter = entered != null && entered != hoverWindow;
			if (hoverWindow != null && hoverWindow != entered && !hoverWindow.isRemoved())
				sendPointer(hoverWindow, entry, MotionEvent.ACTION_HOVER_EXIT);
			hoverWindow = entered;
			for (WindowState win : outside)
				sendPointer(win, entry, MotionEvent.ACTION_OUTSIDE);
			if (action == MotionEvent.ACTION_DOWN)
				touchedWindow = target;
			if (enter) {
				sendPointer(target, entry, MotionEvent.ACTION_HOVER_ENTER);
				if (action == MotionEvent.ACTION_HOVER_ENTER)
					return true;
			}
		} else {
			target = touchedWindow;
			if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
				touchedWindow = null;
		}
		if (target == null || target.isRemoved()) {
			Log.i(TAG, "Dropping event because there is no touchable window at (" + (int)event.getX() + ", " + (int)event.getY() + ").");
			return false;
		}
		sendPointer(target, entry, event.getAction());
		return true;
	}

	// afterKeyEventLockedInterruptible. A restarted key keeps the resolved flags, so the window gets the flags of the original key.
	private boolean afterKeyEvent(Connection connection, Entry entry, KeyEvent event, boolean handled) {
		if ((event.getFlags() & KeyEvent.FLAG_FALLBACK) != 0)
			return false;
		SparseIntArray fallbackKeys = connection.fallbackKeys;
		int originalKeyCode = event.getKeyCode();
		int fallbackKeyCode = fallbackKeys.get(originalKeyCode, -1);
		if (event.getAction() == KeyEvent.ACTION_UP)
			fallbackKeys.delete(originalKeyCode);

		if (handled) {
			if (fallbackKeyCode != -1) {
				dispatchUnhandledKey(KeyEvent.changeFlags(event, event.getFlags() | KeyEvent.FLAG_CANCELED));
				if (fallbackKeyCode != KeyEvent.KEYCODE_UNKNOWN)
					synthesizeCancelation(connection, CANCEL_FALLBACK_EVENTS, null, fallbackKeyCode);
				fallbackKeys.delete(originalKeyCode);
			}
			return false;
		}

		boolean initialDown = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
		if (fallbackKeyCode == -1 && !initialDown)
			return false;

		// NativeInputManager.dispatchUnhandledKey asks the policy for trusted events only.
		boolean trusted = entry.injection == null || entry.injection.trusted;
		KeyEvent fallback = trusted ? dispatchUnhandledKey(event) : null;
		if (initialDown) {
			fallbackKeyCode = fallback != null ? fallback.getKeyCode() : KeyEvent.KEYCODE_UNKNOWN;
			fallbackKeys.put(originalKeyCode, fallbackKeyCode);
		}

		if (fallbackKeyCode != KeyEvent.KEYCODE_UNKNOWN && (fallback == null || fallbackKeyCode != fallback.getKeyCode())) {
			synthesizeCancelation(connection, CANCEL_FALLBACK_EVENTS, null, fallbackKeyCode);
			fallback = null;
			if (event.getAction() != KeyEvent.ACTION_UP)
				fallbackKeys.put(originalKeyCode, KeyEvent.KEYCODE_UNKNOWN);
		}
		if (fallback == null)
			return false;
		entry.event = fallback;
		return true;
	}

	// PhoneWindowManager.dispatchUnhandledKey.
	private KeyEvent dispatchUnhandledKey(KeyEvent event) {
		if ((event.getFlags() & KeyEvent.FLAG_FALLBACK) != 0)
			return null;
		final int keyCode = event.getKeyCode();
		final boolean initialDown = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
		final KeyCharacterMap.FallbackAction fallbackAction;
		if (initialDown)
			fallbackAction = event.getKeyCharacterMap().getFallbackAction(keyCode, event.getMetaState());
		else
			fallbackAction = fallbackActions.get(keyCode);
		if (fallbackAction == null)
			return null;
		KeyEvent fallbackEvent = new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(), fallbackAction.keyCode, event.getRepeatCount(), fallbackAction.metaState, event.getDeviceId(), event.getScanCode(), event.getFlags() | KeyEvent.FLAG_FALLBACK, event.getSource());
		if (!interceptFallback(fallbackEvent))
			fallbackEvent = null;
		if (initialDown) {
			fallbackActions.put(keyCode, fallbackAction);
		} else if (event.getAction() == KeyEvent.ACTION_UP) {
			fallbackActions.remove(keyCode);
			fallbackAction.recycle();
		}
		return fallbackEvent;
	}

	// PhoneWindowManager.interceptFallback: the policy consumes HOME and the keyboard layout switch, so these fallback keys do not reach the window.
	private static boolean interceptFallback(KeyEvent fallbackEvent) {
		boolean initialDown = fallbackEvent.getAction() == KeyEvent.ACTION_DOWN && fallbackEvent.getRepeatCount() == 0;
		switch (fallbackEvent.getKeyCode()) {
			case KeyEvent.KEYCODE_HOME:
				return false;
			case KeyEvent.KEYCODE_SPACE:
				return (fallbackEvent.getMetaState() & (KeyEvent.META_CTRL_MASK | KeyEvent.META_META_MASK)) == 0 || !initialDown;
			case KeyEvent.KEYCODE_LANGUAGE_SWITCH:
				return !initialDown;
			default:
				return true;
		}
	}
}
