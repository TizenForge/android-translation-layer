package test.junit;

import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.test.AndroidTestCase;
import java.io.File;
import java.io.FileInputStream;

public class MediaMetadataRetrieverTest extends AndroidTestCase {
	private static final int SYNC = MediaMetadataRetriever.OPTION_CLOSEST_SYNC;

	private MediaMetadataRetriever retriever;

	@Override
	protected void setUp() {
		retriever = new MediaMetadataRetriever();
	}

	@Override
	protected void tearDown() throws Exception {
		retriever.release();
	}

	private void open(String asset) throws Exception {
		retriever.setDataSource(MediaFiles.assetFile(getContext(), asset).getAbsolutePath());
	}

	private String meta(int key) {
		return retriever.extractMetadata(key);
	}

	private void assertVideo(String width, String height, String rotation, String duration, String frames) {
		assertEquals(width, meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
		assertEquals(height, meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
		assertEquals(rotation, meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
		assertEquals(duration, meta(MediaMetadataRetriever.METADATA_KEY_DURATION));
		assertEquals(frames, meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT));
		assertEquals("yes", meta(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO));
		assertNull(meta(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
		assertEquals("video/mp4", meta(MediaMetadataRetriever.METADATA_KEY_MIMETYPE));
	}

	private static void assertFrame(int width, int height, Bitmap.Config config, int color, Bitmap frame) {
		Pictures.assertPicture(width, height, color, frame);
		assertEquals(config, frame.getConfig());
	}

	private void assertFrameAt(int color, long ms, int option) {
		assertFrame(640, 360, Bitmap.Config.RGB_565, color, retriever.getFrameAtTime(ms * 1000, option));
	}

	private void assertSourceIsOpen(int color, int width, int height) {
		Pictures.assertPicture(width, height, color, retriever.getFrameAtTime(1500000, SYNC));
	}

	public void testVideoMetadata() throws Exception {
		open("two.mp4");
		assertVideo("640", "360", "0", "2000", "20");
		assertNull(retriever.getEmbeddedPicture());
	}

	public void testRotatedVideoKeepsTheCodedSize() throws Exception {
		open("rot.mp4");
		assertVideo("320", "240", "270", "1000", "10");
		Pictures.assertPicture(240, 320, Color.GREEN, retriever.getFrameAtTime(0, SYNC));
		Pictures.assertPicture(90, 120, Color.GREEN, retriever.getScaledFrameAtTime(0, SYNC, 120, 120));
	}

	public void testAudioFileHasNoVideoValues() throws Exception {
		open("audio.m4a");
		assertEquals("1023", meta(MediaMetadataRetriever.METADATA_KEY_DURATION));
		assertEquals("yes", meta(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
		assertEquals("audio/mp4", meta(MediaMetadataRetriever.METADATA_KEY_MIMETYPE));
		assertNull(meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
		assertNull(meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
		assertNull(meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
		assertNull(meta(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO));
		assertNull(meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT));
		assertNull(retriever.getFrameAtTime());
	}

	public void testCoverPictureIsNotAVideoTrack() throws Exception {
		open("art.mp4");
		assertVideo("320", "240", "0", "1000", "10");
		byte[] cover = retriever.getEmbeddedPicture();
		Pictures.assertPicture(64, 48, Color.MAGENTA, BitmapFactory.decodeByteArray(cover, 0, cover.length));
		Pictures.assertPicture(320, 240, Color.YELLOW, retriever.getFrameAtTime(0, SYNC));
	}

	public void testHevcFileIsAnMp4Video() {
		retriever.setDataSource(getContext(), MediaFiles.resource(getContext(), "hevc"));
		assertEquals("video/mp4", meta(MediaMetadataRetriever.METADATA_KEY_MIMETYPE));
	}

	public void testOptionSelectsTheFrame() throws Exception {
		open("two.mp4");
		assertFrameAt(Color.RED, 0, SYNC);
		assertFrameAt(Color.RED, 600, SYNC);
		assertFrameAt(Color.BLUE, 800, SYNC);
		assertFrameAt(Color.RED, 900, MediaMetadataRetriever.OPTION_PREVIOUS_SYNC);
		assertFrameAt(Color.BLUE, 1000, MediaMetadataRetriever.OPTION_PREVIOUS_SYNC);
		assertFrameAt(Color.RED, 0, MediaMetadataRetriever.OPTION_NEXT_SYNC);
		assertFrameAt(Color.BLUE, 600, MediaMetadataRetriever.OPTION_NEXT_SYNC);
		assertFrameAt(Color.RED, 900, MediaMetadataRetriever.OPTION_CLOSEST);
		assertFrameAt(Color.BLUE, 1000, MediaMetadataRetriever.OPTION_CLOSEST);
		assertFrameAt(Color.BLUE, 1900, MediaMetadataRetriever.OPTION_CLOSEST);
		assertFrame(640, 360, Bitmap.Config.RGB_565, Color.BLUE, retriever.getFrameAtTime(1500000));
		try {
			retriever.getFrameAtTime(0, 7);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testFrameWithoutATimeIsTheLargestSyncFrame() throws Exception {
		open("eight.mp4");
		Pictures.assertPicture(320, 240, Color.RED, retriever.getFrameAtTime());
		retriever.release();
		retriever = new MediaMetadataRetriever();
		open("eightn.mp4");
		Pictures.assertPicture(320, 240, Color.CYAN, retriever.getFrameAtTime());
		Pictures.assertPicture(320, 240, Color.CYAN, retriever.getFrameAtTime(-1, MediaMetadataRetriever.OPTION_PREVIOUS_SYNC));
	}

	public void testScaledFrameKeepsTheRatio() throws Exception {
		open("two.mp4");
		Pictures.assertPicture(160, 90, Color.BLUE, retriever.getScaledFrameAtTime(1000000, SYNC, 160, 160));
		Pictures.assertPicture(100, 56, Color.RED, retriever.getScaledFrameAtTime(0, SYNC, 100, 200));
		try {
			retriever.getScaledFrameAtTime(0, SYNC, 0, 10);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testFrameAtIndex() throws Exception {
		open("two.mp4");
		assertFrame(640, 360, Bitmap.Config.ARGB_8888, Color.RED, retriever.getFrameAtIndex(3));
		assertFrame(640, 360, Bitmap.Config.ARGB_8888, Color.BLUE, retriever.getFrameAtIndex(15));
		try {
			retriever.getFrameAtIndex(20);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testBitmapParamsSetTheConfig() throws Exception {
		open("two.mp4");
		MediaMetadataRetriever.BitmapParams params = new MediaMetadataRetriever.BitmapParams();
		assertEquals(Bitmap.Config.ARGB_8888, params.getPreferredConfig());
		assertEquals(Bitmap.Config.ARGB_8888, params.getActualConfig());
		params.setPreferredConfig(Bitmap.Config.RGB_565);
		assertFrame(640, 360, Bitmap.Config.RGB_565, Color.RED, retriever.getFrameAtTime(0, SYNC, params));
		assertEquals(Bitmap.Config.RGB_565, params.getActualConfig());
	}

	public void testReleasedRetrieverThrows() throws Exception {
		open("two.mp4");
		retriever.release();
		try {
			meta(MediaMetadataRetriever.METADATA_KEY_DURATION);
			fail();
		} catch (IllegalStateException expected) {
		}
		try {
			retriever.getFrameAtTime();
			fail();
		} catch (IllegalStateException expected) {
		}
	}

	public void testRetrieverWithoutASourceHasNoValues() {
		assertNull(meta(MediaMetadataRetriever.METADATA_KEY_DURATION));
		assertNull(retriever.getFrameAtTime());
	}

	public void testFileSources() throws Exception {
		File file = MediaFiles.assetFile(getContext(), "two.mp4");
		retriever.setDataSource("file://" + file.getAbsolutePath());
		assertSourceIsOpen(Color.BLUE, 640, 360);
		retriever.release();
		retriever = new MediaMetadataRetriever();
		retriever.setDataSource(getContext(), Uri.fromFile(file));
		assertSourceIsOpen(Color.BLUE, 640, 360);
		retriever.release();
		retriever = new MediaMetadataRetriever();
		FileInputStream in = new FileInputStream(file);
		retriever.setDataSource(in.getFD());
		in.close();
		assertSourceIsOpen(Color.BLUE, 640, 360);
	}

	public void testPartOfAFileIsASource() throws Exception {
		AssetFileDescriptor asset = getContext().getAssets().openFd("rot.mp4");
		retriever.setDataSource(asset.getFileDescriptor(), asset.getStartOffset(), asset.getLength());
		asset.close();
		assertEquals("1000", meta(MediaMetadataRetriever.METADATA_KEY_DURATION));
		assertSourceIsOpen(Color.GREEN, 240, 320);
	}

	public void testResourceAndProviderSources() throws Exception {
		Uri[] uris = {MediaFiles.resource(getContext(), "aac"), MediaFiles.provided(getContext(), "aac")};
		for (Uri uri : uris) {
			MediaMetadataRetriever other = new MediaMetadataRetriever();
			other.setDataSource(getContext(), uri);
			assertEquals("yes", other.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
			assertEquals("1023", other.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
			other.release();
		}
	}

	public void testMissingSourceIsAnIllegalArgument() {
		try {
			retriever.setDataSource(new File(getContext().getCacheDir(), "missing.mp4").getAbsolutePath());
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			retriever.setDataSource((String) null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			retriever.setDataSource(getContext(), MediaFiles.provided(getContext(), "missing"));
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testFileWithoutMediaIsRefused() throws Exception {
		String message = "setDataSource failed: status = 0x80000000";
		try {
			open("bad.mp4");
			fail();
		} catch (RuntimeException e) {
			assertEquals(message, e.getMessage());
		}
		FileInputStream in = new FileInputStream(MediaFiles.assetFile(getContext(), "bad.mp4"));
		try {
			retriever.setDataSource(in.getFD(), 0, 10);
			fail();
		} catch (RuntimeException e) {
			assertEquals(message, e.getMessage());
		} finally {
			in.close();
		}
	}
}
