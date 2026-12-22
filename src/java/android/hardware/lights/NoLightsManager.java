package android.hardware.lights;

import android.content.Context;
import java.util.Collections;
import java.util.List;

public final class NoLightsManager extends LightsManager {
	public NoLightsManager(Context context) {
		super(context);
	}

	@Override
	public List<Light> getLights() {
		return Collections.emptyList();
	}

	@Override
	public LightState getLightState(Light light) {
		return new LightState(0, 0);
	}

	@Override
	public LightsSession openSession() {
		return new LightsSession() {
			@Override
			public void requestLights(LightsRequest request) {}

			@Override
			public void close() {}
		};
	}

	@Override
	public LightsSession openSession(int priority) {
		return openSession();
	}
}
