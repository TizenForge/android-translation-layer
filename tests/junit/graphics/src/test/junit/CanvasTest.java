package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;

public class CanvasTest extends GraphicsTestCase {
	private static String clipBounds(Canvas canvas) {
		Rect bounds = new Rect();
		return canvas.getClipBounds(bounds) + " " + bounds.flattenToString();
	}

	public void testClipBoundsFollowTheMatrixAndTheSave() {
		Canvas canvas = new Canvas(bitmap(100, 50));
		assertEquals("true 0 0 100 50", clipBounds(canvas));
		canvas.save();
		canvas.translate(10, 10);
		canvas.clipRect(0, 0, 20, 20);
		assertEquals("true 0 0 20 20", clipBounds(canvas));
		canvas.restore();
		assertEquals("true 0 0 100 50", clipBounds(canvas));
		canvas.clipRect(200, 200, 300, 300);
		assertEquals("false 0 0 0 0", clipBounds(canvas));
	}

	public void testClipMethodsTellIfTheClipIsNotEmpty() {
		Canvas canvas = new Canvas(bitmap(100, 100));
		int count = canvas.save();
		assertTrue(canvas.clipRect(10, 10, 50, 50));
		assertTrue(canvas.clipRect(new RectF(40, 40, 70, 70)));
		assertTrue(canvas.clipPath(square(42, 42, 48, 48)));
		assertFalse(canvas.clipPath(square(60, 60, 80, 80)));
		canvas.restoreToCount(count);
		canvas.save();
		canvas.clipRect(10, 10, 50, 50);
		assertFalse(canvas.clipRect(60, 60, 80, 80));
		canvas.restoreToCount(count);
		canvas.save();
		assertFalse(canvas.clipRect(200, 200, 300, 300));
		canvas.restoreToCount(count);
		assertFalse(canvas.clipOutRect(0, 0, 100, 100));
	}

