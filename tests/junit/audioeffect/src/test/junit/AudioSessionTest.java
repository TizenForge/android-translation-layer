package test.junit;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.media.audiofx.Equalizer;
import android.test.InstrumentationTestCase;
import android.widget.VideoView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class AudioSessionTest extends InstrumentationTestCase {
	private static final AudioAttributes MEDIA = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
	private static final AudioFormat STEREO = new AudioFormat.Builder().setSampleRate(44100)
		.setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build();

	private Context context;
	private int session;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		session = newSession();
	}

	private int newSession() {
		return ((AudioManager)context.getSystemService(Context.AUDIO_SERVICE)).generateAudioSessionId();
	}

	private static void assertEffectIsPossible(int session) {
		Equalizer equalizer = new Equalizer(0, session);
		assertTrue(equalizer.hasControl());
		assertEquals(5, equalizer.getNumberOfBands());
		equalizer.release();
	}

	private static int sessionOf(AudioTrack track) {
		int session = track.getAudioSessionId();
		track.release();
		return session;
	}

	public void testGeneratedSessionsAreDifferent() {
		assertTrue(session > 0);
		assertTrue(session != newSession());
	}

	public void testTrackUsesTheSession() {
		assertEquals(session, sessionOf(new AudioTrack(MEDIA, STEREO, 44100, AudioTrack.MODE_STREAM, session)));
		assertEquals(session, sessionOf(new AudioTrack.Builder().setAudioAttributes(MEDIA).setAudioFormat(STEREO)
			.setBufferSizeInBytes(44100).setSessionId(session).build()));
	}

	public void testTrackWithoutSessionGetsANewOne() {
		int generated = sessionOf(new AudioTrack(MEDIA, STEREO, 44100, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE));
		assertTrue(generated > 0 && generated != session);
		generated = sessionOf(new AudioTrack(AudioManager.STREAM_MUSIC, 44100, AudioFormat.CHANNEL_OUT_STEREO,
			AudioFormat.ENCODING_PCM_16BIT, 44100, AudioTrack.MODE_STREAM));
		assertTrue(generated > 0 && generated != session);
	}

	private File silence() throws Exception {
		int size = 8820;
		ByteBuffer data = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN);
		data.put("RIFF".getBytes("UTF-8")).putInt(36 + size).put("WAVEfmt ".getBytes("UTF-8")).putInt(16).putShort((short)1)
			.putShort((short)1).putInt(44100).putInt(88200).putShort((short)2).putShort((short)16).put("data".getBytes("UTF-8")).putInt(size);
		File file = new File(context.getCacheDir(), "silence.wav");
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(data.array());
		}
		return file;
	}

	public void testMediaPlayerSession() throws Exception {
		MediaPlayer player = new MediaPlayer();
		MediaPlayer other = new MediaPlayer();
		int own = player.getAudioSessionId();
		assertTrue(own > 0);
		assertTrue(own != session && own != other.getAudioSessionId());
		other.release();
		assertEffectIsPossible(own);
		player.setAudioSessionId(session);
		assertEquals(session, player.getAudioSessionId());
		player.setAudioSessionId(0);
		assertEquals(0, player.getAudioSessionId());
		player.setAudioSessionId(-1);
		assertEquals(0, player.getAudioSessionId());
		player.release();
	}

	public void testMediaPlayerSessionIsFixedBySetDataSource() throws Exception {
		MediaPlayer player = new MediaPlayer();
		player.setAudioSessionId(session);
		player.setDataSource(silence().getPath());
		int later = newSession();
		player.setAudioSessionId(later);
		assertEquals(session, player.getAudioSessionId());
		player.reset();
		player.setAudioSessionId(later);
		assertEquals(later, player.getAudioSessionId());
		player.release();
	}

	public void testReleasedMediaPlayerHasNoSession() {
		MediaPlayer player = new MediaPlayer();
		player.release();
		try {
			player.getAudioSessionId();
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			player.setAudioSessionId(session);
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testVideoViewSessionIsStable() {
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				VideoView view = new VideoView(context);
				int own = view.getAudioSessionId();
				assertTrue(own > 0);
				assertEquals(own, view.getAudioSessionId());
				assertEffectIsPossible(own);
			}
		});
	}
}
