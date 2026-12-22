package test.junit;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.NinePatchDrawable;
import android.view.View;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

public class NinePatchResourceTest extends GraphicsTestCase {
	private Resources resources;
	private int dpi;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		resources = getInstrumentation().getTargetContext().getResources();
		dpi = resources.getDisplayMetrics().densityDpi;
	}

	private int id(String name) {
		return resources.getIdentifier(name, "drawable", getInstrumentation().getTargetContext().getPackageName());
	}

	private Drawable load(String name) {
		return resources.getDrawable(id(name), null);
	}

	private static String size(Drawable drawable) {
		return drawable.getIntrinsicWidth() + "x" + drawable.getIntrinsicHeight();
	}

	private static Rect padding(Drawable drawable) {
		Rect padding = new Rect();
		drawable.getPadding(padding);
		return padding;
	}

	private static Bitmap render(final Drawable drawable) {
		return draw(60, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				drawable.setBounds(0, 0, 60, 40);
				drawable.draw(canvas);
			}
		});
	}

	private static void assertBorder(int border, Drawable drawable) {
		Bitmap bitmap = render(drawable);
		assertPixel(Color.GREEN, bitmap, 30, 20);
		assertPixel(Color.RED, bitmap, 1, 1);
		assertPixel(Color.RED, bitmap, 58, 38);
		assertPixel(border, bitmap, 6, 6);
		assertPixel(border, bitmap, 53, 33);
	}

	public void testPatchScalesFromItsDensity() {
		assertEquals(320, dpi);
		Drawable mdpi = load("nine_mdpi");
		assertEquals("20x20", size(mdpi));
		assertEquals(new Rect(2, 4, 6, 8), padding(mdpi));
		assertBorder(Color.RED, mdpi);
		Drawable xhdpi = load("nine_xhdpi");
		assertEquals("10x10", size(xhdpi));
		assertEquals(new Rect(1, 2, 3, 4), padding(xhdpi));
		assertBorder(Color.GREEN, xhdpi);
	}

	public void testViewTakesThePaddingAndTheSize() {
		View view = new View(getInstrumentation().getTargetContext());
		view.setBackground(load("nine_mdpi"));
		view.measure(0, 0);
		assertEquals(20, view.getMeasuredWidth());
		assertEquals(20, view.getMeasuredHeight());
		assertEquals(new Rect(2, 4, 6, 8), new Rect(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), view.getPaddingBottom()));
	}

	@SuppressWarnings("deprecation")
	public void testEachDensityHasItsOwnDrawable() {
		for (String name : new String[] {"nine_mdpi", "plain_mdpi"}) {
			String size = size(load(name));
			String half = size(resources.getDrawableForDensity(id(name), 160));
			String twice = size(resources.getDrawableForDensity(id(name), 640));
			assertEquals(name.equals("plain_mdpi") ? "20x12" : "20x20", size);
			assertEquals(name.equals("plain_mdpi") ? "10x6" : "10x10", half);
			assertEquals(name.equals("plain_mdpi") ? "40x24" : "40x40", twice);
			assertEquals(size, size(resources.getDrawableForDensity(id(name), 0)));
			assertEquals(size, size(load(name)));
		}
	}

	public void testOtherImageFormats() {
		assertEquals("16x8", size(load("bmp_mdpi")));
		assertEquals("2x2", size(load("gif_mdpi")));
	}

	public void testCopyWithoutResourcesHasNoScale() {
		Drawable.ConstantState state = load("nine_mdpi").getConstantState();
		Drawable plain = state.newDrawable();
		assertEquals("10x10", size(plain));
		assertEquals(new Rect(1, 2, 3, 4), padding(plain));
		Drawable scaled = state.newDrawable(resources);
		assertEquals("20x20", size(scaled));
		assertEquals(new Rect(2, 4, 6, 8), padding(scaled));
	}

	public void testLayerMutateDropsTheScaleOfTheChild() {
		LayerDrawable layer = new LayerDrawable(new Drawable[] {load("nine_mdpi")});
		assertEquals("20x20", size(layer));
		assertEquals(new Rect(2, 4, 6, 8), padding(layer));
		layer.mutate();
		assertEquals("10x10", size(layer));
		assertEquals(new Rect(1, 2, 3, 4), padding(layer));
		assertBorder(Color.RED, layer);
	}

	public void testBitmapCopyWithoutResourcesKeepsTheScale() {
		BitmapDrawable drawable = (BitmapDrawable) load("plain_mdpi");
		assertEquals(160, drawable.getBitmap().getDensity());
		assertEquals(10, drawable.getBitmap().getWidth());
		assertEquals("20x12", size(drawable.getConstantState().newDrawable()));
	}

	public void testOpticalInsetsScale() {
		Drawable insets = load("nine_insets");
		assertEquals(Insets.of(1, 3, 2, 1), insets.getOpticalInsets());
		assertEquals(Insets.of(1, 3, 2, 1), insets.getConstantState().newDrawable().getOpticalInsets());
		NinePatchDrawable scaled = (NinePatchDrawable) load("nine_insets_mdpi");
		scaled.setTargetDensity(320);
		assertEquals(Insets.of(2, 6, 4, 2), scaled.getOpticalInsets());
		scaled.setTargetDensity(160);
		assertEquals(Insets.of(1, 3, 2, 1), scaled.getOpticalInsets());
		assertEquals(Insets.NONE, load("nine_mdpi").getOpticalInsets());
	}

	private static void assertOutline(Rect rect, float radius, float alpha, Drawable drawable) {
		Outline outline = new Outline();
		drawable.getOutline(outline);
		Rect actual = new Rect();
		assertTrue(outline.getRect(actual));
		assertEquals(rect, actual);
		assertEquals(radius, outline.getRadius(), 0.001f);
		assertEquals(alpha, outline.getAlpha(), 0.001f);
	}

	public void testOutlineComesFromTheImage() {
		Drawable drawable = load("nine_outline");
		drawable.setBounds(10, 20, 110, 80);
		assertOutline(new Rect(14, 24, 106, 76), 6.828f, 0.8f, drawable);
		drawable.setAlpha(128);
		assertOutline(new Rect(14, 24, 106, 76), 6.828f, 0.4016f, drawable);
		Drawable scaled = load("nine_outline_mdpi");
		scaled.setBounds(10, 20, 110, 80);
		assertOutline(new Rect(18, 28, 102, 72), 13.657f, 0.8f, scaled);
	}

	public void testDecodeStreamGivesThePadding() {
		Rect padding = new Rect(9, 9, 9, 9);
		Bitmap bitmap = BitmapFactory.decodeStream(resources.openRawResource(id("nine_nodpi")), padding, null);
		assertEquals(10, bitmap.getWidth());
		assertEquals(new Rect(2, 1, 3, 4), padding);
		ByteArrayOutputStream plain = new ByteArrayOutputStream();
		bitmap(3, 3).compress(Bitmap.CompressFormat.PNG, 100, plain);
		BitmapFactory.decodeStream(new ByteArrayInputStream(plain.toByteArray()), padding, null);
		assertEquals(new Rect(-1, -1, -1, -1), padding);
	}
}