	@SuppressWarnings("deprecation")
	public void testClipOutKeepsTheOtherSide() {
		Bitmap rect = draw(10, 10, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				assertTrue(canvas.clipOutRect(2, 2, 8, 8));
				canvas.drawColor(Color.GREEN);
			}
		});
		assertPixel(0, rect, 5, 5);
		assertPixel(Color.GREEN, rect, 0, 0);
		Bitmap path = draw(10, 10, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.clipPath(square(0, 0, 3, 10), Region.Op.DIFFERENCE);
				canvas.clipOutPath(square(7, 0, 10, 10));
				canvas.drawColor(Color.BLUE);
			}
		});
		assertEquals("3,0,6,9", ink(path));
	}

	@SuppressWarnings("deprecation")
	private static void assertExpandingClipIsRefused(Canvas canvas) {
		for (Region.Op op : new Region.Op[] {Region.Op.UNION, Region.Op.XOR, Region.Op.REPLACE, Region.Op.REVERSE_DIFFERENCE}) {
			try {
				canvas.clipRect(0, 0, 2, 2, op);
				fail(op.toString());
			} catch (IllegalArgumentException expected) {
			}
		}
		assertTrue(canvas.clipRect(0, 0, 2, 2, Region.Op.INTERSECT));
	}

	public void testClipCannotGrow() {
		assertExpandingClipIsRefused(new Canvas(bitmap(4, 4)));
		record(4, 4, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				assertExpandingClipIsRefused(canvas);
			}
		});
	}

	private static void assertQuickReject(Canvas canvas) {
		canvas.clipRect(0, 0, 100, 100);
		assertFalse(canvas.quickReject(20, 20, 30, 30));
		assertTrue(canvas.quickReject(200, 200, 300, 300));
		assertTrue(canvas.quickReject(20, 20, 20, 30));
		int count = canvas.save();
		canvas.clipRect(10, 10, 50, 50);
		assertFalse(canvas.quickReject(40, 40, 70, 70));
		assertTrue(canvas.quickReject(60, 60, 70, 70));
		assertFalse("one pixel of margin", canvas.quickReject(50.5f, 20, 60, 30));
		assertTrue(canvas.quickReject(52, 20, 60, 30));
		assertFalse(canvas.quickReject(new RectF(20, 20, 30, 30)));
		assertTrue(canvas.quickReject(new RectF(60, 60, 70, 70)));
		assertFalse(canvas.quickReject(square(20, 20, 30, 30)));
		assertTrue(canvas.quickReject(square(60, 60, 70, 70)));
		assertTrue(canvas.quickReject(new Path()));
		canvas.translate(40, 40);
		assertFalse(canvas.quickReject(-20, -20, -10, -10));
		assertTrue(canvas.quickReject(20, 20, 30, 30));
		canvas.scale(2, 2);
		assertFalse(canvas.quickReject(-10, -10, -5, -5));
		assertTrue(canvas.quickReject(10, 10, 15, 15));
		canvas.restoreToCount(count);
		assertFalse(canvas.quickReject(60, 60, 70, 70));
	}

	@SuppressWarnings("deprecation")
	public void testQuickRejectUsesTheClipAndTheMatrix() {
		Canvas canvas = new Canvas(bitmap(100, 100));
		assertQuickReject(canvas);
		assertFalse(canvas.quickReject(20, 20, 30, 30, Canvas.EdgeType.BW));
		assertTrue(canvas.quickReject(200, 200, 300, 300, Canvas.EdgeType.AA));
		canvas.clipOutRect(0, 0, 100, 100);
		assertTrue(canvas.quickReject(20, 20, 30, 30));
		assertTrue(new Canvas().quickReject(0, 0, 10, 10));
		record(200, 200, new Drawing() {
			@Override
			public void draw(Canvas recording) {
				assertQuickReject(recording);
			}
		});
	}

	public void testCanvasWithoutABitmapIgnoresTheCalls() {
		Canvas canvas = new Canvas();
		int count = canvas.save();
		canvas.translate(2, 3);
		canvas.clipRect(0, 0, 5, 5);
		canvas.drawColor(Color.RED);
		canvas.drawPath(square(0, 0, 4, 4), fill(Color.RED));
		canvas.drawText("x", 0, 0, fill(Color.RED));
		canvas.drawBitmap(bitmap(2, 2), 0, 0, null);
		canvas.restoreToCount(count);
		assertEquals(1, canvas.getSaveCount());
		assertEquals(0, canvas.getWidth());
		assertEquals(0, canvas.getHeight());
		assertEquals("false 0 0 0 0", clipBounds(canvas));
	}

	public void testSetBitmapStartsWithANewState() {
		Bitmap first = bitmap(10, 10);
		Bitmap second = bitmap(10, 10);
		Canvas canvas = new Canvas(first);
		canvas.save();
		canvas.translate(3, 3);
		canvas.setBitmap(second);
		assertEquals(1, canvas.getSaveCount());
		canvas.drawRect(0, 0, 2, 2, fill(Color.RED));
		assertEquals("none", ink(first));
		assertEquals("0,0,1,1", ink(second));
		canvas.setBitmap(null);
		canvas.drawColor(Color.BLUE);
		assertEquals("0,0,1,1", ink(second));
		assertEquals(0, canvas.getWidth());
	}

	public void testStateStaysWhenTheBitmapIsReadAndWritten() {
		Bitmap bitmap = bitmap(20, 20);
		Canvas canvas = new Canvas(bitmap);
		Canvas other = new Canvas(bitmap);
		canvas.save();
		canvas.translate(5, 5);
		canvas.clipRect(0, 0, 4, 4);
		bitmap.setPixel(19, 19, Color.GREEN);
		assertPixel(Color.GREEN, bitmap, 19, 19);
		other.drawRect(0, 0, 2, 2, fill(Color.BLUE));
		canvas.drawColor(Color.RED);
		assertPixel(Color.RED, bitmap, 5, 5);
		assertPixel(Color.RED, bitmap, 8, 8);
		assertPixel(0, bitmap, 9, 9);
		assertPixel(Color.BLUE, bitmap, 1, 1);
		bitmap.eraseColor(0);
		canvas.restore();
		canvas.drawRect(0, 0, 2, 2, fill(Color.RED));
		assertEquals("0,0,1,1", ink(bitmap));
	}

	@SuppressWarnings("deprecation")
	private static String values(Canvas canvas) {
		return canvas.getMatrix().toShortString();
	}

	public void testMatrixCanBeSetAgainAfterNullAndZeroScale() {
		Bitmap bitmap = bitmap(20, 10);
		Canvas canvas = new Canvas(bitmap);
		canvas.translate(5, 5);
		canvas.setMatrix(null);
		assertEquals("[1.0, 0.0, 0.0][0.0, 1.0, 0.0][0.0, 0.0, 1.0]", values(canvas));
		Matrix matrix = new Matrix();
		matrix.setScale(0, 0);
		canvas.setMatrix(matrix);
		matrix.setTranslate(10, 0);
		canvas.setMatrix(matrix);
		assertEquals("[1.0, 0.0, 10.0][0.0, 1.0, 0.0][0.0, 0.0, 1.0]", values(canvas));
		canvas.drawRect(0, 0, 2, 2, fill(Color.RED));
		assertEquals("10,0,11,1", ink(bitmap));
	}

	public void testSkew() {
		Bitmap bitmap = bitmap(40, 40);
		Canvas canvas = new Canvas(bitmap);
		canvas.translate(5, 5);
		canvas.skew(0, 0.5f);
		assertEquals("[1.0, 0.0, 5.0][0.5, 1.0, 5.0][0.0, 0.0, 1.0]", values(canvas));
		canvas.drawRect(0, 0, 10, 4, fill(Color.BLACK));
		assertEquals("5,5,14,13", ink(bitmap));
	}

	public void testLayerAlphaAndBounds() {
		Bitmap half = bitmap(10, 10);
		Canvas canvas = new Canvas(half);
		int count = canvas.saveLayerAlpha(null, 128);
		assertEquals(1, count);
		assertEquals(2, canvas.getSaveCount());
		canvas.drawColor(Color.RED);
		canvas.restoreToCount(count);
		assertEquals(128, Color.alpha(half.getPixel(5, 5)), 1);
		Bitmap quarter = draw(10, 10, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.saveLayer(new RectF(0, 0, 5, 10), fill(0x40000000));
				canvas.drawColor(Color.BLUE);
				canvas.restore();
			}
		});
		assertEquals(64, Color.alpha(quarter.getPixel(2, 5)), 1);
		assertPixel(0, quarter, 7, 5);
	}

	public void testLayerUsesTheBlendModeOfItsPaint() {
		Bitmap bitmap = draw(10, 10, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawColor(Color.BLUE);
				Paint paint = new Paint();
				paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
				canvas.saveLayer(null, paint);
				canvas.drawRect(0, 0, 5, 10, fill(Color.BLACK));
				canvas.restore();
			}
		});
		assertEquals("5,0,9,9", ink(bitmap));
	}

	public void testDrawColorUsesTheBlendMode() {
		Bitmap bitmap = bitmap(10, 10);
		Canvas canvas = new Canvas(bitmap);
		canvas.drawRGB(0, 0, 255);
		assertPixel(Color.BLUE, bitmap, 5, 5);
		canvas.drawARGB(0, 255, 0, 0);
		assertPixel(Color.BLUE, bitmap, 5, 5);
		canvas.drawColor(0x8000ff00, PorterDuff.Mode.SRC);
		assertPixel(0x8000ff00, bitmap, 5, 5);
		canvas.drawColor(Color.RED, PorterDuff.Mode.SRC_OVER);
		canvas.drawColor(Color.GREEN, PorterDuff.Mode.DST_OVER);
		assertPixel(Color.RED, bitmap, 5, 5);
		canvas.clipRect(5, 0, 10, 10);
		canvas.drawColor(0, PorterDuff.Mode.CLEAR);
		assertEquals("0,0,4,9", ink(bitmap));
		canvas.drawColor(Color.GREEN, PorterDuff.Mode.DST_OVER);
		assertPixel(Color.GREEN, bitmap, 7, 5);
		assertPixel(Color.RED, bitmap, 2, 5);
	}

	private static Bitmap arc(final float left, final float top, final float right, final float bottom,
	                          final float start, final float sweep, final boolean center, final Paint paint) {
		return draw(20, 20, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawArc(new RectF(left, top, right, bottom), start, sweep, center, paint);
			}
		});
	}

	public void testArc() {
		Paint red = fill(Color.RED);
		Bitmap wedge = arc(0, 0, 20, 20, 0, 90, true, red);
		assertPixel(Color.RED, wedge, 12, 12);
		assertPixel(Color.RED, wedge, 16, 16);
		Bitmap chord = arc(0, 0, 20, 20, 0, 90, false, red);
		assertPixel(0, chord, 12, 12);
		assertPixel(Color.RED, chord, 16, 16);
		Bitmap full = arc(0, 0, 20, 20, 45, 360, false, red);
		assertPixel(Color.RED, full, 10, 10);
		assertPixel(Color.RED, full, 2, 10);
		assertEquals("none", ink(arc(0, 0, 20, 20, 0, 0, true, stroke(Color.BLUE, 4))));
		assertEquals("none", ink(arc(2, 10, 18, 10, 0, 90, true, stroke(Color.BLUE, 4))));
		Bitmap reversed = arc(18, 18, 2, 2, 0, 360, true, red);
		assertPixel(Color.RED, reversed, 10, 10);
		assertPixel(0, reversed, 2, 2);
	}

	public void testCircleAndOval() {
		Bitmap circle = draw(40, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawCircle(20, 20, 10, fill(Color.RED));
			}
		});
		assertEquals("10,10,29,29", ink(circle));
		assertPixel(0, circle, 11, 11);
		Bitmap empty = draw(40, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawCircle(20, 20, -10, fill(Color.RED));
				canvas.drawCircle(20, 20, 0, stroke(Color.RED, 6));
			}
		});
		assertEquals("none", ink(empty));
		Bitmap reversed = draw(40, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawOval(30, 30, 10, 10, fill(Color.RED));
			}
		});
		assertEquals("10,10,29,29", ink(reversed));
		assertPixel(0, reversed, 11, 11);
	}

	public void testDoubleRoundRect() {
		final RectF outer = new RectF(0, 0, 40, 40);
		final RectF inner = new RectF(10, 10, 30, 30);
		Bitmap round = draw(40, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawDoubleRoundRect(outer, 20, 20, inner, 10, 10, fill(Color.RED));
			}
		});
		assertPixel(0, round, 1, 1);
		assertPixel(Color.RED, round, 11, 11);
		assertPixel(Color.RED, round, 20, 4);
		assertPixel(0, round, 20, 20);
		Bitmap corners = draw(40, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawDoubleRoundRect(outer, new float[] {20, 20, 0, 0, 20, 20, 0, 0}, inner, new float[8], fill(Color.RED));
			}
		});
		assertPixel(0, corners, 1, 1);
		assertPixel(Color.RED, corners, 38, 1);
		assertPixel(0, corners, 11, 11);
		Bitmap notInside = draw(40, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawDoubleRoundRect(new RectF(0, 0, 20, 20), 0, 0, inner, 0, 0, fill(Color.RED));
			}
		});
		assertEquals("none", ink(notInside));
		try {
			new Canvas(bitmap(4, 4)).drawDoubleRoundRect(outer, new float[4], inner, new float[8], fill(Color.RED));
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testPoints() {
		Bitmap bitmap = draw(20, 20, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				Paint paint = fill(Color.RED);
				paint.setStrokeWidth(3);
				canvas.drawPoints(new float[] {0, 0, 9, 9, 3, 15}, 2, 2, paint);
				canvas.drawPoint(15, 5, paint);
			}
		});
		assertPixel(Color.RED, bitmap, 9, 9);
		assertPixel(Color.RED, bitmap, 15, 5);
		assertPixel(0, bitmap, 3, 15);
		assertPixel(0, bitmap, 0, 0);
	}

	private static Bitmap twoColors() {
		Bitmap bitmap = bitmap(10, 10);
		bitmap.eraseColor(Color.BLUE);
		new Canvas(bitmap).drawRect(0, 0, 5, 10, fill(Color.RED));
		return bitmap;
	}

	public void testBitmapMesh() {
		Bitmap mirror = draw(40, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawBitmapMesh(twoColors(), 1, 1, new float[] {40, 0, 0, 0, 40, 40, 0, 40}, 0, null, 0, null);
			}
		});
		assertPixel(Color.BLUE, mirror, 5, 20);
		assertPixel(Color.RED, mirror, 34, 20);
		Bitmap grid = draw(40, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawBitmapMesh(twoColors(), 2, 1, new float[] {0, 0, 20, 0, 40, 0, 0, 20, 20, 20, 40, 20}, 0, null, 0, null);
			}
		});
		assertPixel(Color.RED, grid, 5, 10);
		assertPixel(Color.BLUE, grid, 34, 10);
		assertPixel(0, grid, 20, 30);
		Bitmap colors = draw(40, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				Bitmap white = bitmap(4, 4);
				white.eraseColor(Color.WHITE);
				int[] green = {Color.GREEN, Color.GREEN, Color.GREEN, Color.GREEN};
				canvas.drawBitmapMesh(white, 1, 1, new float[] {0, 0, 40, 0, 0, 40, 40, 40}, 0, green, 0, null);
			}
		});
		assertPixel(Color.GREEN, colors, 20, 20);
	}

	public void testBitmapMeshChecksTheArrays() {
		Canvas canvas = new Canvas(bitmap(10, 10));
		canvas.drawBitmapMesh(twoColors(), 0, 1, new float[0], 0, null, 0, null);
		assertMeshRefused(canvas, 1, new float[6], null);
		assertMeshRefused(canvas, -1, new float[8], null);
		assertMeshRefused(canvas, 1, new float[8], new int[3]);
	}

	private static void assertMeshRefused(Canvas canvas, int width, float[] vertices, int[] colors) {
		try {
			canvas.drawBitmapMesh(twoColors(), width, 1, vertices, 0, colors, 0, null);
			fail();
		} catch (ArrayIndexOutOfBoundsException expected) {
		}
	}

	@SuppressWarnings("deprecation")
	public void testBitmapFromColors() {
		Bitmap bitmap = draw(10, 10, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawBitmap(new int[] {Color.RED, Color.GREEN, Color.BLUE, 0, 0, 0, 0, 0}, 0, 4, 2f, 3f, 2, 2, true, null);
			}
		});
		assertPixel(Color.RED, bitmap, 2, 3);
		assertPixel(Color.GREEN, bitmap, 3, 3);
		assertPixel(0, bitmap, 4, 3);
		assertPixel(0, bitmap, 2, 4);
		Bitmap opaque = draw(2, 1, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawBitmap(new int[] {0x00ff0000, 0x00123456}, 0, 2, 0, 0, 2, 1, false, null);
			}
		});
		assertPixel(Color.RED, opaque, 0, 0);
		Canvas canvas = new Canvas(bitmap(10, 10));
		try {
			canvas.drawBitmap(new int[8], 0, 1, 0, 0, 2, 2, true, null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			canvas.drawBitmap(new int[8], 6, 4, 0, 0, 4, 1, true, null);
			fail();
		} catch (ArrayIndexOutOfBoundsException expected) {
		}
	}

	public void testBitmapAtAFractionOfAPixel() {
		Bitmap bitmap = draw(20, 20, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				Bitmap red = bitmap(10, 10);
				red.eraseColor(Color.RED);
				canvas.drawBitmap(red, 5.6f, 0, null);
				canvas.drawBitmap(red, null, new RectF(0, 12, 5.6f, 17.6f), null);
			}
		});
		assertPixel(0, bitmap, 5, 2);
		assertPixel(Color.RED, bitmap, 15, 2);
		assertPixel(Color.RED, bitmap, 5, 14);
		assertPixel(Color.RED, bitmap, 2, 17);
	}

	public void testLargestBitmap() {
		Canvas canvas = new Canvas(bitmap(4, 4));
		assertEquals(32766, canvas.getMaximumBitmapWidth());
		assertEquals(32766, canvas.getMaximumBitmapHeight());
	}

	public void testInversePathFillsAndClipsTheOutside() {
		final Path path = new Path();
		path.moveTo(5, 5);
		path.lineTo(15, 5);
		path.lineTo(15, 15);
		path.lineTo(5, 15);
		path.close();
		path.setFillType(Path.FillType.INVERSE_WINDING);
		Bitmap filled = draw(20, 20, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawPath(path, fill(Color.RED));
			}
		});
		assertPixel(0, filled, 10, 10);
		assertPixel(Color.RED, filled, 2, 2);
		Bitmap clipped = draw(20, 20, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				assertTrue(canvas.clipPath(path));
				canvas.drawColor(Color.GREEN);
			}
		});
		assertPixel(0, clipped, 10, 10);
		assertPixel(Color.GREEN, clipped, 2, 2);
		final Path right = new Path();
		assertTrue(right.op(path, square(10, 0, 20, 20), Path.Op.INTERSECT));
		Bitmap intersection = draw(20, 20, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawPath(right, fill(Color.RED));
			}
		});
		assertPixel(Color.RED, intersection, 17, 10);
		assertPixel(0, intersection, 12, 10);
		assertPixel(0, intersection, 2, 10);
	}

	public void testInverseFillTypeIsIgnoredForRectsOnly() {
		final Path path = square(5, 5, 15, 15);
		path.setFillType(Path.FillType.INVERSE_WINDING);
		Bitmap bitmap = draw(20, 20, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawPath(path, fill(Color.RED));
			}
		});
		assertEquals("5,5,14,14", ink(bitmap));
	}
}
