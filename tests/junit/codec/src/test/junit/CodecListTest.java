package test.junit;

import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.system.Os;
import java.util.ArrayList;
import java.util.List;
import junit.framework.TestCase;

public class CodecListTest extends TestCase {
	private static List<String> types() {
		List<String> types = new ArrayList<>();
		for (int i = 0; i < MediaCodecList.getCodecCount(); i++)
			types.add(MediaCodecList.getCodecInfoAt(i).getSupportedTypes()[0]);
		return types;
	}

	/** The variable simulates a TV without one decoder in the desktop build. The emulator cannot simulate one. */
	public void testATvWithoutACodecKeepsTheOthers() throws Exception {
		try {
			Class.forName("android.atl.AtlPaths");
		} catch (ClassNotFoundException e) {
			return;
		}
		checkWithout("av1", MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AV1, 1280, 720));
		checkWithout("opus", MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48000, 2));
	}

	private static void checkWithout(String codec, MediaFormat format) throws Exception {
		List<String> expected = types();
		assertTrue(expected.remove(format.getString(MediaFormat.KEY_MIME)));
		Os.setenv("ATLTV_NO_CODEC", codec, true);
		try {
			assertEquals(expected, types());
			assertNull(new MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format));
		} finally {
			Os.unsetenv("ATLTV_NO_CODEC");
		}
	}
}
