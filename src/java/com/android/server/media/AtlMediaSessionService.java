package com.android.server.media;

import android.app.ActivityThread;
import android.atl.AtlServiceAccess;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.Session2Token;
import android.media.session.IActiveSessionsListener;
import android.media.session.IOnMediaKeyEventDispatchedListener;
import android.media.session.IOnMediaKeyEventSessionChangedListener;
import android.media.session.ISession;
import android.media.session.ISession2TokensListener;
import android.media.session.ISessionCallback;
import android.media.session.ISessionManager;
import android.media.session.MediaSession;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The sessions of this app, with the order of MediaSessionStack. The sessions of other apps are not in the list. */
public final class AtlMediaSessionService extends ISessionManager.Default {
	private static final String TAG = "MediaSessionService";
	private static final String MEDIA_CONTENT_CONTROL = "android.permission.MEDIA_CONTENT_CONTROL";

	final Context context = ActivityThread.currentApplication();
	final AudioManager audio = context.getSystemService(AudioManager.class);
	final Handler handler = new Handler(Looper.getMainLooper());
	private final Binder binder = new Binder();
	private final List<AtlMediaSessionRecord> sessions = new ArrayList<>();
	private final List<IActiveSessionsListener> listeners = new CopyOnWriteArrayList<>();
	private final List<ISession2TokensListener> session2Listeners = new CopyOnWriteArrayList<>();
	private final List<IOnMediaKeyEventDispatchedListener> dispatchedListeners = new CopyOnWriteArrayList<>();
	private final List<IOnMediaKeyEventSessionChangedListener> keySessionListeners = new CopyOnWriteArrayList<>();
	private AtlMediaSessionRecord keySession;
	private AtlMediaButtonReceiver lastReceiver;

