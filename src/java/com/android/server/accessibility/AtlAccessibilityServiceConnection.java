package com.android.server.accessibility;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.IAccessibilityServiceClient;
import android.accessibilityservice.IAccessibilityServiceConnection;
import android.app.ActivityThread;
import android.atl.AtlLoadedApp;
import android.atl.AtlPower;
import android.atl.AtlPowerDialog;
import android.atl.AtlServiceAccess;
import android.atl.AtlTizenApps;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Region;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseArray;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.accessibility.IAccessibilityInteractionConnection;
import android.view.accessibility.IAccessibilityInteractionConnectionCallback;
import com.android.server.input.AtlInputDispatcher;
import com.android.server.wm.AtlWindowManagerService;
import java.util.ArrayList;
import java.util.List;

/** AccessibilityServiceConnection of Android for one service of this app. It gives the windows and the keys of this app only. */
final class AtlAccessibilityServiceConnection extends IAccessibilityServiceConnection.Default implements ServiceConnection {
	private static final String TAG = "AccessibilityManagerService";
	private static int lastId;

	final ComponentName component;
	private final AtlAccessibilityManagerService manager;
	private final AccessibilityServiceInfo info;
	private final int id = ++lastId;
	private final Binder overlayToken = new Binder();
	// The keys that the service did not answer yet.
	private final SparseArray<KeyEvent> keys = new SparseArray<>();
	private int lastKey;
	private volatile IAccessibilityServiceClient client;

	AtlAccessibilityServiceConnection(AtlAccessibilityManagerService manager, AccessibilityServiceInfo info) {
		this.manager = manager;
		this.info = info;
		component = info.getComponentName();
	}

	void bind() {
		Intent intent = new Intent(AccessibilityService.SERVICE_INTERFACE).setComponent(component);
		AtlLoadedApp.getPrimaryApplication().startOrBindService(intent, this, Context.BIND_AUTO_CREATE);
	}

	void unbind() {
		IAccessibilityServiceClient old = client;
		client = null;
		if (old != null) {
			try {
				old.init(null, id, null);
			} catch (RemoteException e) {
				throw e.rethrowFromSystemServer();
			}
			AtlWindowManagerService.getInstance().removeWindowToken(overlayToken, Display.DEFAULT_DISPLAY);
		}
		AtlLoadedApp.unbindService(this);
		List<KeyEvent> waiting = new ArrayList<>();
		synchronized (keys) {
			for (int i = 0; i < keys.size(); i++)
				waiting.add(keys.valueAt(i));
			keys.clear();
		}
		for (KeyEvent event : waiting)
			AtlInputDispatcher.getInstance().resumeKey(event);
	}

	@Override
	public void onServiceConnected(ComponentName name, IBinder service) {
		IAccessibilityServiceClient connected = IAccessibilityServiceClient.Stub.asInterface(service);
		AtlWindowManagerService.getInstance().addWindowToken(overlayToken, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, Display.DEFAULT_DISPLAY, null);
		try {
			connected.init(this, id, overlayToken);
		} catch (RemoteException e) {
			throw e.rethrowFromSystemServer();
		}
		client = connected;
		Log.i(TAG, "connected " + component.flattenToShortString());
		manager.notifyClients();
	}

	@Override
	public void onServiceDisconnected(ComponentName name) {
		client = null;
		manager.notifyClients();
	}

	boolean connected() {
		return client != null;
	}

	int eventTypes() {
		return info.eventTypes;
	}

	AccessibilityServiceInfo info() {
		return info;
	}

	private boolean canReadWindows() {
		return (info.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT) != 0;
	}

	void send(AccessibilityEvent event) {
		IAccessibilityServiceClient target = client;
		if (target == null || (info.eventTypes & event.getEventType()) == 0)
			return;
		if (info.packageNames != null && info.packageNames.length > 0
				&& !java.util.Arrays.asList(info.packageNames).contains(String.valueOf(event.getPackageName())))
			return;
		AccessibilityEvent copy = AccessibilityEvent.obtain(event);
		if (canReadWindows())
			copy.setConnectionId(id);
		else
			copy.setSource(null);
		copy.setSealed(true);
		try {
			target.onAccessibilityEvent(copy, true);
		} catch (RemoteException e) {
			throw e.rethrowFromSystemServer();
		}
	}

