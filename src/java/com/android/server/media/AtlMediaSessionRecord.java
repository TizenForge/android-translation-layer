package com.android.server.media;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ParceledListSlice;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.Rating;
import android.media.VolumeProvider;
import android.media.session.ISession;
import android.media.session.ISessionCallback;
import android.media.session.ISessionController;
import android.media.session.ISessionControllerCallback;
import android.media.session.MediaController.PlaybackInfo;
import android.media.session.MediaSession;
import android.media.session.ParcelableListBinder;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** One session of this app, with the rules of MediaSessionRecord. The callbacks post to their handlers, so no thread is necessary here. */
final class AtlMediaSessionRecord extends ISession.Stub {
	private static final String TAG = "MediaSessionRecord";
	private static final int OPTIMISTIC_VOLUME_TIMEOUT = 1000;
	private static final AudioAttributes DEFAULT_ATTRIBUTES = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();

	final String packageName;
	final MediaSession.Token token;
	volatile AtlMediaButtonReceiver buttonReceiver;

	private final AtlMediaSessionService service;
	private final ISessionCallback callback;
	private final String tag;
	private final Bundle sessionInfo;
	private final Controller controller = new Controller();
	private final List<ISessionControllerCallback> controllers = new CopyOnWriteArrayList<>();
	private final Runnable forgetOptimisticVolume = this::forgetOptimisticVolume;
	private volatile boolean active;
	private volatile boolean destroyed;
	private volatile int flags;
	private volatile PendingIntent launchIntent;
	private volatile Bundle extras;
	private volatile MediaMetadata metadata;
	private volatile long duration = -1;
	private volatile PlaybackState playbackState;
	private volatile List<MediaSession.QueueItem> queue;
	private volatile CharSequence queueTitle;
	private volatile int ratingType;

	private AudioAttributes attributes = DEFAULT_ATTRIBUTES;
	private int volumeType = PlaybackInfo.PLAYBACK_TYPE_LOCAL;
	private int volumeControl = VolumeProvider.VOLUME_CONTROL_ABSOLUTE;
	private int maxVolume;
	private int currentVolume;
	private int optimisticVolume = -1;
	private String volumeControlId;

	AtlMediaSessionRecord(AtlMediaSessionService service, String packageName, ISessionCallback callback, String tag, Bundle sessionInfo) {
		this.service = service;
		this.packageName = packageName;
		this.callback = callback;
		this.tag = tag;
		this.sessionInfo = sessionInfo;
		token = new MediaSession.Token(Process.myUid(), controller);
	}

	boolean isActive() {
		return active && !destroyed;
	}

	boolean isPlaybackState(boolean playing) {
		PlaybackState state = playbackState;
		return state != null && state.isActive() == playing;
	}

	void close() {
		destroyed = true;
		playbackState = null;
		for (ISessionControllerCallback controller : controllers) {
			try {
				controller.onSessionDestroyed();
			} catch (RemoteException e) {
				Log.w(TAG, "Dead callback in close", e);
			}
		}
		controllers.clear();
	}

	private interface Report {
		void run(ISessionControllerCallback controller) throws RemoteException;
	}

	private void report(Report report) {
		if (destroyed)
			return;
		for (ISessionControllerCallback controller : controllers) {
			try {
				report.run(controller);
			} catch (RemoteException e) {
				controllers.remove(controller);
			}
		}
	}

