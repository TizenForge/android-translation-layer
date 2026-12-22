package com.android.server.accessibility;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.ActivityThread;
import android.atl.AtlServiceAccess;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.graphics.Region;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.text.TextUtils;
import android.util.Log;
import android.util.SparseArray;
import android.view.IWindow;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.accessibility.IAccessibilityInteractionConnection;
import android.view.accessibility.IAccessibilityManager;
import android.view.accessibility.IAccessibilityManagerClient;
import com.android.internal.util.IntPair;
import com.android.server.wm.AtlWindowManagerService;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.xmlpull.v1.XmlPullParserException;

/**
 * The Voice Guide of the TV is the screen reader. When it is on, apps see a spoken feedback service, and this
 * service speaks the text of the focus, selection, window and announcement events through the TTS of the TV. The
 * state follows the setting of the TV while the app runs.
 *
 * The service also connects the accessibility services of the app that the user enabled in AtlServiceAccess.
 */
public final class AtlAccessibilityManagerService extends IAccessibilityManager.Default {
	private static final String TAG = "AccessibilityManagerService";
	private static final int SPOKEN_EVENTS = AccessibilityEvent.TYPE_VIEW_FOCUSED
			| AccessibilityEvent.TYPE_VIEW_SELECTED
			| AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
			| AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED
			| AccessibilityEvent.TYPE_ANNOUNCEMENT;

	private static volatile AtlAccessibilityManagerService instance;

	private final Binder binder = new Binder();
	private final List<IAccessibilityManagerClient> clients = new ArrayList<>();
	private final CopyOnWriteArrayList<AtlAccessibilityServiceConnection> connections = new CopyOnWriteArrayList<>();
	private final SparseArray<Window> windows = new SparseArray<>();
	private int lastWindow;
	private volatile boolean voiceGuide;
	private TextToSpeech tts;
	// The last text that came before the engine was ready.
	private String pending;

	public AtlAccessibilityManagerService() {
		binder.attachInterface(this, IAccessibilityManager.Stub.DESCRIPTOR);
		// The watch starts before the first read, so that no change is lost between them.
		instance = this;
		native_watch_voice_guide();
		synchronized (this) {
			voiceGuide = "1".equals(SystemProperties.native_setting(SystemProperties.SETTING_VOICE_GUIDE));
		}
	}

	private static final class Window {
		final IBinder client;
		final IAccessibilityInteractionConnection interaction;

		Window(IBinder client, IAccessibilityInteractionConnection interaction) {
			this.client = client;
			this.interaction = interaction;
		}
	}

	public static AtlAccessibilityManagerService getInstance() {
		ServiceManager.getService(Context.ACCESSIBILITY_SERVICE);
		return instance;
	}

	private static native boolean native_watch_voice_guide();

	// The backend calls this on the main thread.
	private static void onVoiceGuideChanged() {
		AtlAccessibilityManagerService service = instance;
		if (service != null)
			service.updateVoiceGuide();
	}

	private void updateVoiceGuide() {
		synchronized (this) {
			String setting = SystemProperties.native_setting(SystemProperties.SETTING_VOICE_GUIDE);
			if (setting == null || voiceGuide == "1".equals(setting))
				return;
			voiceGuide = !voiceGuide;
			if (!voiceGuide)
				stopSpeech();
		}
		notifyClients();
	}

	void notifyClients() {
		List<IAccessibilityManagerClient> changed;
		int state;
		int events;
		synchronized (this) {
			changed = new ArrayList<>(clients);
			state = state();
			events = relevantEvents();
		}
		// A client calls addClient with its own lock held, so these calls must not hold the lock of the service.
		for (IAccessibilityManagerClient client : changed) {
			try {
				client.setRelevantEventTypes(events);
				client.setState(state);
				client.notifyServicesStateChanged(getRecommendedTimeoutMillis());
			} catch (RemoteException e) {
				throw e.rethrowFromSystemServer();
			}
		}
	}

	private int state() {
		int state = voiceGuide ? AccessibilityManager.STATE_FLAG_ACCESSIBILITY_ENABLED | AccessibilityManager.STATE_FLAG_TOUCH_EXPLORATION_ENABLED : 0;
		for (AtlAccessibilityServiceConnection connection : connections)
			if (connection.connected())
				state |= AccessibilityManager.STATE_FLAG_ACCESSIBILITY_ENABLED;
		return state;
	}

