package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;

public class RenderEffectTest extends WindowTestCase {
	private static final RenderEffect GREEN = RenderEffect.createColorFilterEffect(new PorterDuffColorFilter(Color.GREEN, PorterDuff.Mode.SRC_IN));
	private FrameLayout parent;
	private View view;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		parent = new FrameLayout(activity);
		parent.setBackgroundColor(Color.BLACK);
		view = new View(activity) {
			@Override
			protected void onDraw(Canvas canvas) {
				canvas.save();
				canvas.clipRect(0, 0, 40, 80);
				canvas.drawColor(Color.RED);
				canvas.restore();
				canvas.save();
				canvas.clipRect(40, 0, 80, 80);
				canvas.drawColor(Color.BLUE);
				canvas.restore();
			}
		};
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(80, 80);
		params.leftMargin = 40;
		params.topMargin = 40;
		parent.addView(view, params);
	}

	private Bitmap draw(RenderEffect effect, float alpha) throws Throwable {
		view.setRenderEffect(effect);
		view.setAlpha(alpha);
		runTestOnUiThread(new Runnable() {
			@Override
			public void run() {
				activity.root.addView(parent, new FrameLayout.LayoutParams(160, 160));
			}
		});
		waitForLayout(parent);
		int[] origin = new int[2];
		parent.getLocationOnScreen(origin);
		long end = SystemClock.uptimeMillis() + WAIT_MILLIS;
		Bitmap last = null;
		while (SystemClock.uptimeMillis() < end) {
			Bitmap screen = getInstrumentation().getUiAutomation().takeScreenshot();
			Bitmap shot = Bitmap.createBitmap(screen, origin[0], origin[1], 160, 160).copy(Bitmap.Config.ARGB_8888, false);
			if (shot.getPixel(5, 5) == Color.BLACK && shot.getPixel(80, 80) != Color.BLACK && last != null && shot.sameAs(last))
				return shot;
			last = shot;
			SystemClock.sleep(50);
		}
		fail("no stable picture");
		return null;
	}

	private static void assertNear(int red, int green, int blue, int color) {
		String text = Integer.toHexString(color);
		assertTrue(text, Math.abs(red - Color.red(color)) <= 24 && Math.abs(green - Color.green(color)) <= 24 && Math.abs(blue - Color.blue(color)) <= 24);
	}

	public void testClampBlurMixesTheMiddleAndKeepsTheEdges() throws Throwable {
		Bitmap shot = draw(RenderEffect.createBlurEffect(8, 8, Shader.TileMode.CLAMP), 1);
		assertNear(255, 0, 0, shot.getPixel(45, 80));
		assertNear(128, 0, 128, shot.getPixel(80, 80));
		assertNear(0, 0, 255, shot.getPixel(115, 80));
		assertEquals(Color.BLACK, shot.getPixel(130, 80));
	}

	public void testDecalBlurFadesAtTheEdges() throws Throwable {
		Bitmap shot = draw(RenderEffect.createBlurEffect(8, 8, Shader.TileMode.DECAL), 1);
		assertNear(140, 0, 0, shot.getPixel(41, 80));
		assertNear(255, 0, 0, shot.getPixel(60, 80));
		assertNear(0, 0, 140, shot.getPixel(118, 80));
	}

	public void testOffsetMovesThePicture() throws Throwable {
		Bitmap shot = draw(RenderEffect.createOffsetEffect(20, 0), 1);
		assertEquals(Color.BLACK, shot.getPixel(45, 80));
		assertEquals(Color.RED, shot.getPixel(70, 80));
		assertEquals(Color.BLUE, shot.getPixel(115, 80));
		assertEquals(Color.BLACK, shot.getPixel(130, 80));
	}

	public void testChainAppliesBothEffects() throws Throwable {
		Bitmap shot = draw(RenderEffect.createChainEffect(GREEN, RenderEffect.createOffsetEffect(-20, 0)), 1);
		assertEquals(Color.BLACK, shot.getPixel(30, 80));
		assertEquals(Color.GREEN, shot.getPixel(45, 80));
		assertEquals(Color.GREEN, shot.getPixel(90, 80));
		assertEquals(Color.BLACK, shot.getPixel(110, 80));
	}

	public void testAlphaAppliesAfterTheColorFilter() throws Throwable {
		Bitmap shot = draw(GREEN, 0.5f);
		assertNear(0, 128, 0, shot.getPixel(45, 45));
		assertNear(0, 128, 0, shot.getPixel(115, 115));
		assertEquals(Color.BLACK, shot.getPixel(130, 80));
	}
}
