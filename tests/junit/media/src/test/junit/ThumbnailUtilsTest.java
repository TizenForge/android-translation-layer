package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.ThumbnailUtils;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.provider.MediaStore;
import android.test.AndroidTestCase;
import android.util.Size;
import java.io.File;
import java.io.IOException;

public class ThumbnailUtilsTest extends AndroidTestCase {
	private static final int MINI = MediaStore.Images.Thumbnails.MINI_KIND;

	private Bitmap ofKind(String asset, int kind) throws IOException {
		return ThumbnailUtils.createVideoThumbnail(MediaFiles.assetFile(getContext(), asset).getAbsolutePath(), kind);
	}

	private Bitmap ofSize(String asset, int width, int height, CancellationSignal signal) throws IOException {
		return ThumbnailUtils.createVideoThumbnail(MediaFiles.assetFile(getContext(), asset), new Size(width, height), signal);
	}

	public void testKindSetsTheSize() throws Exception {
		Pictures.assertPicture(512, 288, Color.CYAN, ofKind("one.mp4", MINI));
		Pictures.assertPicture(96, 54, Color.CYAN, ofKind("one.mp4", MediaStore.Images.Thumbnails.MICRO_KIND));
		Pictures.assertPicture(640, 360, Color.CYAN, ofKind("one.mp4", MediaStore.Images.Thumbnails.FULL_SCREEN_KIND));
		try {
			ofKind("one.mp4", 9);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testFrameComesFromTheMiddle() throws Exception {
		Bitmap thumbnail = ofKind("two.mp4", MINI);
		Pictures.assertPicture(512, 288, Color.BLUE, thumbnail);
		assertEquals(Bitmap.Config.ARGB_8888, thumbnail.getConfig());
	}

	public void testRotationIsApplied() throws Exception {
		Pictures.assertPicture(240, 320, Color.GREEN, ofKind("rot.mp4", MINI));
	}

	public void testCoverPictureWins() throws Exception {
		Pictures.assertPicture(64, 48, Color.MAGENTA, ofKind("art.mp4", MINI));
		Pictures.assertPicture(32, 24, Color.MAGENTA, ofSize("art.mp4", 32, 24, null));
	}

	public void testFileWithoutVideoHasNoThumbnail() throws Exception {
		assertNull(ofKind("audio.m4a", MINI));
		assertNull(ThumbnailUtils.createVideoThumbnail(new File(getContext().getCacheDir(), "missing.mp4").getAbsolutePath(), MINI));
		try {
			ofSize("bad.mp4", 100, 100, null);
			fail();
		} catch (IOException expected) {
		}
	}

	public void testSizeIsALimit() throws Exception {
		Pictures.assertPicture(100, 56, Color.CYAN, ofSize("one.mp4", 100, 100, null));
		Pictures.assertPicture(640, 360, Color.BLUE, ofSize("two.mp4", 1000, 1000, new CancellationSignal()));
	}

	public void testCanceledSignalThrows() throws Exception {
		CancellationSignal signal = new CancellationSignal();
		signal.cancel();
		try {
			ofSize("one.mp4", 100, 100, signal);
			fail();
		} catch (OperationCanceledException expected) {
		}
	}

	public void testExtractThumbnailCutsTheCentre() {
		Bitmap wide = Bitmap.createBitmap(90, 30, Bitmap.Config.ARGB_8888);
		Canvas canvas = new Canvas(wide);
		canvas.drawColor(Color.RED);
		Paint green = new Paint();
		green.setColor(Color.GREEN);
		canvas.drawRect(30, 0, 60, 30, green);
		Bitmap square = ThumbnailUtils.extractThumbnail(wide, 30, 30);
		assertEquals(30, square.getWidth());
		assertEquals(30, square.getHeight());
		assertEquals(Color.GREEN, square.getPixel(1, 15));
		assertEquals(Color.GREEN, square.getPixel(28, 15));
	}
}