	boolean filtersKeys() {
		return client != null && (info.flags & AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0
				&& (info.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS) != 0;
	}

	/** Shows the service a key that the TV handled already. */
	void observeKey(KeyEvent event) {
		IAccessibilityServiceClient target = client;
		if (target == null || !filtersKeys())
			return;
		int sequence;
		synchronized (keys) {
			sequence = ++lastKey;
		}
		try {
			target.onKeyEvent(event, sequence);
		} catch (RemoteException e) {
			throw e.rethrowFromSystemServer();
		}
	}

	/** The service answers on the main thread. The key then continues or ends. */
	boolean filterKey(KeyEvent event) {
		IAccessibilityServiceClient target = client;
		if (target == null || !filtersKeys())
			return false;
		int sequence;
		synchronized (keys) {
			sequence = ++lastKey;
			keys.put(sequence, event);
		}
		try {
			target.onKeyEvent(KeyEvent.obtain(event), sequence);
		} catch (RemoteException e) {
			throw e.rethrowFromSystemServer();
		}
		return true;
	}

	@Override
	public void setOnKeyEventResult(boolean handled, int sequence) {
		KeyEvent event;
		synchronized (keys) {
			event = keys.get(sequence);
			keys.remove(sequence);
		}
		if (event != null && !handled)
			AtlInputDispatcher.getInstance().resumeKey(event);
	}

	@Override
	public void setServiceInfo(AccessibilityServiceInfo changed) {
		if (changed != info)
			info.updateDynamicallyConfigurableProperties(null, changed);
		Log.i(TAG, component.getShortClassName() + " has the feedback type " + info.feedbackType + " and the flags " + info.flags);
		manager.notifyClients();
	}

	// The service runs in this process, so it gets the object itself and sets it with setServiceInfo.
	@Override
	public AccessibilityServiceInfo getServiceInfo() {
		return info;
	}

	private IAccessibilityInteractionConnection window(int windowId) {
		return canReadWindows() ? manager.interaction(windowId) : null;
	}

	private String[] packages() {
		return new String[] {component.getPackageName()};
	}

	private int fetchFlags() {
		int flags = 0;
		if ((info.flags & AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS) != 0)
			flags |= AccessibilityNodeInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
		if ((info.flags & AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS) != 0)
			flags |= AccessibilityNodeInfo.FLAG_REPORT_VIEW_IDS;
		return flags;
	}

	@Override
	public String[] findAccessibilityNodeInfoByAccessibilityId(int windowId, long nodeId, int interactionId, IAccessibilityInteractionConnectionCallback callback, int flags, long threadId, Bundle arguments) throws RemoteException {
		IAccessibilityInteractionConnection window = window(windowId);
		if (window == null)
			return null;
		window.findAccessibilityNodeInfoByAccessibilityId(nodeId, null, interactionId, callback, fetchFlags() | flags, Process.myPid(), threadId, null, arguments);
		return packages();
	}

	@Override
	public String[] findAccessibilityNodeInfosByText(int windowId, long nodeId, String text, int interactionId, IAccessibilityInteractionConnectionCallback callback, long threadId) throws RemoteException {
		IAccessibilityInteractionConnection window = window(windowId);
		if (window == null)
			return null;
		window.findAccessibilityNodeInfosByText(nodeId, text, null, interactionId, callback, fetchFlags(), Process.myPid(), threadId, null);
		return packages();
	}

	@Override
	public String[] findAccessibilityNodeInfosByViewId(int windowId, long nodeId, String viewId, int interactionId, IAccessibilityInteractionConnectionCallback callback, long threadId) throws RemoteException {
		IAccessibilityInteractionConnection window = window(windowId);
		if (window == null)
			return null;
		window.findAccessibilityNodeInfosByViewId(nodeId, viewId, null, interactionId, callback, fetchFlags(), Process.myPid(), threadId, null);
		return packages();
	}

	@Override
	public String[] findFocus(int windowId, long nodeId, int focusType, int interactionId, IAccessibilityInteractionConnectionCallback callback, long threadId) throws RemoteException {
		IAccessibilityInteractionConnection window = window(windowId);
		if (window == null)
			return null;
		window.findFocus(nodeId, focusType, null, interactionId, callback, fetchFlags(), Process.myPid(), threadId, null);
		return packages();
	}

	@Override
	public String[] focusSearch(int windowId, long nodeId, int direction, int interactionId, IAccessibilityInteractionConnectionCallback callback, long threadId) throws RemoteException {
		IAccessibilityInteractionConnection window = window(windowId);
		if (window == null)
			return null;
		window.focusSearch(nodeId, direction, null, interactionId, callback, fetchFlags(), Process.myPid(), threadId, null);
		return packages();
	}

	@Override
	public boolean performAccessibilityAction(int windowId, long nodeId, int action, Bundle arguments, int interactionId, IAccessibilityInteractionConnectionCallback callback, long threadId) throws RemoteException {
		IAccessibilityInteractionConnection window = window(windowId);
		if (window == null)
			return false;
		AtlPower.userActivity();
		window.performAccessibilityAction(nodeId, action, arguments, interactionId, callback, fetchFlags(), Process.myPid(), threadId);
		return true;
	}

	@Override
	public AccessibilityWindowInfo getWindow(int windowId) {
		return canReadWindows() ? manager.windowInfo(windowId, id) : null;
	}

	@Override
	public AccessibilityWindowInfo.WindowListSparseArray getWindows() {
		AccessibilityWindowInfo.WindowListSparseArray displays = new AccessibilityWindowInfo.WindowListSparseArray();
		if (canReadWindows() && (info.flags & AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS) != 0)
			displays.put(Display.DEFAULT_DISPLAY, manager.windowInfos(id));
		return displays;
	}

	@Override
	public List<AccessibilityNodeInfo.AccessibilityAction> getSystemActions() {
		List<AccessibilityNodeInfo.AccessibilityAction> actions = new ArrayList<>();
		actions.add(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityService.GLOBAL_ACTION_BACK, "Back"));
		if (AtlTizenApps.isLauncher())
			actions.add(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityService.GLOBAL_ACTION_HOME, "Home"));
		actions.add(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG, "Power Dialog"));
		actions.add(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "Screen Lock"));
		return actions;
	}

	@Override
	public boolean performGlobalAction(int action) {
		long now = SystemClock.uptimeMillis();
		if (action == AccessibilityService.GLOBAL_ACTION_BACK) {
			for (int keyAction : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
				AtlInputDispatcher.getInstance().resumeKey(new KeyEvent(now, now, keyAction, KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM | KeyEvent.FLAG_VIRTUAL_HARD_KEY, InputDevice.SOURCE_KEYBOARD));
			return true;
		}
		if (action == AccessibilityService.GLOBAL_ACTION_HOME && AtlTizenApps.isLauncher()) {
			Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(component.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
			ActivityThread.currentApplication().startActivity(home);
			return true;
		}
		if (action == AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) {
			AtlPowerDialog.show(ActivityThread.currentApplication());
			return true;
		}
		// The TV has no lock screen, so only the panel goes off.
		if (action == AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
			return AtlPower.run(AtlPower.SCREEN_OFF);
		Log.w(TAG, "an app of the TV cannot do the global action " + action);
		return false;
	}

	@Override
	public void disableSelf() {
		AtlServiceAccess.setEnabled(ActivityThread.currentApplication(), AtlServiceAccess.ACCESSIBILITY_SERVICES, component, false);
	}

	@Override
	public IBinder getOverlayWindowToken(int displayId) {
		return overlayToken;
	}

	@Override
	public float getMagnificationScale(int displayId) {
		return 1;
	}

	@Override
	public Region getMagnificationRegion(int displayId) {
		return new Region();
	}
}
