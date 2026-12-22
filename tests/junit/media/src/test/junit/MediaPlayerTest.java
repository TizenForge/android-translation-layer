package test.junit;

import android.content.Context;
import android.media.MediaDataSource;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.TimedText;
import android.media.VolumeShaper;
import android.net.Uri;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class MediaPlayerTest extends InstrumentationTestCase {
	private Context context;
	private final List<MediaPlayer> players = new ArrayList<MediaPlayer>();
	private final StringBuffer events = new StringBuffer();

	@Override
	protected void setUp() {
		context = getInstrumentation().getTargetContext();
	}

	@Override
	protected void tearDown() {
		for (MediaPlayer player : players)
			player.release();
	}

	private MediaPlayer newPlayer(final boolean handlesErrors) {
		final MediaPlayer[] created = new MediaPlayer[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				MediaPlayer player = created[0] = new MediaPlayer();
				player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
					@Override
					public void onPrepared(MediaPlayer player) {
						events.append("prepared " + player.getDuration() / 100 + ";");
					}
				});
				player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
					@Override
					public boolean onError(MediaPlayer player, int what, int extra) {
						events.append("error " + what + " " + extra + ";");
						return handlesErrors;
					}
				});
				player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
					@Override
					public void onCompletion(MediaPlayer player) {
						events.append("completion;");
					}
				});
			}
		});
		players.add(created[0]);
		return created[0];
	}

	private MediaPlayer newPlayer(Uri uri) throws Exception {
		MediaPlayer player = newPlayer(true);
		player.setDataSource(context, uri);
		return player;
	}

	private MediaPlayer prepared(String resource) throws Exception {
		MediaPlayer player = newPlayer(MediaFiles.resource(context, resource));
		player.prepare();
		return player;
	}

	private void waitForEvents(final String expected) throws Exception {
		try {
			Wait.until(expected, new Wait() {
				@Override
				boolean done() {
					return events.length() >= expected.length();
				}
			});
		} finally {
			assertEquals(expected, events.toString());
		}
	}

	private static void waitForPosition(final MediaPlayer player, final int position) throws Exception {
		Wait.until("position " + position, new Wait() {
			@Override
			boolean done() {
				return player.getCurrentPosition() >= position;
			}
		});
	}

	public void testPrepareAsyncReadsAContentProvider() throws Exception {
		newPlayer(MediaFiles.provided(context, "aac")).prepareAsync();
		waitForEvents("prepared 10;");
	}

	public void testPrepareCallsOnPrepared() throws Exception {
		prepared("aac");
		waitForEvents("prepared 10;");
	}

	public void testTwoPlayersPrepareAtTheSameTime() throws Exception {
		MediaPlayer first = newPlayer(MediaFiles.resource(context, "aac"));
		MediaPlayer second = newPlayer(MediaFiles.resource(context, "aac"));
		first.prepareAsync();
		second.prepareAsync();
		waitForEvents("prepared 10;prepared 10;");
	}

	public void testPrepareWorksWhileAnotherPlayerPreparesAsync() throws Exception {
		newPlayer(MediaFiles.resource(context, "aac")).prepareAsync();
		MediaPlayer second = newPlayer(MediaFiles.resource(context, "aac"));
		second.setOnPreparedListener(null);
		second.prepare();
		assertEquals(10, second.getDuration() / 100);
		waitForEvents("prepared 10;");
	}

	public void testSecondPlayerWaitsForItsStart() throws Exception {
		MediaPlayer first = prepared("aac");
		MediaPlayer second = prepared("aac");
		first.start();
		waitForPosition(first, 200);
		assertEquals(0, second.getCurrentPosition());
		assertFalse(second.isPlaying());
		first.release();
		second.start();
		assertTrue(second.isPlaying());
		waitForPosition(second, 200);
	}

	public void testTwoPlayersPlayToTheEndAtTheSameTime() throws Exception {
		MediaPlayer first = newPlayer(MediaFiles.resource(context, "aac"));
		MediaPlayer second = newPlayer(MediaFiles.resource(context, "aac"));
		first.setOnPreparedListener(null);
		second.setOnPreparedListener(null);
		first.prepare();
		second.prepare();
		first.start();
		second.start();
		waitForPosition(first, 300);
		waitForPosition(second, 300);
		assertTrue(first.isPlaying());
		assertTrue(second.isPlaying());
		waitForEvents("completion;completion;");
		assertFalse(first.isPlaying());
		assertFalse(second.isPlaying());
	}

	public void testVolumeAndShaper() throws Exception {
		MediaPlayer player = prepared("aac");
		player.setVolume(0.5f, 0.25f);
		player.setVolume(3, -1);
		VolumeShaper shaper = player.createVolumeShaper(new VolumeShaper.Configuration.Builder(VolumeShaper.Configuration.LINEAR_RAMP).setDuration(300).build());
		assertEquals(0, shaper.getVolume(), 0.001f);
		shaper.apply(VolumeShaper.Operation.PLAY);
		player.start();
		final VolumeShaper ramp = shaper;
		Wait.until("full volume", new Wait() {
			@Override
			boolean done() {
				return ramp.getVolume() == 1;
			}
		});
		player.release();
		try {
			player.setVolume(1, 1);
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			shaper.getVolume();
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testShaperNeedsADataSource() {
		try {
			newPlayer(true).createVolumeShaper(VolumeShaper.Configuration.LINEAR_RAMP);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testPlaysVideoWithAudio() throws Exception {
		MediaPlayer player = prepared("av");
		assertEquals(10, player.getDuration() / 100);
		assertEquals(320, player.getVideoWidth());
		assertEquals(240, player.getVideoHeight());
		player.start();
		assertTrue(player.isPlaying());
		waitForPosition(player, 200);
	}

	public void testLoopingPlayerStartsAgain() throws Exception {
		final MediaPlayer player = prepared("aac");
		player.setLooping(true);
		assertTrue(player.isLooping());
		player.start();
		waitForPosition(player, 600);
		Wait.until("the player starts again", new Wait() {
			@Override
			boolean done() {
				return player.getCurrentPosition() < 500;
			}
		});
		assertTrue(player.isPlaying());
		assertFalse(events.toString(), events.toString().contains("completion"));
	}

	public void testPrepareAsyncReportsAFileThatIsNotMedia() throws Exception {
		newPlayer(MediaFiles.resource(context, "garbage")).prepareAsync();
		waitForEvents("error 1 -2147483648;");
	}

	public void testWrongAudioSessionGivesAnErrorLater() throws Exception {
		MediaPlayer player = newPlayer(true);
		int session = player.getAudioSessionId();
		player.setAudioSessionId(-5);
		assertEquals(session, player.getAudioSessionId());
		waitForEvents("error -22 0;");
	}

	public void testUnhandledErrorGivesACompletion() throws Exception {
		newPlayer(false).setAudioSessionId(-1);
		waitForEvents("error -22 0;completion;");
	}

	public void testCreateGivesNullForASourceThatIsNotMedia() {
		assertNull(MediaPlayer.create(context, Uri.parse("file:///data/local/tmp/missing.mp4")));
		assertNull(MediaPlayer.create(context, MediaFiles.resource(context, "bad")));
		assertNull(MediaPlayer.create(context, MediaFiles.raw(context, "bad")));
	}

	public void testCreateGivesAPreparedPlayer() {
		players.add(MediaPlayer.create(context, MediaFiles.raw(context, "aac")));
		assertEquals(10, players.get(0).getDuration() / 100);
		players.add(MediaPlayer.create(context, MediaFiles.resource(context, "av")));
		assertEquals(10, players.get(1).getDuration() / 100);
	}

	public void testTrackInfoListsVideoAndAudio() throws Exception {
		MediaPlayer player = prepared("av");
		MediaPlayer.TrackInfo[] tracks = player.getTrackInfo();
		assertEquals(2, tracks.length);
		boolean video = false, audio = false;
		for (int i = 0; i < tracks.length; i++) {
			int type = tracks[i].getTrackType();
			assertEquals("und", tracks[i].getLanguage());
			assertEquals(i, player.getSelectedTrack(type));
			video |= type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO;
			audio |= type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO;
		}
		assertTrue(video && audio);
	}

	private static MediaDataSource source(final byte[] data, final StringBuffer calls) {
		return new MediaDataSource() {
			@Override
			public int readAt(long position, byte[] buffer, int offset, int size) {
				if (position >= data.length)
					return -1;
				int count = (int)Math.min(size, data.length - position);
				System.arraycopy(data, (int)position, buffer, offset, count);
				return count;
			}

			@Override
			public long getSize() {
				return data.length;
			}

			@Override
			public void close() {
				calls.append("close;");
			}
		};
	}

	private byte[] read(String resource) throws Exception {
		InputStream in = context.getResources().openRawResource(MediaFiles.raw(context, resource));
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[4096];
		for (int n = in.read(buffer); n > 0; n = in.read(buffer))
			out.write(buffer, 0, n);
		in.close();
		return out.toByteArray();
	}

	public void testPlaysAMediaDataSource() throws Exception {
		final StringBuffer calls = new StringBuffer();
		MediaPlayer player = newPlayer(true);
		player.setDataSource(source(read("aac"), calls));
		player.prepare();
		assertEquals(10, player.getDuration() / 100);
		player.start();
		waitForPosition(player, 200);
		player.reset();
		Wait.until("the source is closed", new Wait() {
			@Override
			boolean done() {
				return calls.length() > 0;
			}
		});
		assertTrue(calls.toString(), calls.toString().startsWith("close;"));
	}

	public void testPlaysABase64Uri() throws Exception {
		MediaPlayer player = newPlayer(true);
		player.setDataSource("data:audio/mp4;base64," + Base64.encodeToString(read("aac"), Base64.NO_WRAP));
		player.prepare();
		assertEquals(10, player.getDuration() / 100);
	}

	public void testMissingFileFailsAtOnce() throws Exception {
		try {
			newPlayer(true).setDataSource("/data/local/tmp/missing.mp4");
			fail();
		} catch (IOException expected) {
		}
	}

	public void testPlaybackParametersStartAndPauseThePlayer() throws Exception {
		MediaPlayer player = prepared("aac");
		assertEquals(1, player.getPlaybackParams().getSpeed(), 0);
		player.setPlaybackParams(new PlaybackParams().setSpeed(0.5f));
		assertTrue(player.isPlaying());
		assertEquals(0.5f, player.getPlaybackParams().getSpeed(), 0.001f);
		long begin = SystemClock.elapsedRealtime();
		waitForPosition(player, 600);
		long time = SystemClock.elapsedRealtime() - begin;
		assertTrue(time + " ms", time >= 900);
		player.setPlaybackParams(new PlaybackParams().setSpeed(0));
		assertFalse(player.isPlaying());
		assertEquals(0, player.getPlaybackParams().getSpeed(), 0);
	}

	public void testStartAfterTheEndPlaysAgain() throws Exception {
		final MediaPlayer player = prepared("aac");
		player.start();
		waitForEvents("prepared 10;completion;");
		player.start();
		waitForPosition(player, 200);
		waitForEvents("prepared 10;completion;completion;");
	}

	public void testPrepareAfterStop() throws Exception {
		MediaPlayer player = prepared("aac");
		player.start();
		waitForPosition(player, 200);
		player.stop();
		player.prepare();
		player.start();
		waitForPosition(player, 200);
	}

	public void testNextPlayerStartsAtTheEnd() throws Exception {
		MediaPlayer first = prepared("aac");
		final MediaPlayer second = prepared("aac");
		final StringBuffer infos = new StringBuffer();
		second.setOnInfoListener(new MediaPlayer.OnInfoListener() {
			@Override
			public boolean onInfo(MediaPlayer player, int what, int extra) {
				infos.append(what);
				return true;
			}
		});
		first.setNextMediaPlayer(second);
		first.start();
		Wait.until("the second player starts", new Wait() {
			@Override
			boolean done() {
				return second.isPlaying() && infos.length() > 0;
			}
		});
		assertFalse(first.isPlaying());
		assertEquals("" + MediaPlayer.MEDIA_INFO_STARTED_AS_NEXT, infos.toString());
	}

	public void testSubtitlesArriveAtTheirTime() throws Exception {
		File file = new File(context.getCacheDir(), "text.srt");
		FileOutputStream out = new FileOutputStream(file);
		out.write("1\n00:00:00,100 --> 00:00:00,300\nfirst\n\n2\n00:00:00,500 --> 00:00:00,900\nsecond\nline\n".getBytes("UTF-8"));
		out.close();
		MediaPlayer player = prepared("aac");
		player.addTimedTextSource(file.getPath(), MediaPlayer.MEDIA_MIMETYPE_TEXT_SUBRIP);
		final StringBuffer texts = new StringBuffer();
		player.setOnTimedTextListener(new MediaPlayer.OnTimedTextListener() {
			@Override
			public void onTimedText(MediaPlayer player, TimedText text) {
				if (text != null && text.getText() != null)
					texts.append(text.getText().trim().replace('\n', ' ') + ";");
			}
		});
		MediaPlayer.TrackInfo[] tracks = player.getTrackInfo();
		assertEquals(2, tracks.length);
		assertEquals(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT, tracks[1].getTrackType());
		player.selectTrack(1);
		player.start();
		waitForEvents("prepared 10;completion;");
		assertEquals("first;second line;", texts.toString());
	}
}
