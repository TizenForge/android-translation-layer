package test.junit;

import android.app.PendingIntent;
import android.content.Intent;
import android.media.RemoteControlClient;
import android.test.InstrumentationTestCase;

@SuppressWarnings("deprecation")
public class RemoteControlClientTest extends InstrumentationTestCase {
	private RemoteControlClient client() {
		PendingIntent intent = PendingIntent.getBroadcast(getInstrumentation().getTargetContext(), 0,
		    new Intent(Intent.ACTION_MEDIA_BUTTON), PendingIntent.FLAG_IMMUTABLE);
		return new RemoteControlClient(intent);
	}

	public void testListeners() {
		RemoteControlClient client = client();
		client.setPlaybackPositionUpdateListener(new RemoteControlClient.OnPlaybackPositionUpdateListener() {
			public void onPlaybackPositionUpdate(long newPositionMs) {}
		});
		client.setOnGetPlaybackPositionListener(new RemoteControlClient.OnGetPlaybackPositionListener() {
			public long onGetPlaybackPosition() {
				return 0;
			}
		});
		client.setMetadataUpdateListener(new RemoteControlClient.OnMetadataUpdateListener() {
			public void onMetadataUpdate(int key, Object newValue) {}
		});
		client.setPlaybackState(RemoteControlClient.PLAYSTATE_PLAYING, 1000, 1.0f);
		client.setPlaybackPositionUpdateListener(null);
		client.setOnGetPlaybackPositionListener(null);
		client.setMetadataUpdateListener(null);
	}
}
