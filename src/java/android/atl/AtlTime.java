package android.atl;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.os.MessageQueue;
import android.os.ParcelFileDescriptor;
import android.util.Slog;
import com.android.server.alarm.AtlAlarmManagerService;
import java.io.FileDescriptor;

/** Tells the app about each new minute and about a change of the clock, as AlarmManagerService does. */
public final class AtlTime {
	private static final String TAG = "AtlTime";

	private AtlTime() {}

	public static void start(Application application) {
		int fd = native_open();
		if (fd < 0) {
			Slog.w(TAG, "no timer of the clock");
			return;
		}
		ParcelFileDescriptor timer = ParcelFileDescriptor.adoptFd(fd);
		Looper.getMainLooper().getQueue().addOnFileDescriptorEventListener(timer.getFileDescriptor(), MessageQueue.OnFileDescriptorEventListener.EVENT_INPUT, (FileDescriptor ready, int events) -> {
			if (native_next(timer.getFd())) {
				Slog.i(TAG, "the clock changed");
				AtlAlarmManagerService.onClockChanged();
				send(application, Intent.ACTION_TIME_CHANGED);
			}
			send(application, Intent.ACTION_TIME_TICK);
			return MessageQueue.OnFileDescriptorEventListener.EVENT_INPUT;
		});
	}

	private static void send(Application application, String action) {
		application.sendBroadcast(new Intent(action).addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND));
	}

	private static native int native_open();
	/** Waits for the next minute and gives true when the last wait ended because the clock changed. */
	private static native boolean native_next(int fd);
}
