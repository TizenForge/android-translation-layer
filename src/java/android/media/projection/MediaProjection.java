package android.media.projection;

import android.os.Handler;

public final class MediaProjection {
	private MediaProjection() {}

	public void registerCallback(Callback callback, Handler handler) {}

	public void unregisterCallback(Callback callback) {}

	public void stop() {}

	public abstract static class Callback {
		public void onStop() {}
	}
}
