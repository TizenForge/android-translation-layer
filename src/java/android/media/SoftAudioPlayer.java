package android.media;

import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// The TV has one hardware audio decoder, so MediaPlayer plays a file without video through FFmpeg and an AudioTrack.
final class SoftAudioPlayer {
	private static final String TAG = "MediaPlayer";
	static final int STATE_PREPARED = 1;
	static final int STATE_EOS = 2;
	static final int STATE_ERROR = 4;
	static final int STATE_SEEK_DONE = 8;
	private static final long DRAIN_LIMIT_MS = 500;

	private final MediaExtractor extractor;
	private long decoder;
	// The encoding is 0 if the native decoder makes the samples.
	private int pcmEncoding, pcmRate, pcmChannels;
	private boolean pcmBigEndian;
	private AudioTrack track;
	private int rate;
	private final ByteBuffer input = ByteBuffer.allocateDirect(1 << 20);
	private short[] pending;
	private int pendingOffset;
	private boolean inputDone, outputDone;
	private long writtenFrames;
	private long baseMs;
	private long lastHead = -1, lastHeadChange;
	private volatile boolean playing;
	private volatile long seekTarget = -1;
	private volatile boolean prepared, eos, failed, seekDone;
	private boolean released;
	private float leftVolume = 1, rightVolume = 1;
	private PlaybackParams params;

	private SoftAudioPlayer(MediaExtractor extractor, long decoder) {
		this.extractor = extractor;
		this.decoder = decoder;
	}

	static SoftAudioPlayer open(MediaExtractor extractor, MediaFormat format) {
		if (MediaFormat.MIMETYPE_AUDIO_RAW.equals(format.getString(MediaFormat.KEY_MIME)))
			return openPcm(extractor, format);
		String name = decoderName(format.getString(MediaFormat.KEY_MIME));
		if (name == null)
			return null;
		long decoder;
		try {
			decoder = native_open(name, extradata(format));
		} catch (UnsatisfiedLinkError e) {
			return null;
		}
		if (decoder == 0)
			return null;
		return new SoftAudioPlayer(extractor, decoder);
	}

