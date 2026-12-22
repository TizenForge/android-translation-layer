package test.junit;

import android.content.Intent;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import android.view.ViewConfiguration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MediaButtonTest extends InstrumentationTestCase {
	private static final int PLAY_PAUSE = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
	private static final long TOGGLE_AND_NEXT = PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT;

	private final Handler main = new Handler(Looper.getMainLooper());
	private final StringBuffer log = new StringBuffer();
	private MediaSession session;
	private MediaController controller;
	private volatile int handled;

	private final MediaSession.Callback callback = new MediaSession.Callback() {
		@Override
		public boolean onMediaButtonEvent(Intent intent) {
			boolean result = super.onMediaButtonEvent(intent);
			log.append(result ? "true;" : "false;");
			handled++;
			return result;
		}

		@Override
		public void onPlay() {
			log.append("play;");
		}

		@Override
		public void onPause() {
			log.append("pause;");
		}

		@Override
		public void onStop() {
			log.append("stop;");
		}

		@Override
		public void onSkipToNext() {
			log.append("next;");
		}

		@Override
		public void onSkipToPrevious() {
			log.append("previous;");
		}

		@Override
		public void onFastForward() {
			log.append("forward;");
		}

		@Override
		public void onRewind() {
			log.append("rewind;");
		}
	};

	@Override
	protected void setUp() {
		session = new MediaSession(getInstrumentation().getTargetContext(), "buttons");
		session.setCallback(callback, main);
		session.setActive(true);
		controller = session.getController();
	}

	@Override
	protected void tearDown() {
		session.release();
	}

	private static KeyEvent down(int code) {
		return new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0);
	}

	private static KeyEvent up(int code) {
		return new KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0);
	}

	private static KeyEvent repeat(int code) {
		return new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 1);
	}

	private void setActions(int state, long actions) {
		session.setPlaybackState(new PlaybackState.Builder().setState(state, 0, 1).setActions(actions).build());
	}

	private void press(final KeyEvent... events) throws Exception {
		final int before = handled;
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				for (KeyEvent event : events)
					controller.dispatchMediaButtonEvent(event);
			}
		});
		Wait.until("the callback gets the keys", new Wait() {
			@Override
			boolean done() {
				return handled == before + events.length;
			}
		});
	}

	private void assertLogAfterTheDoubleTapTime(String expected) throws Exception {
		final CountDownLatch later = new CountDownLatch(1);
		main.postDelayed(new Runnable() {
			@Override
			public void run() {
				later.countDown();
			}
		}, ViewConfiguration.getDoubleTapTimeout() + 1);
		assertTrue(later.await(10, TimeUnit.SECONDS));
		assertEquals(expected, log.toString());
	}

	private void assertButton(String expected, int code) throws Exception {
		log.setLength(0);
		press(down(code));
		assertEquals("key " + code, expected, log.toString());
		log.setLength(0);
		press(up(code));
		assertEquals("key up " + code, "false;", log.toString());
	}

	public void testCallbackWithoutASessionHandlesNothing() {
		MediaSession.Callback loose = new MediaSession.Callback() {
		};
		assertFalse(loose.onMediaButtonEvent(new Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, down(KeyEvent.KEYCODE_MEDIA_PLAY))));
	}

	public void testControllerRejectsAKeyThatIsNotAMediaKey() {
		assertFalse(controller.dispatchMediaButtonEvent(down(KeyEvent.KEYCODE_A)));
	}

	public void testButtonsNeedAPlaybackState() throws Exception {
		assertButton("false;", KeyEvent.KEYCODE_MEDIA_PLAY);
		assertButton("false;", KeyEvent.KEYCODE_MEDIA_PAUSE);
		assertButton("false;", KeyEvent.KEYCODE_MEDIA_NEXT);
		assertButton("false;", KeyEvent.KEYCODE_MEDIA_STOP);
	}

	public void testButtonsNeedTheirAction() throws Exception {
		setActions(PlaybackState.STATE_PAUSED, PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE);
		assertButton("play;true;", KeyEvent.KEYCODE_MEDIA_PLAY);
		assertButton("pause;true;", KeyEvent.KEYCODE_MEDIA_PAUSE);
		assertButton("false;", KeyEvent.KEYCODE_MEDIA_NEXT);
		assertButton("false;", KeyEvent.KEYCODE_MEDIA_PREVIOUS);
		assertButton("false;", KeyEvent.KEYCODE_MEDIA_STOP);
		assertButton("false;", KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
		assertButton("false;", KeyEvent.KEYCODE_MEDIA_REWIND);
	}

	public void testEachButtonCallsItsCommand() throws Exception {
		setActions(PlaybackState.STATE_PAUSED, PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP | PlaybackState.ACTION_REWIND
				| PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_FAST_FORWARD);
		assertButton("play;true;", KeyEvent.KEYCODE_MEDIA_PLAY);
		assertButton("pause;true;", KeyEvent.KEYCODE_MEDIA_PAUSE);
		assertButton("next;true;", KeyEvent.KEYCODE_MEDIA_NEXT);
		assertButton("previous;true;", KeyEvent.KEYCODE_MEDIA_PREVIOUS);
		assertButton("stop;true;", KeyEvent.KEYCODE_MEDIA_STOP);
		assertButton("forward;true;", KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
		assertButton("rewind;true;", KeyEvent.KEYCODE_MEDIA_REWIND);
	}

	public void testPlayPausePausesAfterTheDoubleTapTime() throws Exception {
		setActions(PlaybackState.STATE_PLAYING, TOGGLE_AND_NEXT);
		press(down(PLAY_PAUSE), up(PLAY_PAUSE));
		assertLogAfterTheDoubleTapTime("true;false;pause;");
	}

	public void testPlayPausePlaysWhenPaused() throws Exception {
		setActions(PlaybackState.STATE_PAUSED, PlaybackState.ACTION_PLAY);
		press(down(PLAY_PAUSE));
		assertLogAfterTheDoubleTapTime("true;play;");
	}

	public void testHeadsetHookIsThePlayPauseButton() throws Exception {
		setActions(PlaybackState.STATE_PAUSED, PlaybackState.ACTION_PLAY_PAUSE);
		press(down(KeyEvent.KEYCODE_HEADSETHOOK));
		assertLogAfterTheDoubleTapTime("true;play;");
	}

	public void testDoubleTapSkipsToNext() throws Exception {
		setActions(PlaybackState.STATE_PLAYING, TOGGLE_AND_NEXT);
		press(down(PLAY_PAUSE), down(PLAY_PAUSE));
		assertLogAfterTheDoubleTapTime("true;next;true;");
	}

	public void testDoubleTapWithoutTheNextActionDoesNothing() throws Exception {
		setActions(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_PLAY_PAUSE);
		press(down(PLAY_PAUSE), down(PLAY_PAUSE));
		assertLogAfterTheDoubleTapTime("true;true;");
	}

	public void testOtherKeyEndsTheDoubleTapTime() throws Exception {
		setActions(PlaybackState.STATE_PLAYING, TOGGLE_AND_NEXT);
		press(down(PLAY_PAUSE), down(KeyEvent.KEYCODE_MEDIA_NEXT));
		assertLogAfterTheDoubleTapTime("true;pause;next;true;");
	}

	public void testLongPressPausesAtOnce() throws Exception {
		setActions(PlaybackState.STATE_PLAYING, TOGGLE_AND_NEXT);
		press(down(PLAY_PAUSE), repeat(PLAY_PAUSE));
		assertLogAfterTheDoubleTapTime("true;pause;true;");
	}

	public void testRepeatWithoutAFirstPressDoesNothing() throws Exception {
		setActions(PlaybackState.STATE_PLAYING, TOGGLE_AND_NEXT);
		press(repeat(PLAY_PAUSE));
		assertLogAfterTheDoubleTapTime("true;");
	}

	public void testPlayPauseNeedsThePauseActionWhenPlaying() throws Exception {
		setActions(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_SKIP_TO_NEXT);
		press(down(PLAY_PAUSE));
		assertLogAfterTheDoubleTapTime("true;");
	}

	public void testClearedCallbackDropsThePendingTap() throws Exception {
		setActions(PlaybackState.STATE_PAUSED, PlaybackState.ACTION_PLAY_PAUSE);
		press(down(PLAY_PAUSE));
		session.setCallback(null);
		assertLogAfterTheDoubleTapTime("true;");
	}
}