	public AtlMediaSessionService() {
		binder.attachInterface(this, ISessionManager.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	private interface Call<T> {
		void run(T listener) throws RemoteException;
	}

	private static <T> void report(List<T> listeners, Call<T> call) {
		for (T listener : listeners) {
			try {
				call.run(listener);
			} catch (RemoteException e) {
				listeners.remove(listener);
			}
		}
	}

	private boolean hasMediaControl() {
		return context.checkCallingOrSelfPermission(MEDIA_CONTENT_CONTROL) == PackageManager.PERMISSION_GRANTED;
	}

	private void enforceMediaControl(ComponentName listener) {
		if (hasMediaControl())
			return;
		if (listener == null || !AtlServiceAccess.enabled(context, AtlServiceAccess.NOTIFICATION_LISTENERS).contains(listener))
			throw new SecurityException("Missing permission to control media.");
	}

	@Override
	public boolean isTrusted(String controllerPackageName, int controllerPid, int controllerUid) {
		if (controllerUid == Process.SYSTEM_UID || hasMediaControl())
			return true;
		for (ComponentName listener : AtlServiceAccess.enabled(context, AtlServiceAccess.NOTIFICATION_LISTENERS)) {
			if (listener.getPackageName().equals(controllerPackageName))
				return true;
		}
		return false;
	}

	@Override
	public ISession createSession(String packageName, ISessionCallback callback, String tag, Bundle sessionInfo, int userId) {
		AtlMediaSessionRecord session = new AtlMediaSessionRecord(this, packageName, callback, tag, sessionInfo);
		synchronized (sessions) {
			sessions.add(session);
			updateKeySession();
		}
		sessionsChanged();
		return session;
	}

	void destroySession(AtlMediaSessionRecord session) {
		synchronized (sessions) {
			if (!sessions.remove(session))
				return;
			updateKeySession();
		}
		session.close();
		sessionsChanged();
	}

	void playbackStateChanged(AtlMediaSessionRecord session, boolean first) {
		synchronized (sessions) {
			if (first && sessions.remove(session))
				sessions.add(0, session);
			updateKeySession();
		}
	}

	void buttonReceiverChanged(AtlMediaSessionRecord session) {
		synchronized (sessions) {
			if (session == keySession)
				lastReceiver = session.buttonReceiver;
		}
	}

	/** The service of Android uses the last app that played sound. Here this is always the one app with sessions. */
	private void updateKeySession() {
		AtlMediaSessionRecord found = null;
		boolean playing = audio.isMusicActive();
		for (AtlMediaSessionRecord session : sessions) {
			if (session.isPlaybackState(playing)) {
				found = session;
				break;
			}
			if (found == null)
				found = session;
		}
		if (found == keySession)
			return;
		keySession = found;
		if (found != null)
			lastReceiver = found.buttonReceiver;
		String packageName = keyPackageName();
		MediaSession.Token token = found == null ? null : found.token;
		report(keySessionListeners, listener -> listener.onMediaKeyEventSessionChanged(packageName, token));
	}

	private String keyPackageName() {
		return keySession != null ? keySession.packageName : lastReceiver != null ? lastReceiver.packageName : "";
	}

	/** The active sessions: first the sessions that play. */
	private List<AtlMediaSessionRecord> activeSessions() {
		List<AtlMediaSessionRecord> result = new ArrayList<>();
		synchronized (sessions) {
			int playing = 0;
			for (AtlMediaSessionRecord session : sessions) {
				if (!session.isActive())
					continue;
				if (session.isPlaybackState(true))
					result.add(playing++, session);
				else
					result.add(session);
			}
		}
		return result;
	}

	private List<MediaSession.Token> activeTokens() {
		List<MediaSession.Token> tokens = new ArrayList<>();
		for (AtlMediaSessionRecord session : activeSessions())
			tokens.add(session.token);
		return tokens;
	}

	void sessionsChanged() {
		if (!listeners.isEmpty())
			handler.post(() -> report(listeners, listener -> listener.onActiveSessionsChanged(activeTokens())));
	}

	@Override
	public List<MediaSession.Token> getSessions(ComponentName compName, int userId) {
		enforceMediaControl(compName);
		return activeTokens();
	}

	@Override
	public void addSessionsListener(IActiveSessionsListener listener, ComponentName compName, int userId) {
		enforceMediaControl(compName);
		listeners.add(listener);
	}

	@Override
	public void removeSessionsListener(IActiveSessionsListener listener) {
		listeners.remove(listener);
	}

	@Override
	public void addSession2TokensListener(ISession2TokensListener listener, int userId) {
		session2Listeners.add(listener);
	}

	@Override
	public void removeSession2TokensListener(ISession2TokensListener listener) {
		session2Listeners.remove(listener);
	}

	void session2TokensChanged(List<Session2Token> tokens) {
		report(session2Listeners, listener -> listener.onSession2TokensChanged(tokens));
	}

	@Override
	public MediaSession.Token getMediaKeyEventSession() {
		synchronized (sessions) {
			return keySession == null ? null : keySession.token;
		}
	}

	@Override
	public String getMediaKeyEventSessionPackageName() {
		synchronized (sessions) {
			return keyPackageName();
		}
	}

	@Override
	public void addOnMediaKeyEventDispatchedListener(IOnMediaKeyEventDispatchedListener listener) {
		dispatchedListeners.add(listener);
	}

	@Override
	public void removeOnMediaKeyEventDispatchedListener(IOnMediaKeyEventDispatchedListener listener) {
		dispatchedListeners.remove(listener);
	}

	@Override
	public void addOnMediaKeyEventSessionChangedListener(IOnMediaKeyEventSessionChangedListener listener) throws RemoteException {
		synchronized (sessions) {
			keySessionListeners.add(listener);
			listener.onMediaKeyEventSessionChanged(keyPackageName(), getMediaKeyEventSession());
		}
	}

	@Override
	public void removeOnMediaKeyEventSessionChangedListener(IOnMediaKeyEventSessionChangedListener listener) {
		keySessionListeners.remove(listener);
	}

	@Override
	public void dispatchMediaKeyEvent(String packageName, boolean asSystemService, KeyEvent keyEvent, boolean needWakeLock) {
		if (keyEvent == null || !KeyEvent.isMediaSessionKey(keyEvent.getKeyCode())) {
			Log.w(TAG, "Attempted to dispatch null or non-media key event.");
			return;
		}
		AtlMediaSessionRecord session;
		AtlMediaButtonReceiver receiver;
		synchronized (sessions) {
			updateKeySession();
			session = keySession;
			receiver = lastReceiver;
		}
		if (session != null) {
			session.sendMediaButton(packageName, asSystemService, keyEvent);
			report(dispatchedListeners, listener -> listener.onMediaKeyEventDispatched(keyEvent, session.packageName, session.token));
		} else if (receiver != null && receiver.send(context, keyEvent, asSystemService ? "android" : packageName, handler)) {
			report(dispatchedListeners, listener -> listener.onMediaKeyEventDispatched(keyEvent, receiver.packageName, null));
		}
	}

	private AtlMediaSessionRecord find(MediaSession.Token token) {
		synchronized (sessions) {
			for (AtlMediaSessionRecord session : sessions) {
				if (session.token.equals(token))
					return session;
			}
		}
		return null;
	}

	@Override
	public boolean dispatchMediaKeyEventToSessionAsSystemService(String packageName, KeyEvent keyEvent, MediaSession.Token sessionToken) {
		AtlMediaSessionRecord session = find(sessionToken);
		return session != null && session.sendMediaButton(packageName, true, keyEvent);
	}

	// The TV handles its volume keys itself, so only a key for one session changes a volume here.
	@Override
	public void dispatchVolumeKeyEventToSessionAsSystemService(String packageName, String opPackageName, KeyEvent keyEvent, MediaSession.Token sessionToken) {
		AtlMediaSessionRecord session = find(sessionToken);
		if (session == null || keyEvent.getAction() != KeyEvent.ACTION_DOWN)
			return;
		switch (keyEvent.getKeyCode()) {
			case KeyEvent.KEYCODE_VOLUME_UP:
				session.adjustVolume(packageName, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
				break;
			case KeyEvent.KEYCODE_VOLUME_DOWN:
				session.adjustVolume(packageName, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
				break;
			case KeyEvent.KEYCODE_VOLUME_MUTE:
				session.adjustVolume(packageName, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
				break;
		}
	}

	@Override
	public void dispatchAdjustVolume(String packageName, String opPackageName, int suggestedStream, int delta, int flags) {
		audio.adjustSuggestedStreamVolume(delta, suggestedStream, flags);
	}
}