	private static SoftAudioPlayer openPcm(MediaExtractor extractor, MediaFormat format) {
		int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 0);
		int encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
		if (channels < 1 || channels > 2 || (encoding != AudioFormat.ENCODING_PCM_16BIT && encoding != AudioFormat.ENCODING_PCM_FLOAT))
			return null;
		SoftAudioPlayer player = new SoftAudioPlayer(extractor, 0);
		player.pcmEncoding = encoding;
		player.pcmBigEndian = format.getInteger("pcm-big-endian", 0) != 0;
		player.pcmRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE, 0);
		player.pcmChannels = channels;
		return player;
	}

	private short[] decode(ByteBuffer data, int size) {
		if (pcmEncoding == 0)
			return native_decode(decoder, data, size);
		if (data == null)
			return new short[0];
		ByteBuffer samples = data.duplicate().order(pcmBigEndian ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
		samples.position(0).limit(size);
		short[] out;
		if (pcmEncoding == AudioFormat.ENCODING_PCM_16BIT) {
			out = new short[size / 2];
			samples.asShortBuffer().get(out);
		} else {
			out = new short[size / 4];
			for (int i = 0; i < out.length; i++)
				out[i] = (short)Math.max(-32768, Math.min(32767, Math.round(samples.getFloat() * 32768)));
		}
		return out;
	}

	private int channels() {
		return pcmEncoding == 0 ? native_channels(decoder) : pcmChannels;
	}

	private static String decoderName(String mime) {
		if (mime == null)
			return null;
		switch (mime) {
			case MediaFormat.MIMETYPE_AUDIO_AAC:
				return "aac";
			case "audio/mpeg":
				return "mp3float";
			case "audio/ac3":
				return "ac3";
			case "audio/eac3":
				return "eac3";
			case "audio/opus":
				return "opus";
			case "audio/flac":
				return "flac";
			case "audio/vorbis":
				return "vorbis";
			case "audio/alac":
				return "alac";
			case "audio/3gpp":
				return "amrnb";
			case "audio/amr-wb":
				return "amrwb";
			default:
				return null;
		}
	}

	static byte[] extradata(MediaFormat format) {
		ByteBuffer csd = format.getByteBuffer("csd-0");
		if (csd == null)
			return null;
		byte[] bytes = bytes(csd);
		switch (format.getString(MediaFormat.KEY_MIME)) {
			case MediaFormat.MIMETYPE_AUDIO_VORBIS:
				ByteBuffer setup = format.getByteBuffer("csd-1");
				return setup == null || bytes.length > 254 ? null : vorbisHeaders(bytes, bytes(setup));
			case "audio/alac":
				// FFmpeg reads the cookie with the header of its MP4 box.
				return ByteBuffer.allocate(12 + bytes.length).putInt(12 + bytes.length).put(new byte[] {'a', 'l', 'a', 'c'}).putInt(0).put(bytes).array();
			default:
				return bytes;
		}
	}

	private static byte[] bytes(ByteBuffer buffer) {
		ByteBuffer copy = buffer.duplicate();
		copy.rewind();
		byte[] bytes = new byte[copy.remaining()];
		copy.get(bytes);
		return bytes;
	}

	// FFmpeg reads three headers with Xiph lacing, but MediaFormat does not have the comment header.
	private static byte[] vorbisHeaders(byte[] identification, byte[] setup) {
		byte[] comment = {3, 'v', 'o', 'r', 'b', 'i', 's', 0, 0, 0, 0, 0, 0, 0, 0, 1};
		ByteBuffer out = ByteBuffer.allocate(3 + identification.length + comment.length + setup.length);
		out.put((byte)2).put((byte)identification.length).put((byte)comment.length);
		return out.put(identification).put(comment).put(setup).array();
	}

	synchronized int state() {
		if (released)
			return 0;
		int state = (prepared ? STATE_PREPARED : 0) | (eos ? STATE_EOS : 0) | (failed ? STATE_ERROR : 0);
		if (seekDone) {
			seekDone = false;
			state |= STATE_SEEK_DONE;
		}
		return state;
	}

	synchronized void play(boolean play) {
		playing = play;
		if (track == null || released)
			return;
		if (play)
			track.play();
		else
			track.pause();
	}

	synchronized void volume(float left, float right) {
		if (left == leftVolume && right == rightVolume)
			return;
		leftVolume = left;
		rightVolume = right;
		if (track != null && !released)
			track.setStereoVolume(left, right);
	}

	synchronized void speed(PlaybackParams newParams) {
		params = newParams;
		if (track != null && !released)
			track.setPlaybackParams(newParams);
	}

	void seek(long ms) {
		seekTarget = ms;
	}

	synchronized long position() {
		if (track == null || released)
			return baseMs;
		long head = track.getPlaybackHeadPosition();
		return baseMs + Math.min(head, writtenFrames) * 1000 / Math.max(rate, 1);
	}

	synchronized boolean step() {
		if (released || failed)
			return false;
		long target = seekTarget;
		if (target >= 0) {
			seekTarget = -1;
			applySeek(target);
			return true;
		}
		if (pending != null)
			return writePending();
		if (!inputDone)
			return decodeNext();
		if (!outputDone) {
			outputDone = true;
			pending = decode(null, 0);
			pendingOffset = 0;
			if (pending.length == 0)
				pending = null;
			return true;
		}
		if (!eos && drained()) {
			eos = true;
			if (!prepared)
				prepared = true;
		}
		return false;
	}

	private boolean drained() {
		if (track == null)
			return true;
		long head = track.getPlaybackHeadPosition();
		long now = System.currentTimeMillis();
		if (head != lastHead) {
			lastHead = head;
			lastHeadChange = now;
		}
		return head >= writtenFrames || (playing && now - lastHeadChange > DRAIN_LIMIT_MS);
	}

	private boolean decodeNext() {
		input.clear();
		int size = extractor.readSampleData(input, 0);
		if (size < 0) {
			inputDone = true;
			return true;
		}
		extractor.advance();
		short[] pcm = decode(input, size);
		if (pcm.length == 0)
			return true;
		if (track == null && !createTrack()) {
			failed = true;
			return false;
		}
		pending = pcm;
		pendingOffset = 0;
		prepared = true;
		return true;
	}

	private boolean createTrack() {
		rate = pcmEncoding == 0 ? native_rate(decoder) : pcmRate;
		int channels = channels();
		if (rate <= 0 || channels <= 0) {
			Log.w(TAG, "software audio: no rate or channels, " + rate + " Hz, " + channels + " channels");
			return false;
		}
		int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
		int bytes = Math.max(AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT), rate / 4 * channels * 2);
		track = new AudioTrack(AudioManager.STREAM_MUSIC, rate, mask, AudioFormat.ENCODING_PCM_16BIT, bytes, AudioTrack.MODE_STREAM);
		track.inner = true;
		track.atlIndependent();
		track.setStereoVolume(leftVolume, rightVolume);
		if (params != null)
			track.setPlaybackParams(params);
		if (playing)
			track.play();
		return true;
	}

	private boolean writePending() {
		if (!playing)
			return false;
		int channels = channels();
		int written = track.write(pending, pendingOffset, pending.length - pendingOffset, AudioTrack.WRITE_NON_BLOCKING);
		if (written < 0) {
			Log.w(TAG, "software audio: write -> " + written);
			failed = true;
			return false;
		}
		pendingOffset += written;
		writtenFrames += written / channels;
		if (pendingOffset >= pending.length)
			pending = null;
		return written > 0;
	}

	private void applySeek(long ms) {
		if (track != null) {
			track.pause();
			track.flush();
		}
		extractor.seekTo(ms * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
		if (decoder != 0)
			native_flush(decoder);
		pending = null;
		inputDone = false;
		outputDone = false;
		eos = false;
		writtenFrames = 0;
		lastHead = -1;
		baseMs = ms;
		seekDone = true;
		if (track != null && playing)
			track.play();
	}

	synchronized void release() {
		if (released)
			return;
		released = true;
		if (track != null)
			track.release();
		if (decoder != 0)
			native_close(decoder);
		decoder = 0;
	}

	private static native long native_open(String name, byte[] extradata);
	private static native short[] native_decode(long decoder, ByteBuffer buffer, int size);
	private static native int native_rate(long decoder);
	private static native int native_channels(long decoder);
	private static native void native_flush(long decoder);
	private static native void native_close(long decoder);
}