	boolean sendMediaButton(String caller, boolean asSystemService, KeyEvent event) {
		Intent intent = new Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, event);
		try {
			if (asSystemService)
				callback.onMediaButton("android", Process.myPid(), Process.SYSTEM_UID, intent, 0, null);
			else
				callback.onMediaButton(caller, Binder.getCallingPid(), Binder.getCallingUid(), intent, 0, null);
			return true;
		} catch (RemoteException e) {
			Log.e(TAG, "Remote failure in sendMediaButton", e);
			return false;
		}
	}

	@Override
	public void destroySession() {
		service.destroySession(this);
	}

	@Override
	public ISessionController getController() {
		return controller;
	}

	@Override
	public void sendEvent(String event, Bundle data) {
		report(controller -> controller.onEvent(event, data == null ? null : new Bundle(data)));
	}

	@Override
	public void setActive(boolean active) {
		this.active = active;
		service.sessionsChanged();
	}

	@Override
	public void setFlags(int flags) {
		this.flags = flags;
	}

	@Override
	public void setMediaButtonReceiver(PendingIntent intent, String sessionPackageName) {
		buttonReceiver = intent == null ? null : new AtlMediaButtonReceiver(intent, null, sessionPackageName);
		service.buttonReceiverChanged(this);
	}

	@Override
	public void setMediaButtonBroadcastReceiver(ComponentName receiver) {
		buttonReceiver = receiver == null ? null : new AtlMediaButtonReceiver(null, receiver, receiver.getPackageName());
		service.buttonReceiverChanged(this);
	}

	@Override
	public void setLaunchPendingIntent(PendingIntent intent) {
		launchIntent = intent;
	}

	@Override
	public void setMetadata(MediaMetadata metadata, long duration, String metadataDescription) {
		this.metadata = metadata;
		this.duration = duration;
		report(controller -> controller.onMetadataChanged(metadata));
	}

	private static boolean startsPriority(int state) {
		return state == PlaybackState.STATE_FAST_FORWARDING || state == PlaybackState.STATE_REWINDING
		    || state == PlaybackState.STATE_SKIPPING_TO_PREVIOUS || state == PlaybackState.STATE_SKIPPING_TO_NEXT;
	}

	private static boolean isTransition(int state) {
		return state == PlaybackState.STATE_BUFFERING || state == PlaybackState.STATE_CONNECTING || state == PlaybackState.STATE_PLAYING;
	}

	@Override
	public void setPlaybackState(PlaybackState state) {
		PlaybackState old = playbackState;
		int oldState = old == null ? PlaybackState.STATE_NONE : old.getState();
		int newState = state == null ? PlaybackState.STATE_NONE : state.getState();
		playbackState = state;
		service.playbackStateChanged(this, startsPriority(newState) || (!isTransition(oldState) && isTransition(newState)));
		report(controller -> controller.onPlaybackStateChanged(state));
	}

	private ParceledListSlice<MediaSession.QueueItem> queueSlice() {
		List<MediaSession.QueueItem> list = queue;
		return list == null ? null : new ParceledListSlice<>(list);
	}

	private void setQueue(List<MediaSession.QueueItem> list) {
		queue = list;
		report(controller -> controller.onQueueChanged(queueSlice()));
	}

	@Override
	public void resetQueue() {
		setQueue(null);
	}

	@Override
	public IBinder getBinderForSetQueue() {
		return new ParcelableListBinder<MediaSession.QueueItem>(this::setQueue);
	}

	@Override
	public void setQueueTitle(CharSequence title) {
		queueTitle = title;
		report(controller -> controller.onQueueTitleChanged(title));
	}

	@Override
	public void setExtras(Bundle extras) {
		Bundle copy = extras == null ? null : new Bundle(extras);
		this.extras = copy;
		report(controller -> controller.onExtrasChanged(copy));
	}

	@Override
	public void setRatingType(int type) {
		ratingType = type;
	}

	private void reportVolume() {
		PlaybackInfo info = volumeInfo();
		report(controller -> controller.onVolumeInfoChanged(info));
	}

	@Override
	public void setCurrentVolume(int volume) {
		synchronized (controllers) {
			currentVolume = volume;
		}
		reportVolume();
	}

	@Override
	public void setPlaybackToLocal(AudioAttributes attributes) {
		boolean changed;
		synchronized (controllers) {
			changed = volumeType == PlaybackInfo.PLAYBACK_TYPE_REMOTE;
			volumeType = PlaybackInfo.PLAYBACK_TYPE_LOCAL;
			volumeControlId = null;
			if (attributes != null)
				this.attributes = attributes;
		}
		if (changed)
			reportVolume();
	}

	@Override
	public void setPlaybackToRemote(int control, int max, String controlId) {
		boolean changed;
		synchronized (controllers) {
			changed = volumeType == PlaybackInfo.PLAYBACK_TYPE_LOCAL;
			volumeType = PlaybackInfo.PLAYBACK_TYPE_REMOTE;
			volumeControl = control;
			maxVolume = max;
			volumeControlId = controlId;
		}
		if (changed)
			reportVolume();
	}

	private static int volumeStream(AudioAttributes attributes) {
		int stream = attributes.getVolumeControlStream();
		return stream == AudioManager.USE_DEFAULT_STREAM_TYPE ? DEFAULT_ATTRIBUTES.getVolumeControlStream() : stream;
	}

	private PlaybackInfo volumeInfo() {
		synchronized (controllers) {
			if (volumeType == PlaybackInfo.PLAYBACK_TYPE_REMOTE)
				return new PlaybackInfo(volumeType, volumeControl, maxVolume, optimisticVolume != -1 ? optimisticVolume : currentVolume, attributes, volumeControlId);
			int stream = volumeStream(attributes);
			return new PlaybackInfo(volumeType, VolumeProvider.VOLUME_CONTROL_ABSOLUTE, service.audio.getStreamMaxVolume(stream),
			                        service.audio.getStreamVolume(stream), attributes, null);
		}
	}

	private void forgetOptimisticVolume() {
		boolean changed;
		synchronized (controllers) {
			changed = optimisticVolume != currentVolume;
			optimisticVolume = -1;
		}
		if (changed)
			reportVolume();
	}

	/** The app changes the remote volume later, so the controllers get the expected value now. */
	private void expectVolume(int volume) {
		boolean changed;
		synchronized (controllers) {
			int before = optimisticVolume < 0 ? currentVolume : optimisticVolume;
			optimisticVolume = Math.max(0, Math.min(volume, maxVolume));
			changed = before != optimisticVolume;
		}
		service.handler.removeCallbacks(forgetOptimisticVolume);
		service.handler.postDelayed(forgetOptimisticVolume, OPTIMISTIC_VOLUME_TIMEOUT);
		if (changed)
			reportVolume();
	}

	void adjustVolume(String caller, int direction, int flags) {
		int before;
		int stream;
		synchronized (controllers) {
			before = optimisticVolume < 0 ? currentVolume : optimisticVolume;
			stream = volumeType == PlaybackInfo.PLAYBACK_TYPE_LOCAL ? volumeStream(attributes) : -1;
		}
		try {
			if (stream >= 0) {
				service.audio.adjustStreamVolume(stream, direction, flags);
			} else if (volumeControl == VolumeProvider.VOLUME_CONTROL_FIXED) {
				return;
			} else if (Math.abs(direction) > 1) {
				Log.w(TAG, "Muting remote playback is not supported");
			} else {
				callback.onAdjustVolume(caller, Binder.getCallingPid(), Binder.getCallingUid(), direction);
				expectVolume(before + direction);
			}
		} catch (IllegalArgumentException | RemoteException e) {
			Log.e(TAG, "Cannot adjust volume: direction=" + direction + ", stream=" + stream, e);
		}
	}

	private void setVolume(String caller, int value, int flags) {
		int stream;
		int max;
		synchronized (controllers) {
			stream = volumeType == PlaybackInfo.PLAYBACK_TYPE_LOCAL ? volumeStream(attributes) : -1;
			max = maxVolume;
		}
		try {
			if (stream >= 0) {
				service.audio.setStreamVolume(stream, value, flags);
			} else if (volumeControl == VolumeProvider.VOLUME_CONTROL_ABSOLUTE) {
				int volume = Math.max(0, Math.min(value, max));
				callback.onSetVolumeTo(caller, Binder.getCallingPid(), Binder.getCallingUid(), volume);
				expectVolume(volume);
			}
		} catch (IllegalArgumentException | RemoteException e) {
			Log.e(TAG, "Cannot set volume: stream=" + stream + ", value=" + value, e);
		}
	}

	private PlaybackState stateWithUpdatedPosition() {
		PlaybackState state = playbackState;
		if (state == null || state.getLastPositionUpdateTime() <= 0)
			return state;
		int code = state.getState();
		if (code != PlaybackState.STATE_PLAYING && code != PlaybackState.STATE_FAST_FORWARDING && code != PlaybackState.STATE_REWINDING)
			return state;
		long now = SystemClock.elapsedRealtime();
		long position = (long)(state.getPlaybackSpeed() * (now - state.getLastPositionUpdateTime())) + state.getPosition();
		if (duration >= 0 && position > duration)
			position = duration;
		else if (position < 0)
			position = 0;
		return new PlaybackState.Builder(state).setState(code, position, state.getPlaybackSpeed(), now).build();
	}

	private final class Controller extends ISessionController.Stub {
		@Override
		public boolean sendMediaButton(String caller, KeyEvent event) throws RemoteException {
			callback.onMediaButtonFromController(caller, Binder.getCallingPid(), Binder.getCallingUid(),
			                                     new Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, event));
			return true;
		}

		@Override
		public void registerCallback(String caller, ISessionControllerCallback callback) throws RemoteException {
			if (destroyed) {
				callback.onSessionDestroyed();
				return;
			}
			if (!controllers.contains(callback))
				controllers.add(callback);
		}

		@Override
		public void unregisterCallback(ISessionControllerCallback callback) {
			controllers.remove(callback);
		}

		@Override
		public String getPackageName() {
			return packageName;
		}

		@Override
		public String getTag() {
			return tag;
		}

		@Override
		public Bundle getSessionInfo() {
			return sessionInfo;
		}

		@Override
		public PendingIntent getLaunchPendingIntent() {
			return launchIntent;
		}

		@Override
		public long getFlags() {
			return flags;
		}

		@Override
		public PlaybackInfo getVolumeAttributes() {
			return volumeInfo();
		}

		@Override
		public void adjustVolume(String caller, String opPackageName, int direction, int flags) {
			AtlMediaSessionRecord.this.adjustVolume(caller, direction, flags);
		}

		@Override
		public void setVolumeTo(String caller, String opPackageName, int value, int flags) {
			setVolume(caller, value, flags);
		}

		@Override
		public MediaMetadata getMetadata() {
			return metadata;
		}

		@Override
		public PlaybackState getPlaybackState() {
			return stateWithUpdatedPosition();
		}

		@Override
		public ParceledListSlice getQueue() {
			return queueSlice();
		}

		@Override
		public CharSequence getQueueTitle() {
			return queueTitle;
		}

		@Override
		public Bundle getExtras() {
			return extras;
		}

		@Override
		public int getRatingType() {
			return ratingType;
		}

		@Override
		public void prepare(String caller) throws RemoteException {
			callback.onPrepare(caller, Binder.getCallingPid(), Binder.getCallingUid());
		}

		@Override
		public void prepareFromMediaId(String caller, String mediaId, Bundle extras) throws RemoteException {
			callback.onPrepareFromMediaId(caller, Binder.getCallingPid(), Binder.getCallingUid(), mediaId, extras);
		}

		@Override
		public void prepareFromSearch(String caller, String query, Bundle extras) throws RemoteException {
			callback.onPrepareFromSearch(caller, Binder.getCallingPid(), Binder.getCallingUid(), query, extras);
		}

		@Override
		public void prepareFromUri(String caller, Uri uri, Bundle extras) throws RemoteException {
			callback.onPrepareFromUri(caller, Binder.getCallingPid(), Binder.getCallingUid(), uri, extras);
		}

		@Override
		public void play(String caller) throws RemoteException {
			callback.onPlay(caller, Binder.getCallingPid(), Binder.getCallingUid());
		}

		@Override
		public void playFromMediaId(String caller, String mediaId, Bundle extras) throws RemoteException {
			callback.onPlayFromMediaId(caller, Binder.getCallingPid(), Binder.getCallingUid(), mediaId, extras);
		}

		@Override
		public void playFromSearch(String caller, String query, Bundle extras) throws RemoteException {
			callback.onPlayFromSearch(caller, Binder.getCallingPid(), Binder.getCallingUid(), query, extras);
		}

		@Override
		public void playFromUri(String caller, Uri uri, Bundle extras) throws RemoteException {
			callback.onPlayFromUri(caller, Binder.getCallingPid(), Binder.getCallingUid(), uri, extras);
		}

		@Override
		public void skipToQueueItem(String caller, long id) throws RemoteException {
			callback.onSkipToTrack(caller, Binder.getCallingPid(), Binder.getCallingUid(), id);
		}

		@Override
		public void pause(String caller) throws RemoteException {
			callback.onPause(caller, Binder.getCallingPid(), Binder.getCallingUid());
		}

		@Override
		public void stop(String caller) throws RemoteException {
			callback.onStop(caller, Binder.getCallingPid(), Binder.getCallingUid());
		}

		@Override
		public void next(String caller) throws RemoteException {
			callback.onNext(caller, Binder.getCallingPid(), Binder.getCallingUid());
		}

		@Override
		public void previous(String caller) throws RemoteException {
			callback.onPrevious(caller, Binder.getCallingPid(), Binder.getCallingUid());
		}

		@Override
		public void fastForward(String caller) throws RemoteException {
			callback.onFastForward(caller, Binder.getCallingPid(), Binder.getCallingUid());
		}

		@Override
		public void rewind(String caller) throws RemoteException {
			callback.onRewind(caller, Binder.getCallingPid(), Binder.getCallingUid());
		}

		@Override
		public void seekTo(String caller, long pos) throws RemoteException {
			callback.onSeekTo(caller, Binder.getCallingPid(), Binder.getCallingUid(), pos);
		}

		@Override
		public void rate(String caller, Rating rating) throws RemoteException {
			callback.onRate(caller, Binder.getCallingPid(), Binder.getCallingUid(), rating);
		}

		@Override
		public void setPlaybackSpeed(String caller, float speed) throws RemoteException {
			callback.onSetPlaybackSpeed(caller, Binder.getCallingPid(), Binder.getCallingUid(), speed);
		}

		@Override
		public void sendCustomAction(String caller, String action, Bundle args) throws RemoteException {
			callback.onCustomAction(caller, Binder.getCallingPid(), Binder.getCallingUid(), action, args);
		}

		@Override
		public void sendCommand(String caller, String command, Bundle args, ResultReceiver cb) throws RemoteException {
			callback.onCommand(caller, Binder.getCallingPid(), Binder.getCallingUid(), command, args, cb);
		}
	}
}
