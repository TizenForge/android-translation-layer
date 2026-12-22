package com.android.server.tv;

import android.atl.AtlLoadedApp;
import android.atl.AtlPower;
import android.atl.AtlTizenApps;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Icon;
import android.media.AudioManager;
import android.media.tv.ITvInputClient;
import android.media.tv.ITvInputManager;
import android.media.tv.ITvInputManagerCallback;
import android.media.tv.TvContract;
import android.media.tv.TvInputHardwareInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Slog;
import android.view.KeyEvent;
import com.android.providers.tv.TvProvider;
import com.android.server.accessibility.AtlAccessibilityManagerService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TvInputManagerService of Android for the tuner and the HDMI ports of the TV.
 * A tune shows the input in the TV viewer, which covers the app, because the TV gives no picture of an input to another app.
 */
public final class AtlTvInputManagerService extends ITvInputManager.Default {
	private static final String TAG = "TvInputManagerService";
	private static final String PACKAGE = "org.tizen.tvinput";

	private static final class Input {
		final int port;
		final boolean connected;
		final String name;
		final TvInputInfo info;

		Input(int port, boolean connected, String name, TvInputInfo info) {
			this.port = port;
			this.connected = connected;
			this.name = name;
			this.info = info;
		}

		int state() {
			return connected ? TvInputManager.INPUT_STATE_CONNECTED : TvInputManager.INPUT_STATE_DISCONNECTED;
		}
	}

	private static final class Session extends Binder {
		final ITvInputClient client;
		final String inputId;
		final int seq;

		Session(ITvInputClient client, String inputId, int seq) {
			this.client = client;
			this.inputId = inputId;
			this.seq = seq;
		}
	}

	private static AtlTvInputManagerService instance;

	private final Context context = AtlLoadedApp.getPrimaryApplication().getApplication();
	private final List<ITvInputManagerCallback> callbacks = new ArrayList<>();
	private Map<String, Input> inputs;
	/** The input that covers the app. */
	private Input shown;

	private AtlTvInputManagerService() {}

	public static synchronized AtlTvInputManagerService getInstance() {
		if (instance == null)
			instance = new AtlTvInputManagerService();
		return instance;
	}

	private synchronized Map<String, Input> inputs() {
		if (inputs == null) {
			native_watch();
			load();
		}
		return inputs;
	}

	private synchronized void load() {
		Map<String, Input> loaded = new LinkedHashMap<>();
		Map<String, String> names = new HashMap<>();
		for (String line : native_list().split("\n")) {
			String[] fields = line.split("\t", -1);
			if (fields.length != 4)
				continue;
			int port = Integer.parseInt(fields[0]);
			TvInputInfo info = createInfo(port, fields[3]);
			loaded.put(info.getId(), new Input(port, fields[1].equals("1"), fields[2], info));
			if (!fields[2].isEmpty())
				names.put(info.getId(), fields[2]);
		}
		// putCustomLabels reads the inputs again.
		inputs = loaded;
		TvInputInfo.TvInputSettings.putCustomLabels(context, names, UserHandle.myUserId());
		Slog.i(TAG, loaded.size() + " inputs");
	}

	private TvInputInfo createInfo(int port, String icon) {
		ResolveInfo service = new ResolveInfo();
		service.serviceInfo = new ServiceInfo() {
			@Override
			public XmlResourceParser loadXmlMetaData(PackageManager pm, String name) {
				return AtlTizenApps.openTemplateXml("res/xml/tv_input.xml");
			}
		};
		service.serviceInfo.packageName = PACKAGE;
		service.serviceInfo.name = PACKAGE + (port == 0 ? ".TunerInputService" : ".HdmiInputService");
		service.serviceInfo.permission = android.Manifest.permission.BIND_TV_INPUT;
		service.serviceInfo.applicationInfo = context.getApplicationInfo();
		TvInputInfo.Builder builder = new TvInputInfo.Builder(context, service).setLabel(port == 0 ? "TV" : "HDMI " + port);
		if (port != 0) {
			builder.setTvInputHardwareInfo(new TvInputHardwareInfo.Builder()
			                                   .deviceId(port)
			                                   .type(TvInputHardwareInfo.TV_INPUT_TYPE_HDMI)
			                                   .audioType(AudioManager.DEVICE_NONE)
			                                   .hdmiPortId(port)
			                                   .build());
		}
		if (!icon.isEmpty())
			builder.setIcon(Icon.createWithFilePath(icon));
		return builder.build();
	}

	/** Shows the input that a VIEW intent for a channel names. Gives false when the intent is not for an input of the TV. */
	public static boolean start(Intent intent) {
		Uri uri = intent.getData();
		if (intent.getComponent() != null || intent.getPackage() != null || uri == null
		    || !Intent.ACTION_VIEW.equals(intent.getAction()) || !TvContract.AUTHORITY.equals(uri.getAuthority()))
			return false;
		String id = TvContract.isChannelUriForPassthroughInput(uri) ? uri.getLastPathSegment() : uri.getQueryParameter(TvContract.PARAM_INPUT);
		return id != null && getInstance().select(id);
	}

