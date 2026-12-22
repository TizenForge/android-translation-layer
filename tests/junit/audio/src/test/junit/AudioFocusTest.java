package test.junit;

import android.content.Context;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class AudioFocusTest extends InstrumentationTestCase {
	private static final int GAIN = AudioManager.AUDIOFOCUS_GAIN;
	private static final int TRANSIENT = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT;
	private static final int LOSS = AudioManager.AUDIOFOCUS_LOSS;
	private static final int LOSS_TRANSIENT = AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
	private static final int LOSS_DUCK = AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK;
	private static final int GRANTED = AudioManager.AUDIOFOCUS_REQUEST_GRANTED;

	private static class Listener implements AudioManager.OnAudioFocusChangeListener {
		final List<Integer> changes = Collections.synchronizedList(new ArrayList<Integer>());

		@Override
		public void onAudioFocusChange(int change) {
			changes.add(change);
		}

		void expect(Integer... expected) throws Exception {
			final List<Integer> all = Arrays.asList(expected);
			Wait.until("focus changes " + all + ", got " + changes, new Wait() {
				@Override
				boolean done() {
					return changes.size() >= all.size();
				}
			});
			assertEquals(all, changes);
		}
	}

	private final Listener first = new Listener();
	private final Listener second = new Listener();
	private AudioManager manager;

	@Override
	protected void setUp() {
		manager = managerOf(getInstrumentation().getTargetContext());
	}

	// The callbacks go to the looper of the thread that makes the manager.
	private AudioManager managerOf(final Context context) {
		final AudioManager[] result = new AudioManager[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				result[0] = context.createConfigurationContext(context.getResources().getConfiguration())
						.getSystemService(AudioManager.class);
			}
		});
		return result[0];
	}

	@Override
	protected void tearDown() {
		manager.abandonAudioFocus(first);
		manager.abandonAudioFocus(second);
	}

	private void request(Listener listener, int duration) {
		assertEquals(GRANTED, manager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, duration));
	}

	public void testUnknownDurationFails() {
		assertEquals(AudioManager.AUDIOFOCUS_REQUEST_FAILED, manager.requestAudioFocus(first, AudioManager.STREAM_MUSIC, 99));
	}

	public void testTransientRequestGivesTheFocusBack() throws Exception {
		request(first, GAIN);
		request(second, TRANSIENT);
		first.expect(LOSS_TRANSIENT);
		assertEquals(GRANTED, manager.abandonAudioFocus(second));
		first.expect(LOSS_TRANSIENT, GAIN);
		second.expect();
	}

	public void testDuckRequestLetsTheOwnerDuck() throws Exception {
		AudioFocusRequest duck = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
				.setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(second, new Handler(Looper.getMainLooper())).build();
		request(first, GAIN);
		assertEquals(GRANTED, manager.requestAudioFocus(duck));
		first.expect(LOSS_DUCK);
		assertEquals(GRANTED, manager.abandonAudioFocusRequest(duck));
		first.expect(LOSS_DUCK, GAIN);
		second.expect();
	}

	public void testPermanentRequestRemovesTheOtherOwners() throws Exception {
		Listener third = new Listener();
		request(first, GAIN);
		request(second, TRANSIENT);
		first.expect(LOSS_TRANSIENT);
		request(third, GAIN);
		first.expect(LOSS_TRANSIENT, LOSS);
		second.expect(LOSS);
		assertEquals(GRANTED, manager.abandonAudioFocus(first));
		assertEquals(GRANTED, manager.abandonAudioFocus(third));
		getInstrumentation().waitForIdleSync();
		first.expect(LOSS_TRANSIENT, LOSS);
		second.expect(LOSS);
		third.expect();
	}

	public void testSameListenerOfTwoManagersIsTwoOwners() throws Exception {
		AudioManager other = managerOf(getInstrumentation().getTargetContext());
		assertNotSame(manager, other);
		request(first, GAIN);
		assertEquals(GRANTED, other.requestAudioFocus(first, AudioManager.STREAM_MUSIC, TRANSIENT));
		first.expect(LOSS_TRANSIENT);
		other.abandonAudioFocus(first);
		first.expect(LOSS_TRANSIENT, GAIN);
	}
}
