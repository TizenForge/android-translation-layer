/* Copyright (C) 2020 The Android Open Source Project */
package android.hardware.lights;

import android.content.Context;
import android.os.Binder;
import android.os.IBinder;

import com.android.internal.util.Preconditions;

import java.util.List;

public abstract class LightsManager {
	private static final String TAG = "LightsManager";

	private final Context mContext;
	// These enum values copy the values from {@link com.android.server.lights.LightsManager}
	// and the light HAL. Since 0-7 are lights reserved for system use, only the microphone light
	// and following types are available through this API.
	@Deprecated
	public static final int LIGHT_TYPE_MICROPHONE = 8;

	public LightsManager(Context context) {
		mContext = Preconditions.checkNotNull(context);
	}

	public abstract List<Light> getLights();

	public abstract LightState getLightState(Light light);

	public abstract LightsSession openSession();

	public abstract LightsSession openSession(int priority);

	public abstract static class LightsSession implements AutoCloseable {
		private final IBinder mToken = new Binder();

		public LightsSession() {
		}

		public abstract void requestLights(LightsRequest request);

		@Override
		public abstract void close();

		public IBinder getToken() {
			return mToken;
		}
	}
}
