package test.junit;

import android.content.res.AssetManager;
import android.media.MediaFormat;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

class AacClip {
	static final int RATE = 44100;
	private static final int HEADER = 7;
	private static final int RATE_INDEX = 4;
	private static final int CHANNELS = 2;
	private static final int PROFILE = 2;

	final List<byte[]> frames = new ArrayList<byte[]>();

	AacClip(AssetManager assets) throws IOException {
		DataInputStream input = new DataInputStream(assets.open("clip.aac"));
		try {
			int first = input.read();
			while (first >= 0) {
				byte[] header = new byte[HEADER];
				input.readFully(header, 1, HEADER - 1);
				int length = ((header[3] & 3) << 11) | ((header[4] & 0xff) << 3) | ((header[5] & 0xff) >> 5);
				byte[] frame = new byte[length - HEADER];
				input.readFully(frame);
				frames.add(frame);
				first = input.read();
			}
		} finally {
			input.close();
		}
	}

	static long timeUs(int frame) {
		return frame * 1024L * 1000000 / RATE;
	}

	static MediaFormat format() {
		MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, CHANNELS);
		byte[] config = {(byte)((PROFILE << 3) | (RATE_INDEX >> 1)), (byte)(((RATE_INDEX & 1) << 7) | (CHANNELS << 3))};
		format.setByteBuffer("csd-0", ByteBuffer.wrap(config));
		return format;
	}
}