	private boolean select(String inputId) {
		Input input = inputs().get(inputId);
		if (input == null || !input.connected || !native_select(input.port))
			return false;
		synchronized (this) {
			shown = input;
		}
		return true;
	}

	/** The window of the app is hidden, so a selected input covers it now. */
	public static void onAppHidden() {
		AtlTvInputManagerService service = instance;
		if (service == null)
			return;
		Input input;
		synchronized (service) {
			input = service.shown;
		}
		if (input != null)
			AtlAccessibilityManagerService.showWindow(PACKAGE, PACKAGE + (input.port == 0 ? ".TunerInputService" : ".HdmiInputService"));
	}

	/** The app is in front again. The user pressed a key for it, except after the end of the input. */
	public static void onAppShown() {
		AtlTvInputManagerService service = instance;
		if (service != null && service.takeShown() != null)
			AtlAccessibilityManagerService.observeKey(KeyEvent.KEYCODE_HOME);
	}

	private synchronized Input takeShown() {
		Input input = shown;
		shown = null;
		return input;
	}

	// Called on the main thread after a device came or went or its name changed.
	private static void onInputsChanged() {
		getInstance().update();
	}

	private void update() {
		Map<String, Input> before;
		Map<String, Input> after;
		List<ITvInputManagerCallback> receivers;
		boolean ended;
		synchronized (this) {
			if (inputs == null)
				return;
			before = inputs;
			load();
			after = inputs;
			receivers = new ArrayList<>(callbacks);
			Input now = shown == null ? null : after.get(shown.info.getId());
			ended = shown != null && (now == null || !now.connected);
			if (ended)
				shown = null;
		}
		for (Map.Entry<String, Input> entry : after.entrySet()) {
			Input old = before.get(entry.getKey());
			Input input = entry.getValue();
			for (ITvInputManagerCallback callback : receivers) {
				try {
					if (old == null)
						callback.onInputAdded(entry.getKey());
					else if (old.connected != input.connected)
						callback.onInputStateChanged(entry.getKey(), input.state());
					if (old != null && !old.name.equals(input.name))
						callback.onTvInputInfoUpdated(input.info);
				} catch (RemoteException e) {
					throw e.rethrowFromSystemServer();
				}
			}
		}
		// An input app of Android closes when its source ends, so the launcher comes to the front.
		if (ended && AtlTizenApps.isLauncher())
			AtlPower.raise();
	}

	@Override
	public List<TvInputInfo> getTvInputList(int userId) {
		List<TvInputInfo> infos = new ArrayList<>();
		for (Input input : inputs().values())
			infos.add(input.info);
		return infos;
	}

	@Override
	public TvInputInfo getTvInputInfo(String inputId, int userId) {
		Input input = inputs().get(inputId);
		return input == null ? null : input.info;
	}

	@Override
	public int getTvInputState(String inputId, int userId) {
		Input input = inputs().get(inputId);
		return input == null ? TvInputManager.INPUT_STATE_DISCONNECTED : input.state();
	}

	@Override
	public List<android.media.tv.TvContentRatingSystemInfo> getTvContentRatingSystemList(int userId) {
		return Collections.emptyList();
	}

	@Override
	public List<String> getBlockedRatings(int userId) {
		return Collections.emptyList();
	}

	@Override
	public List<TvInputHardwareInfo> getHardwareList() {
		return Collections.emptyList();
	}

	@Override
	public synchronized void registerCallback(ITvInputManagerCallback callback, int userId) {
		callbacks.add(callback);
	}

	@Override
	public synchronized void unregisterCallback(ITvInputManagerCallback callback, int userId) {
		callbacks.remove(callback);
	}

	@Override
	public void createSession(ITvInputClient client, String inputId, boolean isRecordingSession, int seq, int userId) throws RemoteException {
		boolean known = inputs().containsKey(inputId) && !isRecordingSession;
		client.onSessionCreated(inputId, known ? new Session(client, inputId, seq) : null, null, seq);
	}

	@Override
	public void releaseSession(IBinder token, int userId) throws RemoteException {
		Session session = (Session)token;
		session.client.onSessionReleased(session.seq);
	}

	@Override
	public void tune(IBinder token, Uri channelUri, Bundle params, int userId) throws RemoteException {
		Session session = (Session)token;
		if (select(session.inputId))
			session.client.onVideoAvailable(session.seq);
		else
			session.client.onVideoUnavailable(TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN, session.seq);
	}

	/* Android approves the first request of each package. */
	@Override
	public void requestChannelBrowsable(Uri channelUri, int userId) {
		ContentProviderClient client = context.getContentResolver().acquireContentProviderClient(TvContract.AUTHORITY);
		((TvProvider)client.getLocalContentProvider()).approveChannel(channelUri);
		client.close();
	}

	private static native String native_list();
	private static native boolean native_watch();
	private static native boolean native_select(int port);
}
