package test.junit;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import android.graphics.fonts.FontStyle;
import android.graphics.fonts.FontVariationAxis;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class FontTest extends InstrumentationTestCase {
	private File file;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		file = new File(getInstrumentation().getTargetContext().getCacheDir(), "conf.ttf");
		try (InputStream in = getInstrumentation().getTargetContext().getAssets().open("conf.ttf");
		     OutputStream out = new FileOutputStream(file)) {
			byte[] buffer = new byte[65536];
			for (int n; (n = in.read(buffer)) > 0;)
				out.write(buffer, 0, n);
		}
	}

	public void testStyleComesFromTheFileOrTheBuilder() throws Exception {
		Font font = new Font.Builder(file).build();
		assertEquals(new FontStyle(400, FontStyle.FONT_SLANT_UPRIGHT), font.getStyle());
		assertEquals(0, font.getTtcIndex());
		assertEquals(file, font.getFile());
		Font bold = new Font.Builder(file).setWeight(700).setSlant(FontStyle.FONT_SLANT_ITALIC).build();
		assertEquals(new FontStyle(700, FontStyle.FONT_SLANT_ITALIC), bold.getStyle());
		assertFalse(font.equals(bold));
	}

	public void testAxesAreKept() throws Exception {
		Font font = new Font.Builder(file).setFontVariationSettings("'wght' 500").build();
		FontVariationAxis[] axes = font.getAxes();
		assertEquals(1, axes.length);
		assertEquals("wght", axes[0].getTag());
		assertEquals(500f, axes[0].getStyleValue());
	}

	public void testFamilyRefusesTheSameStyleTwice() throws Exception {
		Font font = new Font.Builder(file).build();
		FontFamily.Builder builder = new FontFamily.Builder(font);
		try {
			builder.addFont(new Font.Builder(file).build());
			fail();
		} catch (IllegalArgumentException expected) {
		}
		builder.addFont(new Font.Builder(file).setWeight(700).build());
		FontFamily family = builder.build();
		assertEquals(2, family.getSize());
		assertEquals(font, family.getFont(0));
	}

	public void testMissingFileThrowsAtBuild() {
		try {
			new Font.Builder(new File(file.getParentFile(), "none.ttf")).build();
			fail();
		} catch (java.io.IOException expected) {
		}
	}

	public void testCustomFallbackMeasuresText() throws Exception {
		FontFamily family = new FontFamily.Builder(new Font.Builder(file).build()).build();
		Typeface face = new Typeface.CustomFallbackBuilder(family).setSystemFallback("serif").build();
		Paint paint = new Paint();
		paint.setTextSize(100);
		paint.setTypeface(face);
		float custom = paint.measureText("Hello");
		paint.setTypeface(Typeface.createFromFile(file));
		assertEquals(paint.measureText("Hello"), custom);
		assertEquals(400, face.getWeight());
	}
}
