package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import android.widget.TextView;

public class TextDrawTest extends GraphicsTestCase {
	private static final String EMOJI = "\ud83d\ude00";
	private Typeface mono;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		mono = Typeface.createFromAsset(getInstrumentation().getTargetContext().getAssets(), "conf.ttf");
	}

	private Paint paint(int flags, float size) {
		Paint paint = new Paint();
		paint.setFlags(flags);
		paint.setTypeface(mono);
		paint.setTextSize(size);
		return paint;
	}

	private static Bitmap text(final String text, final Paint paint) {
		return draw(200, 60, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawText(text, 10, 40, paint);
			}
		});
	}

	public void testLinearTextHasFractionalAdvances() {
		assertEquals(60f, paint(0, 10.5f).measureText("IIIIIIIIII"));
		assertEquals(60f, paint(Paint.SUBPIXEL_TEXT_FLAG, 10.5f).measureText("IIIIIIIIII"));
		assertEquals(63f, paint(Paint.LINEAR_TEXT_FLAG, 10.5f).measureText("IIIIIIIIII"));
		assertEquals("10,34,68,39 10,33,71,39", ink(text("IIIIIIIIII", paint(0, 10.5f))) + " " + ink(text("IIIIIIIIII", paint(Paint.LINEAR_TEXT_FLAG, 10.5f))));
	}

	public void testAntiAliasMakesPartialPixels() {
		Bitmap sharp = text("AB", paint(0, 20.9f));
		for (int pixel : pixels(sharp))
			assertTrue(Color.alpha(pixel) == 0 || Color.alpha(pixel) == 255);
		int partial = 0;
		for (int pixel : pixels(text("AB", paint(Paint.ANTI_ALIAS_FLAG, 20.9f))))
			if (Color.alpha(pixel) != 0 && Color.alpha(pixel) != 255)
				partial++;
		assertTrue(partial > 0);
	}

	public void testNulTakesNoSpaceAndDrawsNothing() {
		Paint paint = paint(Paint.ANTI_ALIAS_FLAG, 20);
		assertEquals(24f, paint.measureText("AB"));
		assertEquals(24f, paint.measureText("A\u0000B"));
		assertEquals(0f, paint.measureText("\u0000"));
		Rect bounds = new Rect();
		paint.getTextBounds("A\u0000B", 0, 3, bounds);
		assertEquals(new Rect(0, -14, 22, 0), bounds);
		assertSame(text("AB", paint), text("A\u0000B", paint));
		Paint system = new Paint();
		system.setTextSize(40);
		assertSame(text("ab", system), text("a\u0000b", system));
		Path path = new Path();
		paint.getTextPath("A\u0000B", 0, 3, 0, 20, path);
		RectF area = new RectF();
		path.computeBounds(area, true);
		assertEquals(22f, area.right, 0.01f);
		assertEquals(6f, area.top, 0.01f);
	}

	private static int coloredPixels(Bitmap bitmap) {
		int count = 0;
		for (int pixel : pixels(bitmap)) {
			int max = Math.max(Color.red(pixel), Math.max(Color.green(pixel), Color.blue(pixel)));
			int min = Math.min(Color.red(pixel), Math.min(Color.green(pixel), Color.blue(pixel)));
			if (max - min > 80)
				count++;
		}
		return count;
	}

	public void testEmojiIsOneColoredGlyph() {
		Paint paint = new Paint();
		paint.setTextSize(40);
		float width = paint.measureText(EMOJI);
		assertTrue(width >= 36 && width <= 60);
		assertEquals(paint.measureText("ab") + width, paint.measureText("a" + EMOJI + "b"), 1);
		Rect bounds = new Rect();
		paint.getTextBounds(EMOJI, 0, EMOJI.length(), bounds);
		assertTrue(bounds.height() >= 28 && bounds.height() <= 60);
		assertTrue(coloredPixels(text(EMOJI, paint)) > 50);
		assertEquals(0, coloredPixels(text("ab", paint)));
	}

	public void testEmojiInAView() {
		for (boolean hint : new boolean[] {false, true}) {
			final TextView view = new TextView(getInstrumentation().getTargetContext());
			if (hint)
				view.setHint(EMOJI);
			else
				view.setText(EMOJI);
			view.setTextSize(0, 40);
			view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
			view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
			assertTrue(view.getWidth() >= 36 && view.getWidth() <= 60);
			assertTrue(coloredPixels(draw(view.getWidth(), view.getHeight(), new Drawing() {
				@Override
				public void draw(Canvas canvas) {
					view.draw(canvas);
				}
			})) > 50);
		}
	}

	public void testTextRunDrawsThePartOfTheText() {
		final Paint paint = paint(0, 20);
		Bitmap expected = text("BB", paint);
		assertSame(expected, draw(200, 60, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawTextRun("AABB", 2, 4, 0, 4, 10, 40, false, paint);
			}
		}));
		assertSame(expected, draw(200, 60, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawTextRun("AABB".toCharArray(), 2, 2, 0, 4, 10, 40, false, paint);
			}
		}));
		assertSame(expected, draw(200, 60, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawText("AABB".toCharArray(), 2, 2, 10, 40, paint);
			}
		}));
		Canvas canvas = new Canvas(bitmap(10, 10));
		try {
			canvas.drawTextRun("abcdef", 1, 3, 2, 6, 0, 0, false, paint);
			fail();
		} catch (IndexOutOfBoundsException wanted) {
		}
		try {
			canvas.drawTextRun("abc", 0, 4, 0, 4, 0, 0, false, paint);
			fail();
		} catch (IndexOutOfBoundsException wanted) {
		}
	}

	@SuppressWarnings("deprecation")
	public void testEachCharacterHasItsPosition() {
		final Paint paint = paint(0, 20);
		Bitmap positions = draw(200, 60, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawPosText("AB", new float[] {4, 30, 60, 20}, paint);
			}
		});
		assertSame(draw(200, 60, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawText("A", 4, 30, paint);
				canvas.drawText("B", 60, 20, paint);
			}
		}), positions);
		try {
			new Canvas(bitmap(10, 10)).drawPosText("abc", new float[4], paint);
			fail();
		} catch (IndexOutOfBoundsException expected) {
		}
	}

	private static Bitmap onPath(final float x, final float y, final float endX, final float endY, final float offset, final Paint paint) {
		return draw(200, 200, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				Path path = new Path();
				path.moveTo(x, y);
				path.lineTo(endX, endY);
				canvas.drawTextOnPath("IIII", path, 0, offset, paint);
			}
		});
	}

	public void testTextFollowsAPath() {
		Paint paint = paint(0, 20);
		String horizontal = ink(onPath(10, 40, 190, 40, 0, paint));
		String vertical = ink(onPath(20, 10, 20, 190, 0, paint));
		paint.setTextAlign(Paint.Align.CENTER);
		String center = ink(onPath(10, 40, 190, 40, -10, paint));
		assertEquals("10,27,55,39 20,10,32,55 76,17,121,29", horizontal + " " + vertical + " " + center);
		assertEquals(Paint.Align.CENTER, paint.getTextAlign());
	}

	public void testThreadsCanMeasureAndDraw() throws Exception {
		final int[] failures = new int[1];
		Thread[] threads = new Thread[4];
		for (int t = 0; t < threads.length; t++) {
			final int id = t;
			threads[t] = new Thread() {
				@Override
				public void run() {
					try {
						Paint paint = new Paint();
						Rect bounds = new Rect();
						Canvas canvas = new Canvas(bitmap(100, 40));
						for (int i = 0; i < 1000; i++) {
							paint.setTextSize(10 + i % 7);
							String text = "\u05d0" + id + "x" + i + "\u05d1" + (char) (0x4e00 + id * 1000 + i);
							paint.measureText(text);
							paint.getTextBounds(text, 0, text.length(), bounds);
							canvas.drawText(text, 0, 30, paint);
						}
					} catch (Throwable e) {
						synchronized (failures) {
							failures[0]++;
						}
					}
				}
			};
			threads[t].start();
		}
		for (Thread thread : threads)
			thread.join(60000);
		assertEquals(0, failures[0]);
		assertFalse(threads[0].isAlive() || threads[1].isAlive() || threads[2].isAlive() || threads[3].isAlive());
	}
}
