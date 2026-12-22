package test.junit;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.FileOutputStream;

public class MediaStoreTest extends InstrumentationTestCase {
	private static final byte[] PNG = {
		(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
		0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52,
		0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
		0x08, 0x06, 0x00, 0x00, 0x00, 0x1f, 0x15, (byte) 0xc4,
		(byte) 0x89, 0x00, 0x00, 0x00, 0x0d, 0x49, 0x44, 0x41,
		0x54, 0x78, (byte) 0x9c, 0x63, (byte) 0xf8, (byte) 0xcf, (byte) 0xc0, (byte) 0xf0,
		0x1f, 0x00, 0x05, 0x00, 0x01, (byte) 0xff, (byte) 0x89, (byte) 0x99,
		0x3d, 0x1d, 0x00, 0x00, 0x00, 0x00, 0x49, 0x45,
		0x4e, 0x44, (byte) 0xae, 0x42, 0x60, (byte) 0x82
	};

	private Uri write(String name, byte[] data) throws Exception {
		File file = new File(getInstrumentation().getTargetContext().getCacheDir(), name);
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(data);
		}
		return Uri.fromFile(file);
	}

	public void testAudioContentUri() {
		assertEquals("content://media/external/audio/media", MediaStore.Audio.Media.getContentUri("external").toString());
	}

	public void testAudioContentUriForExternalPath() {
		String path = new File(Environment.getExternalStorageDirectory(), "Music/a.mp3").getPath();
		assertEquals("content://media/external_primary/audio/media", MediaStore.Audio.Media.getContentUriForPath(path).toString());
	}

	public void testGetBitmap() throws Exception {
		Uri uri = write("pixel.png", PNG);
		Bitmap bitmap = MediaStore.Images.Media.getBitmap(getInstrumentation().getTargetContext().getContentResolver(), uri);
		assertEquals(1, bitmap.getWidth());
		assertEquals(1, bitmap.getHeight());
	}

	public void testGetBitmapNotImage() throws Exception {
		Uri uri = write("text.png", "text".getBytes("US-ASCII"));
		assertNull(MediaStore.Images.Media.getBitmap(getInstrumentation().getTargetContext().getContentResolver(), uri));
	}
}
