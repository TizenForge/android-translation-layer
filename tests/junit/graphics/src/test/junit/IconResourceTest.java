package test.junit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import java.io.File;
import java.io.FileOutputStream;

public class IconResourceTest extends GraphicsTestCase {
	private static final int GRAY = 0xff808080;
	private Context context;
	private int gray;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		gray = context.getResources().getIdentifier("gray", "drawable", context.getPackageName());
	}

	private static int center(final Drawable drawable) {
		return draw(8, 8, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				drawable.setBounds(0, 0, 8, 8);
				drawable.draw(canvas);
			}
		}).getPixel(4, 4);
	}

	public void testResourceComesFromThePackage() {
		assertEquals(GRAY, center(Icon.createWithResource(context, gray).loadDrawable(context)));
		assertEquals(GRAY, center(Icon.createWithResource("", gray).loadDrawable(context)));
		assertNull(Icon.createWithResource("test.junit.missing", gray).loadDrawable(context));
		assertNotNull(Icon.createWithResource("android", android.R.drawable.ic_delete).loadDrawable(context));
	}

	public void testTintDoesNotChangeTheSharedDrawable() {
		Icon icon = Icon.createWithResource(context, gray).setTint(Color.BLUE);
		assertEquals(Color.BLUE, center(icon.loadDrawable(context)));
		assertEquals(GRAY, center(context.getDrawable(gray)));
	}

	public void testFileIcons() throws Exception {
		File file = new File(context.getCacheDir(), "icon.png");
		Bitmap bitmap = bitmap(7, 3);
		bitmap.eraseColor(Color.GREEN);
		FileOutputStream out = new FileOutputStream(file);
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		out.close();
		Icon[] icons = {Icon.createWithContentUri(Uri.fromFile(file)), Icon.createWithContentUri(file.getPath()), Icon.createWithFilePath(file.getPath())};
		for (Icon icon : icons) {
			Drawable drawable = icon.loadDrawable(context);
			assertEquals(7, drawable.getIntrinsicWidth());
			assertEquals(3, drawable.getIntrinsicHeight());
			assertEquals(Color.GREEN, center(drawable));
		}
		assertTrue(file.delete());
		assertNull(icons[0].loadDrawable(context));
	}
}
