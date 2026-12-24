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

	/** The variable simulates a TV without an AV1 decoder in the desktop build. The emulator cannot simulate one. */
	public void testATvWithoutAv1KeepsTheOtherCodecs() throws Exception {
		try {
			Class.forName("android.atl.AtlPaths");
		} catch (ClassNotFoundException e) {
			return;
		}
		List<String> expected = types();
		assertTrue(expected.remove(MediaFormat.MIMETYPE_VIDEO_AV1));
		Os.setenv("ATLTV_NO_AV1", "1", true);
		try {
			assertEquals(expected, types());
			MediaFormat av1 = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AV1, 1280, 720);
			assertNull(new MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(av1));
		} finally {
			Os.unsetenv("ATLTV_NO_AV1");
		}
	}

	/** The variable simulates a TV without a player in the desktop build. */
	public void testATvWithoutAPlayerHasNoCodecs() throws Exception {
		try {
			Class.forName("android.atl.AtlPaths");
		} catch (ClassNotFoundException e) {
			return;
		}
		Os.setenv("ATLTV_NO_PLAYER", "1", true);
		try {
			assertEquals(0, MediaCodecList.getCodecCount());
			assertNull(MediaCodecList.getCodecInfoAt(0));
		} finally {
			Os.unsetenv("ATLTV_NO_PLAYER");
		}
	}
}
