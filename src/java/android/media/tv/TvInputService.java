package android.media.tv;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

public abstract class TvInputService extends Service {
	public static final String SERVICE_INTERFACE = "android.media.tv.TvInputService";
	public static final String SERVICE_META_DATA = "android.media.tv.input";

	@Retention(RetentionPolicy.SOURCE)
	public @interface PriorityHintUseCaseType {}
	public static final int PRIORITY_HINT_USE_CASE_TYPE_BACKGROUND = 100;
	public static final int PRIORITY_HINT_USE_CASE_TYPE_SCAN = 200;
	public static final int PRIORITY_HINT_USE_CASE_TYPE_PLAYBACK = 300;
	public static final int PRIORITY_HINT_USE_CASE_TYPE_LIVE = 400;
	public static final int PRIORITY_HINT_USE_CASE_TYPE_RECORD = 500;

	public TvInputService() {}

	@Override
	public final IBinder onBind(Intent intent) {
		return null;
	}

	public abstract Session onCreateSession(String inputId);

	public abstract static class Session {
		public Session(Context context) {}

		public void notifyVideoAvailable() {}

		public void notifyVideoUnavailable(int reason) {}

		public void notifyContentAllowed() {}

		public void notifyTracksChanged(java.util.List<TvTrackInfo> tracks) {}

		public void notifyTrackSelected(int type, String trackId) {}

		public void setOverlayViewEnabled(boolean enable) {}
	}
}
