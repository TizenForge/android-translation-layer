package com.android.server.media;

import android.app.ActivityThread;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.media.IMediaRouter2;
import android.media.IMediaRouterClient;
import android.media.IMediaRouterService;
import android.media.MediaRoute2Info;
import android.media.MediaRouterClientState;
import android.media.RoutingSessionInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The only system route is the TV. The app finds other devices itself, for example with the Cast library. */
public final class AtlMediaRouterService extends IMediaRouterService.Default {
	private static final String ROUTE_ID = "DEFAULT_ROUTE";
	private static final String SESSION_ID = "SYSTEM_SESSION";
	private static final String PROVIDER_ID = "system";

	private final Binder binder = new Binder();
	private final Context context = ActivityThread.currentApplication();
	private final AudioManager audio = context.getSystemService(AudioManager.class);
	private final List<IMediaRouter2> routers = new CopyOnWriteArrayList<>();

	public AtlMediaRouterService() {
		binder.attachInterface(this, IMediaRouterService.Stub.DESCRIPTOR);
		context.registerReceiver(new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				if (intent.getIntExtra(AudioManager.EXTRA_VOLUME_STREAM_TYPE, -1) == AudioManager.STREAM_MUSIC)
					volumeChanged();
			}
		}, new IntentFilter(AudioManager.VOLUME_CHANGED_ACTION));
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	private void volumeChanged() {
		List<MediaRoute2Info> routes = getSystemRoutes();
		for (IMediaRouter2 router : routers) {
			try {
				router.notifyRoutesChanged(routes);
			} catch (RemoteException e) {
				routers.remove(router);
			}
		}
	}

	@Override
	public MediaRouterClientState getState(IMediaRouterClient client) {
		return new MediaRouterClientState();
	}

	@Override
	public boolean isPlaybackActive(IMediaRouterClient client) {
		return audio.isMusicActive();
	}

	@Override
	public List<MediaRoute2Info> getSystemRoutes() {
		String name = context.getString(com.android.internal.R.string.default_audio_route_name);
		return Collections.singletonList(new MediaRoute2Info.Builder(ROUTE_ID, name)
			.setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
			.setVolume(audio.getStreamVolume(AudioManager.STREAM_MUSIC))
			.setVolumeMax(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
			.setType(MediaRoute2Info.TYPE_BUILTIN_SPEAKER)
			.addFeature(MediaRoute2Info.FEATURE_LIVE_AUDIO)
			.addFeature(MediaRoute2Info.FEATURE_LIVE_VIDEO)
			.addFeature(MediaRoute2Info.FEATURE_LOCAL_PLAYBACK)
			.setConnectionState(MediaRoute2Info.CONNECTION_STATE_CONNECTED)
			.setSystemRoute(true)
			.setProviderId(PROVIDER_ID)
			.build());
	}

	@Override
	public RoutingSessionInfo getSystemSessionInfo() {
		return new RoutingSessionInfo.Builder(SESSION_ID, "")
			.setSystemSession(true)
			.setProviderId(PROVIDER_ID)
			.addSelectedRoute(ROUTE_ID)
			.build();
	}

	@Override
	public void registerRouter2(IMediaRouter2 router, String packageName) throws RemoteException {
		routers.add(router);
		router.notifyRouterRegistered(getSystemRoutes(), getSystemSessionInfo());
	}

	@Override
	public void unregisterRouter2(IMediaRouter2 router) {
		routers.remove(router);
	}

	@Override
	public void requestCreateSessionWithRouter2(IMediaRouter2 router, int requestId, long managerRequestId, RoutingSessionInfo oldSession, MediaRoute2Info route, Bundle hints) throws RemoteException {
		router.notifySessionCreated(requestId, isTv(route) ? getSystemSessionInfo() : null);
	}

	@Override
	public void setRouteVolumeWithRouter2(IMediaRouter2 router, MediaRoute2Info route, int volume) {
		if (isTv(route))
			audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0);
	}

	private boolean isTv(MediaRoute2Info route) {
		return route.getId().equals(getSystemRoutes().get(0).getId());
	}
}
