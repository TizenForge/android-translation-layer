package test.junit;

import android.graphics.Bitmap;
import android.renderscript.Allocation;
import android.renderscript.Element;
import android.renderscript.RSIllegalArgumentException;
import android.renderscript.Script;
import android.renderscript.ScriptIntrinsicBlur;
import android.renderscript.Type;

public class ScriptIntrinsicBlurTest extends RenderScriptTestCase {
	private ScriptIntrinsicBlur script(Element element, float radius) {
		ScriptIntrinsicBlur script = ScriptIntrinsicBlur.create(rs, element);
		script.setRadius(radius);
		return script;
	}

	private String blur(Bitmap bitmap, float radius) {
		Bitmap result = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
		Allocation output = Allocation.createFromBitmap(rs, result);
		ScriptIntrinsicBlur script = script(Element.U8_4(rs), radius);
		script.setInput(Allocation.createFromBitmap(rs, bitmap));
		script.forEach(output);
		output.copyTo(result);
		return crc(result);
	}

	private String blurBytes(int width, int height) {
		Random random = new Random(width * height);
		byte[] bytes = new byte[width * height];
		for (int i = 0; i < bytes.length; i++)
			bytes[i] = (byte)(i % width * 6 + random.next() / 3);
		Type type = Type.createXY(rs, Element.U8(rs), width, height);
		Allocation input = Allocation.createTyped(rs, type), output = Allocation.createTyped(rs, type);
		input.copyFrom(bytes);
		ScriptIntrinsicBlur script = script(Element.U8(rs), 6);
		script.setInput(input);
		script.forEach(output);
		output.copyTo(bytes);
		return crc(bytes);
	}

	public void testOpaqueBitmap() {
		Bitmap bitmap = pattern(64, 40, true, 1);
		assertEquals("2b224bf0", blur(bitmap, 0.5f));
		assertEquals("ce4dc40", blur(bitmap, 1));
		assertEquals("40514547", blur(bitmap, 2.5f));
		assertEquals("226e3659", blur(bitmap, 5));
		assertEquals("40863f4d", blur(bitmap, 10));
		assertEquals("46cafdc4", blur(bitmap, 15));
		assertEquals("62af1a9", blur(bitmap, 25));
		assertEquals("5b81a25f", blur(pattern(120, 68, true, 5), 15));
	}

	public void testTranslucentBitmap() {
		Bitmap bitmap = pattern(33, 21, false, 2);
		assertEquals("355e8f55", blur(bitmap, 1));
		assertEquals("dd597961", blur(bitmap, 7));
		assertEquals("6503122b", blur(bitmap, 20));
	}

	public void testBitmapThatIsSmallerThanTheRadius() {
		assertEquals("10f4e4ec", blur(pattern(1, 1, true, 3), 4));
		assertEquals("90f7a466", blur(pattern(3, 9, true, 3), 4));
		assertEquals("ef669a08", blur(pattern(5, 2, true, 3), 4));
		assertEquals("64c9b2c8", blur(pattern(15, 3, true, 3), 4));
		assertEquals("5987d1f7", blur(pattern(16, 16, true, 3), 4));
		assertEquals("b9de3f2f", blur(pattern(17, 5, true, 3), 4));
	}

	public void testBytes() {
		assertEquals("6485ffca", blurBytes(40, 30));
		assertEquals("e6610538", blurBytes(7, 5));
		assertEquals("c5912a14", blurBytes(16, 3));
		assertEquals("6d5bba0b", blurBytes(33, 2));
	}

	public void testLaunchOptionsLimitTheOutput() {
		int width = 21, height = 13;
		Random random = new Random(9);
		byte[] bytes = new byte[width * height * 4];
		for (int i = 0; i < bytes.length; i++)
			bytes[i] = (byte)random.next();
		Type type = Type.createXY(rs, Element.U8_4(rs), width, height);
		Allocation input = Allocation.createTyped(rs, type), output = Allocation.createTyped(rs, type), part = Allocation.createTyped(rs, type);
		input.copyFrom(bytes);
		ScriptIntrinsicBlur script = script(Element.U8_4(rs), 3);
		script.setInput(input);
		script.forEach(output);
		output.copyTo(bytes);
		assertEquals("79122684", crc(bytes));

		part.copyFrom(new byte[bytes.length]);
		script.forEach(part, new Script.LaunchOptions().setX(2, 10).setY(1, 5));
		byte[] result = new byte[bytes.length];
		part.copyTo(result);
		for (int i = 0; i < result.length; i++) {
			int x = i / 4 % width, y = i / 4 / width;
			int expected = x >= 2 && x < 10 && y >= 1 && y < 5 ? bytes[i] & 0xff : 0;
			// The vector code and the scalar code of Android round differently.
			assertEquals("byte " + i, expected, result[i] & 0xff, expected == 0 ? 0 : 1);
		}
	}

	public void testRadiusMustBeInTheRange() {
		ScriptIntrinsicBlur script = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs));
		for (float radius : new float[] {0, -1, 25.5f}) {
			try {
				script.setRadius(radius);
				fail("radius " + radius);
			} catch (RSIllegalArgumentException e) {
				assertEquals("Radius out of range (0 < r <= 25).", e.getMessage());
			}
		}
	}

	public void testOnlyBytesAreSupported() {
		ScriptIntrinsicBlur script = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs));
		try {
			script.setInput(Allocation.createTyped(rs, Type.createXY(rs, Element.F32_4(rs), 4, 4)));
			fail();
		} catch (RSIllegalArgumentException e) {
			assertEquals("Unsupported element type.", e.getMessage());
		}
		try {
			ScriptIntrinsicBlur.create(rs, Element.F32_4(rs));
			fail();
		} catch (RSIllegalArgumentException e) {
			assertEquals("Unsupported element type.", e.getMessage());
		}
	}

	public void testKernelAndInputHaveIds() {
		ScriptIntrinsicBlur script = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs));
		assertNotNull(script.getKernelID());
		assertNotNull(script.getFieldID_Input());
	}
}