	private int relevantEvents() {
		int events = voiceGuide ? SPOKEN_EVENTS : 0;
		for (AtlAccessibilityServiceConnection connection : connections)
			if (connection.connected())
				events |= connection.eventTypes();
		return events;
	}

	/** Connects the enabled services of the app and follows the setting. */
	public void watchServices(Context context) {
		context.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(AtlServiceAccess.ACCESSIBILITY_SERVICES), false, new ContentObserver(new Handler(Looper.getMainLooper())) {
			@Override
			public void onChange(boolean selfChange) {
				updateServices(context);
			}
		});
		updateServices(context);
	}

	private void updateServices(Context context) {
		Set<ComponentName> enabled = AtlServiceAccess.enabled(context, AtlServiceAccess.ACCESSIBILITY_SERVICES);
		List<AccessibilityServiceInfo> added = infos(context, AtlServiceAccess.active(context, AtlServiceAccess.ACCESSIBILITY_SERVICES));
		for (AtlAccessibilityServiceConnection connection : connections) {
			added.removeIf(info -> info.getComponentName().equals(connection.component));
			if (!enabled.contains(connection.component)) {
				connections.remove(connection);
				connection.unbind();
			}
		}
		for (AccessibilityServiceInfo info : added) {
			AtlAccessibilityServiceConnection connection = new AtlAccessibilityServiceConnection(this, info);
			connections.add(connection);
			connection.bind();
		}
		notifyClients();
	}

	private static List<AccessibilityServiceInfo> infos(Context context, List<ResolveInfo> services) {
		List<AccessibilityServiceInfo> infos = new ArrayList<>();
		for (ResolveInfo service : services) {
			try {
				infos.add(new AccessibilityServiceInfo(service, context));
			} catch (XmlPullParserException | IOException e) {
				Log.e(TAG, "Error while initializing AccessibilityServiceInfo", e);
			}
		}
		return infos;
	}

	public String describe(Context context, ResolveInfo service) {
		for (AccessibilityServiceInfo info : infos(context, java.util.Collections.singletonList(service))) {
			String description = info.loadDescription(context.getPackageManager());
			if (description != null)
				return description;
		}
		return "";
	}

	/** Gives the key to the first service that filters keys. The service then answers with resumeKey or keeps the key. */
	public static boolean filterKey(KeyEvent event) {
		AtlAccessibilityManagerService service = instance;
		if (service == null)
			return false;
		for (AtlAccessibilityServiceConnection connection : service.connections)
			if (connection.filterKey(event))
				return true;
		return false;
	}

	public static void observeKey(int keyCode) {
		AtlAccessibilityManagerService service = instance;
		if (service == null)
			return;
		long now = SystemClock.uptimeMillis();
		for (AtlAccessibilityServiceConnection connection : service.connections)
			for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
				connection.observeKey(new KeyEvent(now, now, action, keyCode, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD));
	}

	/** Tells the services that the window of another app is in front. */
	public static void showWindow(String packageName, String className) {
		AtlAccessibilityManagerService service = instance;
		if (service == null)
			return;
		AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
		event.setEventTime(SystemClock.uptimeMillis());
		event.setPackageName(packageName);
		event.setClassName(className);
		for (AtlAccessibilityServiceConnection connection : service.connections)
			connection.send(event);
	}

	@Override
	public int addAccessibilityInteractionConnection(IWindow windowToken, IBinder leashToken, IAccessibilityInteractionConnection connection, String packageName, int userId) {
		synchronized (windows) {
			windows.put(++lastWindow, new Window(windowToken.asBinder(), connection));
			return lastWindow;
		}
	}

	@Override
	public void removeAccessibilityInteractionConnection(IWindow windowToken) {
		synchronized (windows) {
			for (int i = windows.size() - 1; i >= 0; i--)
				if (windows.valueAt(i).client == windowToken.asBinder())
					windows.removeAt(i);
		}
	}

	private int activeWindow() {
		IBinder focused = AtlWindowManagerService.getInstance().getFocusedClient();
		synchronized (windows) {
			for (int i = 0; i < windows.size(); i++)
				if (windows.valueAt(i).client == focused)
					return windows.keyAt(i);
		}
		return AccessibilityWindowInfo.UNDEFINED_WINDOW_ID;
	}

	IAccessibilityInteractionConnection interaction(int windowId) {
		int id = windowId == AccessibilityWindowInfo.ACTIVE_WINDOW_ID ? activeWindow() : windowId;
		synchronized (windows) {
			Window window = windows.get(id);
			return window == null ? null : window.interaction;
		}
	}

	AccessibilityWindowInfo windowInfo(int windowId, int connectionId) {
		int active = activeWindow();
		int id = windowId == AccessibilityWindowInfo.ACTIVE_WINDOW_ID ? active : windowId;
		Window window;
		synchronized (windows) {
			window = windows.get(id);
		}
		if (window == null)
			return null;
		AccessibilityWindowInfo info = AccessibilityWindowInfo.obtain();
		info.setId(id);
		info.setType(AccessibilityWindowInfo.TYPE_APPLICATION);
		info.setLayer(id);
		info.setActive(id == active);
		info.setFocused(id == active);
		info.setRegionInScreen(new Region(AtlWindowManagerService.getInstance().getClientFrame(window.client)));
		info.setConnectionId(connectionId);
		return info;
	}

	List<AccessibilityWindowInfo> windowInfos(int connectionId) {
		List<AccessibilityWindowInfo> infos = new ArrayList<>();
		synchronized (windows) {
			for (int i = windows.size() - 1; i >= 0; i--)
				infos.add(windowInfo(windows.keyAt(i), connectionId));
		}
		return infos;
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	@Override
	public synchronized long addClient(IAccessibilityManagerClient client, int userId) {
		if (!clients.contains(client))
			clients.add(client);
		return IntPair.of(state(), relevantEvents());
	}

	@Override
	public synchronized boolean removeClient(IAccessibilityManagerClient client, int userId) {
		return clients.remove(client);
	}

	private static AccessibilityServiceInfo voiceGuideInfo() {
		AccessibilityServiceInfo info = new AccessibilityServiceInfo();
		info.setComponentName(new ComponentName("io.github.tizenforge.atl", "io.github.tizenforge.atl.VoiceGuide"));
		info.eventTypes = SPOKEN_EVENTS;
		info.feedbackType = AccessibilityServiceInfo.FEEDBACK_SPOKEN;
		info.flags = AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
		return info;
	}

	@Override
	public List<AccessibilityServiceInfo> getInstalledAccessibilityServiceList(int userId) {
		Context context = ActivityThread.currentApplication();
		List<AccessibilityServiceInfo> list = infos(context, AtlServiceAccess.installed(context, AtlServiceAccess.ACCESSIBILITY_SERVICES));
		if (voiceGuide)
			list.add(voiceGuideInfo());
		return list;
	}

	@Override
	public List<AccessibilityServiceInfo> getEnabledAccessibilityServiceList(int feedbackType, int userId) {
		List<AccessibilityServiceInfo> list = new ArrayList<>();
		for (AtlAccessibilityServiceConnection connection : connections)
			if (connection.connected() && (connection.info().feedbackType & feedbackType) != 0)
				list.add(connection.info());
		if (voiceGuide && (feedbackType & AccessibilityServiceInfo.FEEDBACK_SPOKEN) != 0)
			list.add(voiceGuideInfo());
		return list;
	}

	@Override
	public void sendAccessibilityEvent(AccessibilityEvent event, int userId) {
		for (AtlAccessibilityServiceConnection connection : connections)
			connection.send(event);
		if (!voiceGuide || (event.getEventType() & SPOKEN_EVENTS) == 0)
			return;
		StringBuilder text = new StringBuilder();
		if (!TextUtils.isEmpty(event.getContentDescription()))
			text.append(event.getContentDescription());
		else
			for (CharSequence part : event.getText())
				if (!TextUtils.isEmpty(part))
					text.append(text.length() > 0 ? " " : "").append(part);
		if (text.length() == 0)
			return;
		synchronized (this) {
			if (!voiceGuide)
				return;
			if (tts == null)
				// TextToSpeech calls the listener with its own lock held, so the listener must not take the lock of the service.
				tts = new TextToSpeech(ActivityThread.currentApplication(), status -> new Handler(Looper.getMainLooper()).post(this::speakPending));
			int mode = event.getEventType() == AccessibilityEvent.TYPE_ANNOUNCEMENT ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH;
			pending = tts.speak(text, mode, null, null) == TextToSpeech.SUCCESS ? null : text.toString();
		}
	}

	private synchronized void speakPending() {
		if (pending != null)
			tts.speak(pending, TextToSpeech.QUEUE_FLUSH, null, null);
		pending = null;
	}

	private void stopSpeech() {
		pending = null;
		if (tts != null)
			tts.stop();
	}

	@Override
	public void interrupt(int userId) {
		synchronized (this) {
			stopSpeech();
		}
	}
}
