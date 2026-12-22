package test.junit;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;

public class MediaSessionTest extends InstrumentationTestCase {
	private Context context;
	private MediaSession session;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final StringBuffer log = new StringBuffer();

	@Override
	protected void setUp() {
		context = getInstrumentation().getTargetContext();
		session = new MediaSession(context, "test");
	}

	@Override
	protected void tearDown() {
		session.release();
	}

	private class Commands extends MediaSession.Callback {
		private final String name;

		Commands(String name) {
			this.name = name;
		}

		@Override
		public void onPlay() {
			log.append(name + "play;");
		}

		@Override
		public void onPause() {
			log.append(name + "pause;");
		}

		@Override
		public void onSeekTo(long position) {
			log.append(name + "seek " + position + ";");
		}

		@Override
		public void onSkipToNext() {
			log.append(name + "next;");
		}
	}

	private class Events extends MediaController.Callback {
		@Override
		public void onSessionDestroyed() {
			log.append("destroyed;");
		}

		@Override
		public void onPlaybackStateChanged(PlaybackState state) {
			log.append("state " + state.getState() + ";");
		}

		@Override
		public void onMetadataChanged(MediaMetadata metadata) {
			log.append("metadata " + metadata.getString(MediaMetadata.METADATA_KEY_TITLE) + ";");
		}
	}

	private MediaController newController() {
		return new MediaController(context, session.getSessionToken());
	}

	private void waitFor(final String expected) throws Exception {
		try {
			Wait.until(expected, new Wait() {
				@Override
				boolean done() {
					return log.length() >= expected.length();
				}
			});
		} finally {
			assertEquals(expected, log.toString());
		}
	}

	private static PlaybackState state(int state, long actions) {
		return new PlaybackState.Builder().setState(state, 0, 1).setActions(actions).build();
	}

	public void testSessionIsActiveOnlyAfterSetActive() {
		assertFalse(session.isActive());
		session.setActive(true);
		assertTrue(session.isActive());
		session.setActive(false);
		assertFalse(session.isActive());
	}

	public void testReleaseKeepsTheActiveState() {
		session.setActive(true);
		session.release();
		assertTrue(session.isActive());
	}

	public void testTransportControlsCallTheCallbackInOrder() throws Exception {
		session.setCallback(new Commands(""), main);
		MediaController.TransportControls controls = newController().getTransportControls();
		controls.seekTo(5);
		controls.skipToNext();
		controls.play();
		controls.pause();
		waitFor("seek 5;next;play;pause;");
	}

	public void testClearedCallbackGetsNoPendingAndNoLaterCommand() throws Exception {
		session.setCallback(new Commands("old "), main);
		final MediaController.TransportControls controls = newController().getTransportControls();
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				controls.play();
				session.setCallback(null);
				controls.pause();
			}
		});
		getInstrumentation().waitForIdleSync();
		session.setCallback(new Commands("new "), main);
		controls.seekTo(5);
		waitFor("new seek 5;");
	}

	public void testReleasedSessionStillGetsCommands() throws Exception {
		session.setCallback(new Commands(""), main);
		MediaController.TransportControls controls = newController().getTransportControls();
		controls.pause();
		session.release();
		controls.play();
		waitFor("pause;play;");
	}

	public void testReleasedSessionStillGetsMediaButtons() throws Exception {
		session.setCallback(new Commands(""), main);
		session.setPlaybackState(state(PlaybackState.STATE_PAUSED, PlaybackState.ACTION_PLAY));
		MediaController controller = newController();
		session.release();
		assertTrue(controller.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY)));
		waitFor("play;");
	}

	public void testControllerGetsChangesOfTheSession() throws Exception {
		newController().registerCallback(new Events(), main);
		session.setPlaybackState(state(PlaybackState.STATE_PLAYING, 0));
		session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "title").build());
		waitFor("state 3;metadata title;");
	}

	public void testReleaseReportsDestroyedOnceAndNoLaterState() throws Exception {
		newController().registerCallback(new Events(), main);
		session.release();
		waitFor("destroyed;");
		session.setPlaybackState(state(PlaybackState.STATE_PLAYING, 0));
		session.release();
		getInstrumentation().waitForIdleSync();
		newController().registerCallback(new Events(), main);
		waitFor("destroyed;destroyed;");
	}

	public void testReleasedSessionKeepsLaterMetadata() {
		session.release();
		session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "late").build());
		assertEquals("late", session.getController().getMetadata().getString(MediaMetadata.METADATA_KEY_TITLE));
	}

	public void testControllerReadsTheActiveQueueItem() {
		session.setPlaybackState(new PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1).setActiveQueueItemId(7).build());
		assertEquals(7, newController().getPlaybackState().getActiveQueueItemId());
	}
}
