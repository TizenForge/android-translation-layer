package test.junit;

import android.media.metrics.PlaybackStateEvent;
import junit.framework.TestCase;

public class PlaybackStateEventTest extends TestCase {
	public void testBuilder() {
		PlaybackStateEvent event = new PlaybackStateEvent.Builder().setState(PlaybackStateEvent.STATE_PLAYING).setTimeSinceCreatedMillis(9).build();
		assertEquals(PlaybackStateEvent.STATE_PLAYING, event.getState());
		assertEquals(9, event.getTimeSinceCreatedMillis());
		assertEquals(event, new PlaybackStateEvent.Builder().setState(PlaybackStateEvent.STATE_PLAYING).setTimeSinceCreatedMillis(9).build());
	}

	public void testDefaults() {
		PlaybackStateEvent event = new PlaybackStateEvent.Builder().build();
		assertEquals(PlaybackStateEvent.STATE_NOT_STARTED, event.getState());
		assertEquals(-1, event.getTimeSinceCreatedMillis());
	}
}
