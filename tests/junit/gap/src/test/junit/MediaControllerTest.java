package test.junit;

import android.media.AudioManager;
import android.media.MediaDescription;
import android.media.Rating;
import android.media.VolumeProvider;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Parcel;
import android.os.ResultReceiver;
import android.test.InstrumentationTestCase;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MediaControllerTest extends InstrumentationTestCase {
	private HandlerThread thread;
	private MediaSession session;
	private final List<String> calls = new ArrayList<>();
	private CountDownLatch latch;

	@Override
	protected void setUp() throws Exception {
		thread = new HandlerThread("session");
		thread.start();
		session = new MediaSession(getInstrumentation().getTargetContext(), "test");
		session.setCallback(new MediaSession.Callback() {
			@Override
			public void onPrepareFromSearch(String query, Bundle extras) {
				record("search " + query);
			}

			@Override
			public void onPrepareFromUri(Uri uri, Bundle extras) {
				record("uri " + uri);
			}

			@Override
			public void onSetRating(Rating rating) {
				record("rating " + rating.getStarRating());
			}

			@Override
			public void onCommand(String command, Bundle args, ResultReceiver cb) {
				// The system UI of Android sends commands of its own.
				if (command.equals("hello"))
					record("command " + command);
			}
		}, new Handler(thread.getLooper()));
		session.setActive(true);
	}

	@Override
	protected void tearDown() throws Exception {
		session.release();
		thread.quitSafely();
	}

	private synchronized void record(String call) {
		calls.add(call);
		latch.countDown();
	}

	private String await() throws Exception {
		assertTrue(latch.await(5, TimeUnit.SECONDS));
		synchronized (this) {
			return calls.get(calls.size() - 1);
		}
	}

	public void testPrepareFromSearch() throws Exception {
		latch = new CountDownLatch(1);
		session.getController().getTransportControls().prepareFromSearch("song", null);
		assertEquals("search song", await());
	}

	public void testPrepareFromUri() throws Exception {
		latch = new CountDownLatch(1);
		session.getController().getTransportControls().prepareFromUri(Uri.parse("file:///a.mp3"), null);
		assertEquals("uri file:///a.mp3", await());
	}

	public void testPrepareFromEmptyUri() {
		try {
			session.getController().getTransportControls().prepareFromUri(Uri.EMPTY, null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testSetRating() throws Exception {
		latch = new CountDownLatch(1);
		session.getController().getTransportControls().setRating(Rating.newStarRating(Rating.RATING_5_STARS, 3.0f));
		assertEquals("rating 3.0", await());
	}

	public void testPlaybackInfo() {
		MediaController.PlaybackInfo info = session.getController().getPlaybackInfo();
		assertEquals(MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL, info.getPlaybackType());
		assertEquals(VolumeProvider.VOLUME_CONTROL_ABSOLUTE, info.getVolumeControl());
		assertTrue(info.getMaxVolume() > 0);
		assertTrue(info.getCurrentVolume() >= 0);
		assertTrue(info.getCurrentVolume() <= info.getMaxVolume());
		assertEquals(AudioManager.STREAM_MUSIC, info.getAudioAttributes().getVolumeControlStream());
		assertNull(info.getVolumeControlId());
		Parcel parcel = Parcel.obtain();
		info.writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		MediaController.PlaybackInfo copy = MediaController.PlaybackInfo.CREATOR.createFromParcel(parcel);
		parcel.recycle();
		assertEquals(info.getMaxVolume(), copy.getMaxVolume());
		assertEquals(info.getAudioAttributes(), copy.getAudioAttributes());
	}

	public void testCommandReachesTheSession() throws Exception {
		latch = new CountDownLatch(1);
		session.getController().sendCommand("hello", null, null);
		assertEquals("command hello", await());
	}

	public void testControllerGetsTheEventsOfTheSession() throws Exception {
		MediaController controller = new MediaController(getInstrumentation().getTargetContext(), session.getSessionToken());
		controller.registerCallback(new MediaController.Callback() {
			@Override
			public void onQueueChanged(List<MediaSession.QueueItem> queue) {
				record("queue " + queue.get(0).getQueueId());
			}

			@Override
			public void onQueueTitleChanged(CharSequence title) {
				record("title " + title);
			}

			@Override
			public void onExtrasChanged(Bundle extras) {
				record("extras " + extras.getInt("a"));
			}

			@Override
			public void onSessionEvent(String event, Bundle extras) {
				record("event " + event);
			}
		}, new Handler(thread.getLooper()));
		Bundle extras = new Bundle();
		extras.putInt("a", 7);
		latch = new CountDownLatch(4);
		session.setQueue(Arrays.asList(new MediaSession.QueueItem(new MediaDescription.Builder().setTitle("one").build(), 4)));
		session.setQueueTitle("list");
		session.setExtras(extras);
		session.sendSessionEvent("ping", null);
		await();
		assertEquals(Arrays.asList("queue 4", "title list", "extras 7", "event ping"), calls);
	}

	public void testPlaybackStateKeepsItsValues() {
		Bundle extras = new Bundle();
		extras.putInt("a", 7);
		session.setPlaybackState(new PlaybackState.Builder()
		                             .setState(PlaybackState.STATE_ERROR, 12, 1)
		                             .setErrorMessage("broken")
		                             .addCustomAction("like", "Like", 1)
		                             .setExtras(extras)
		                             .build());
		PlaybackState state = session.getController().getPlaybackState();
		assertEquals("broken", state.getErrorMessage());
		assertEquals("like", state.getCustomActions().get(0).getAction());
		assertEquals(7, state.getExtras().getInt("a"));
		assertFalse(state.isActive());
	}
}
