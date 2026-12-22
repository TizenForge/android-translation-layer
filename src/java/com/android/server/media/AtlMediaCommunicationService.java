package com.android.server.media;

import android.app.ActivityThread;
import android.content.ContextWrapper;
import android.media.IMediaCommunicationService;
import android.media.IMediaCommunicationServiceCallback;
import android.media.MediaController2;
import android.media.MediaParceledListSlice;
import android.media.Session2Token;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.media.session.ISessionManager;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The MediaSession2 objects of this app. A controller of each session tells when the session ends. */
public final class AtlMediaCommunicationService extends IMediaCommunicationService.Default {
	private final Binder binder = new Binder();
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final List<Session2Token> tokens = new CopyOnWriteArrayList<>();
	private final List<IMediaCommunicationServiceCallback> callbacks = new CopyOnWriteArrayList<>();

	private static final class SystemContext extends ContextWrapper {
		SystemContext() {
			super(ActivityThread.currentApplication());
		}

		@Override
		public String getPackageName() {
			return "android";
		}
	}

	public AtlMediaCommunicationService() {
		binder.attachInterface(this, IMediaCommunicationService.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	private static ISessionManager sessions() {
		return ISessionManager.Stub.asInterface(ServiceManager.getService("media_session"));
	}

	@Override
	public void notifySession2Created(Session2Token token) {
		tokens.add(token);
		Binder.callAsSystem(() -> new MediaController2.Builder(new SystemContext(), token)
		    .setControllerCallback(handler::post, new MediaController2.ControllerCallback() {
			    @Override
			    public void onDisconnected(MediaController2 controller) {
				    if (tokens.remove(token))
					    changed();
				    controller.close();
			    }
		    })
		    .build());
		handler.post(() -> {
			for (IMediaCommunicationServiceCallback callback : callbacks) {
				try {
					callback.onSession2Created(token);
				} catch (RemoteException e) {
					callbacks.remove(callback);
				}
			}
			changed();
		});
	}

	private void changed() {
		List<Session2Token> list = new ArrayList<>(tokens);
		for (IMediaCommunicationServiceCallback callback : callbacks) {
			try {
				callback.onSession2Changed(new MediaParceledListSlice<>(list));
			} catch (RemoteException e) {
				callbacks.remove(callback);
			}
		}
		((AtlMediaSessionService)sessions()).session2TokensChanged(list);
	}

	@Override
	public boolean isTrusted(String controllerPackageName, int controllerPid, int controllerUid) throws RemoteException {
		return sessions().isTrusted(controllerPackageName, controllerPid, controllerUid);
	}

	@Override
	public MediaParceledListSlice getSession2Tokens(int userId) {
		return new MediaParceledListSlice<>(new ArrayList<>(tokens));
	}

	@Override
	public void registerCallback(IMediaCommunicationServiceCallback callback, String packageName) {
		callbacks.add(callback);
	}

	@Override
	public void unregisterCallback(IMediaCommunicationServiceCallback callback) {
		callbacks.remove(callback);
	}
}
