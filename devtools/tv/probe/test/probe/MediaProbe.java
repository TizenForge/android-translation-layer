package test.probe;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Surface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Plays the clips of assets.sh. Each clip has 4 s. */
class MediaProbe {
	/** KEY_HDR_STATIC_INFO of a display with BT.2020 colors and 1000 candela per square metre. */
	private static final String HDR10 = "00488a08393421aa9b9619fc08133d4240e8033200e8039001";
	/** The SMPTE ST 2094-40 message of one frame. */
	private static final String HDR10_PLUS = "b5003c0001040140000c803e801f400fa0004b2408000c289c3c500028c801919007d2580fa2d01f42f82ee3184e200040000024663353366a0099acdccf9a00";
	private static final long LIMIT_MS = 15000;

	private final Context context;
	private final Surface surface;

	MediaProbe(Context context, Surface surface) {
		this.context = context;
		this.surface = surface;
	}

	private File clip(String name) throws IOException {
		File file = new File(context.getCacheDir(), name);
		InputStream input = context.getAssets().open(name);
		OutputStream output = new FileOutputStream(file);
		byte[] buffer = new byte[65536];
		int size;
		while ((size = input.read(buffer)) > 0)
			output.write(buffer, 0, size);
		input.close();
		output.close();
		return file;
	}

	/** Plays a file from 0 to 1 s and from 2 s to its end. */
	String player(String name) throws Exception {
		File file = clip(name);
		MediaPlayer player = new MediaPlayer();
		final CountDownLatch ended = new CountDownLatch(1);
		final CountDownLatch sought = new CountDownLatch(1);
		final String[] error = {null};
		try {
			player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
				@Override
				public void onCompletion(MediaPlayer mp) {
					ended.countDown();
				}
			});
			player.setOnSeekCompleteListener(new MediaPlayer.OnSeekCompleteListener() {
				@Override
				public void onSeekComplete(MediaPlayer mp) {
					sought.countDown();
				}
			});
			player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
				@Override
				public boolean onError(MediaPlayer mp, int what, int extra) {
					error[0] = "error " + what + " " + extra;
					ended.countDown();
					return true;
				}
			});
			player.setDataSource(file.getPath());
			player.setSurface(surface);
			player.prepare();
			int tracks = player.getTrackInfo().length;
			player.start();
			long limit = SystemClock.uptimeMillis() + LIMIT_MS;
			while (player.getCurrentPosition() < 1000 && error[0] == null && SystemClock.uptimeMillis() < limit)
				Thread.sleep(20);
			int before = player.getCurrentPosition();
			player.seekTo(2000);
			boolean seek = sought.await(5, TimeUnit.SECONDS);
			long start = SystemClock.uptimeMillis();
			boolean end = ended.await(LIMIT_MS, TimeUnit.MILLISECONDS);
			long rest = SystemClock.uptimeMillis() - start;
			if (error[0] != null)
				return error[0];
			return tracks + " tracks, seek at " + before + " ms " + (seek ? "done" : "missing") + ", " + (end ? "end after " + rest + " ms" : "no end");
		} finally {
			player.release();
			file.delete();
		}
	}

	private static byte[] hex(String text) {
		byte[] bytes = new byte[text.length() / 2];
		for (int i = 0; i < bytes.length; i++)
			bytes[i] = (byte)Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
		return bytes;
	}

	private static final class Track {
		final MediaExtractor extractor = new MediaExtractor();
		MediaCodec codec;
		String name;
		boolean video;
		boolean inputDone;
		boolean outputDone;
		int packets;
		int outputs;
		long lastUs = -1;
	}

	/** The caller releases the tracks, also after an exception. */
	private void open(File file, boolean hdr10Plus, List<Track> tracks) throws IOException {
		MediaExtractor all = new MediaExtractor();
		all.setDataSource(file.getPath());
		int count = all.getTrackCount();
		all.release();
		for (int i = 0; i < count; i++) {
			Track track = new Track();
			tracks.add(track);
			track.extractor.setDataSource(file.getPath());
			track.extractor.selectTrack(i);
			MediaFormat format = track.extractor.getTrackFormat(i);
			String mime = format.getString(MediaFormat.KEY_MIME);
			track.video = mime.startsWith("video/");
			if (track.video && hdr10Plus)
				format.setByteBuffer(MediaFormat.KEY_HDR_STATIC_INFO, ByteBuffer.wrap(hex(HDR10)));
			track.codec = MediaCodec.createDecoderByType(mime);
			track.name = track.codec.getName();
			track.codec.configure(format, track.video ? surface : null, null, 0);
		}
		for (Track track : tracks)
			track.codec.start();
	}

	private static void release(List<Track> tracks) {
		for (Track track : tracks) {
			if (track.codec != null)
				track.codec.release();
			track.extractor.release();
		}
	}

	/** Gives only sound to the codecs and releases them, so that the player of the TV closes while it prepares. */
	String leave(String name) throws Exception {
		File file = clip(name);
		List<Track> tracks = new ArrayList<Track>();
		try {
			open(file, false, tracks);
			int packets = 0;
			long start = SystemClock.uptimeMillis();
			while (SystemClock.uptimeMillis() - start < 500) {
				for (Track track : tracks) {
					if (!track.video) {
						feed(track, false);
						packets = track.packets;
					}
				}
			}
			return packets + " packets";
		} finally {
			release(tracks);
			file.delete();
		}
	}

	/** Plays the tracks of a file with the codecs, as ExoPlayer does. */
	String codecs(String name, boolean hdr10Plus) throws Exception {
		File file = clip(name);
		List<Track> tracks = new ArrayList<Track>();
		try {
			open(file, hdr10Plus, tracks);
			long start = SystemClock.uptimeMillis();
			boolean done = false;
			while (!done && SystemClock.uptimeMillis() - start < LIMIT_MS) {
				done = true;
				for (Track track : tracks) {
					feed(track, hdr10Plus);
					drain(track);
					done &= track.outputDone;
				}
			}
			StringBuilder result = new StringBuilder();
			for (Track track : tracks)
				result.append(track.name).append(' ').append(track.packets).append(" packets, ").append(track.outputs).append(" outputs, last at ").append(track.lastUs / 1000).append(" ms; ");
			return result.append(done ? "end after " : "no end after ").append(SystemClock.uptimeMillis() - start).append(" ms").toString();
		} finally {
			release(tracks);
			file.delete();
		}
	}

	private static void feed(Track track, boolean hdr10Plus) {
		int index = track.inputDone ? -1 : track.codec.dequeueInputBuffer(1000);
		if (index < 0)
			return;
		int size = track.extractor.readSampleData(track.codec.getInputBuffer(index), 0);
		if (size < 0) {
			track.codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
			track.inputDone = true;
			return;
		}
		if (track.video && hdr10Plus) {
			Bundle parameters = new Bundle();
			parameters.putByteArray(MediaCodec.PARAMETER_KEY_HDR10_PLUS_INFO, hex(HDR10_PLUS));
			track.codec.setParameters(parameters);
		}
		track.codec.queueInputBuffer(index, 0, size, track.extractor.getSampleTime(), 0);
		track.packets++;
		track.extractor.advance();
	}

	private static void drain(Track track) {
		MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
		int index = track.outputDone ? -1 : track.codec.dequeueOutputBuffer(info, 1000);
		if (index < 0)
			return;
		track.codec.releaseOutputBuffer(index, track.video);
		if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
			track.outputDone = true;
			return;
		}
		track.outputs++;
		track.lastUs = info.presentationTimeUs;
	}
}
