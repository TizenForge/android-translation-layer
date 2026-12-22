package test.junit;

import android.media.metrics.PlaybackErrorEvent;
import junit.framework.TestCase;

public class PlaybackErrorEventTest extends TestCase {
	public void testBuilder() {
		PlaybackErrorEvent event = new PlaybackErrorEvent.Builder()
			.setErrorCode(PlaybackErrorEvent.ERROR_IO_NETWORK_CONNECTION_FAILED)
			.setSubErrorCode(5)
			.setTimeSinceCreatedMillis(100)
			.setException(new java.io.IOException("lost"))
			.build();
		assertEquals(PlaybackErrorEvent.ERROR_IO_NETWORK_CONNECTION_FAILED, event.getErrorCode());
		assertEquals(5, event.getSubErrorCode());
		assertEquals(100, event.getTimeSinceCreatedMillis());
	}

	public void testDefaults() {
		PlaybackErrorEvent event = new PlaybackErrorEvent.Builder().setException(new RuntimeException()).build();
		assertEquals(PlaybackErrorEvent.ERROR_UNKNOWN, event.getErrorCode());
		assertEquals(-1, event.getTimeSinceCreatedMillis());
	}
}
