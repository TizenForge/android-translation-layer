package test.junit;

import android.media.metrics.TrackChangeEvent;
import junit.framework.TestCase;

public class TrackChangeEventTest extends TestCase {
	public void testVideoTrack() {
		TrackChangeEvent event = new TrackChangeEvent.Builder(TrackChangeEvent.TRACK_TYPE_VIDEO)
			.setTrackState(TrackChangeEvent.TRACK_STATE_ON)
			.setTrackChangeReason(TrackChangeEvent.TRACK_CHANGE_REASON_ADAPTIVE)
			.setContainerMimeType("video/mp4")
			.setSampleMimeType("video/avc")
			.setCodecName("c2.android.avc.decoder")
			.setBitrate(5000000)
			.setWidth(1920)
			.setHeight(1080)
			.setVideoFrameRate(29.97f)
			.setTimeSinceCreatedMillis(12)
			.build();
		assertEquals(TrackChangeEvent.TRACK_TYPE_VIDEO, event.getTrackType());
		assertEquals(TrackChangeEvent.TRACK_STATE_ON, event.getTrackState());
		assertEquals(TrackChangeEvent.TRACK_CHANGE_REASON_ADAPTIVE, event.getTrackChangeReason());
		assertEquals("video/mp4", event.getContainerMimeType());
		assertEquals("video/avc", event.getSampleMimeType());
		assertEquals("c2.android.avc.decoder", event.getCodecName());
		assertEquals(5000000, event.getBitrate());
		assertEquals(1920, event.getWidth());
		assertEquals(1080, event.getHeight());
		assertEquals(29.97f, event.getVideoFrameRate());
		assertEquals(12, event.getTimeSinceCreatedMillis());
	}

	public void testAudioTrack() {
		TrackChangeEvent event = new TrackChangeEvent.Builder(TrackChangeEvent.TRACK_TYPE_AUDIO)
			.setChannelCount(2)
			.setAudioSampleRate(48000)
			.setLanguage("de")
			.setLanguageRegion("AT")
			.build();
		assertEquals(2, event.getChannelCount());
		assertEquals(48000, event.getAudioSampleRate());
		assertEquals("de", event.getLanguage());
		assertEquals("AT", event.getLanguageRegion());
		assertEquals(-1, event.getBitrate());
	}

	public void testBadTypeThrows() {
		try {
			new TrackChangeEvent.Builder(99);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
