package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.HardwareRenderer;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.test.AndroidTestCase;

public class RenderNodeDrawingTest extends AndroidTestCase {
	private static final int WIDTH = 160;
	private static final int HEIGHT = 200;

	private final RenderNode node = red(40, 40, 120, 120);

	private HardwareRenderer renderer;
	private ImageReader reader;

	@Override
	protected void setUp() {
		reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 2,
			HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
		renderer = new HardwareRenderer();
		renderer.setSurface(reader.getSurface());
		float density = getContext().getResources().getDisplayMetrics().density;
		renderer.setLightSourceGeometry(WIDTH / 2, 0, 600 * density, 800 * density);
		renderer.setLightSourceAlpha(0.039f, 0.19f);
	}

	@Override
	protected void tearDown() {
		renderer.destroy();
		reader.close();
	}

	private static RenderNode red(int left, int top, int right, int bottom) {
		RenderNode node = new RenderNode("red");
		node.setPosition(left, top, right, bottom);
		node.beginRecording(right - left, bottom - top).drawColor(Color.RED);
		node.endRecording();
		return node;
	}

	private Bitmap render(RenderNode child, boolean z) throws Exception {
		RenderNode root = new RenderNode("root");
		root.setPosition(0, 0, WIDTH, HEIGHT);
		Canvas canvas = root.beginRecording(WIDTH, HEIGHT);
		canvas.drawColor(Color.WHITE);
		if (z)
			canvas.enableZ();
		canvas.drawRenderNode(child);
		if (z)
			canvas.disableZ();
		root.endRecording();
		renderer.setContentRoot(root);
		renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
		final Image[] image = {null};
		Wait.until("a frame", new Wait() {
			@Override
			boolean done() {
				image[0] = reader.acquireLatestImage();
				return image[0] != null;
			}
		});
		HardwareBuffer buffer = image[0].getHardwareBuffer();
		Bitmap pixels = Bitmap.wrapHardwareBuffer(buffer, null).copy(Bitmap.Config.ARGB_8888, false);
		buffer.close();
		image[0].close();
		return pixels;
	}

	private static void assertPixel(int color, Bitmap pixels, int x, int y) {
		assertEquals(x + "," + y, Integer.toHexString(color), Integer.toHexString(pixels.getPixel(x, y)));
	}

	private static boolean isBlue(int color) {
		return Color.blue(color) > Color.red(color) + 2;
	}

	private static Outline rect(int size) {
		Outline outline = new Outline();
		outline.setRect(0, 0, size, size);
		outline.setAlpha(1);
		return outline;
	}

	public void testPositionAndTranslationMoveTheContent() throws Exception {
		node.setTranslationX(5);
		Bitmap moved = render(node, false);
		assertPixel(Color.WHITE, moved, 43, 80);
		assertPixel(Color.RED, moved, 47, 80);
		assertPixel(Color.RED, moved, 123, 80);
		assertPixel(Color.WHITE, moved, 127, 80);
		node.offsetLeftAndRight(10);
		moved = render(node, false);
		assertPixel(Color.WHITE, moved, 53, 80);
		assertPixel(Color.RED, moved, 57, 80);
		assertPixel(Color.RED, moved, 133, 80);
		assertPixel(Color.WHITE, moved, 137, 80);
	}

	public void testRotationInSpaceMakesTheContentNarrow() throws Exception {
		node.setRotationY(60);
		Bitmap turned = render(node, false);
		assertPixel(Color.WHITE, turned, 45, 80);
		assertPixel(Color.RED, turned, 80, 80);
		assertPixel(Color.WHITE, turned, 115, 80);
	}

	public void testNodeKeepsACopyOfTheOutline() throws Exception {
		Outline outline = rect(40);
		node.setClipToOutline(true);
		node.setOutline(outline);
		assertPixel(Color.WHITE, render(node, false), 100, 100);
		outline.setRect(0, 0, 80, 80);
		assertPixel(Color.WHITE, render(node, false), 100, 100);
		node.setOutline(outline);
		assertPixel(Color.RED, render(node, false), 100, 100);
	}

	public void testElevationMakesAGrayShadow() throws Exception {
		node.setElevation(16);
		node.setOutline(rect(80));
		Bitmap pixels = render(node, true);
		assertPixel(Color.RED, pixels, 80, 80);
		assertPixel(Color.WHITE, pixels, 80, 190);
		assertPixel(Color.WHITE, pixels, 3, 3);
		for (int color : new int[] {pixels.getPixel(80, 123), pixels.getPixel(123, 80)}) {
			assertTrue(color != Color.WHITE);
			assertFalse(isBlue(color));
		}
	}

	public void testShadowHasItsColor() throws Exception {
		node.setElevation(16);
		node.setOutline(rect(80));
		node.setSpotShadowColor(Color.BLUE);
		node.setAmbientShadowColor(Color.BLUE);
		Bitmap pixels = render(node, true);
		assertPixel(Color.RED, pixels, 80, 80);
		assertTrue(isBlue(pixels.getPixel(80, 123)));
		assertTrue(isBlue(pixels.getPixel(123, 80)));
	}

	public void testShadowNeedsZAndElevationAndOutline() throws Exception {
		node.setElevation(16);
		node.setOutline(rect(80));
		assertPixel(Color.WHITE, render(node, false), 80, 123);
		node.setElevation(-16);
		assertPixel(Color.WHITE, render(node, true), 80, 123);
		node.setElevation(16);
		node.setOutline(null);
		assertPixel(Color.WHITE, render(node, true), 80, 123);
	}

	public void testAlphaOfOverlappingContent() throws Exception {
		RenderNode two = new RenderNode("two");
		two.setPosition(40, 40, 120, 120);
		Canvas canvas = two.beginRecording(80, 80);
		Paint red = new Paint();
		red.setColor(Color.RED);
		canvas.drawRect(0, 0, 60, 80, red);
		canvas.drawRect(20, 0, 80, 80, red);
		two.endRecording();
		two.setAlpha(0.5f);
		two.setHasOverlappingRendering(false);
		Bitmap pixels = render(two, false);
		assertEquals(127f, Color.green(pixels.getPixel(45, 80)), 2f);
		assertEquals(64f, Color.green(pixels.getPixel(80, 80)), 2f);
		two.setHasOverlappingRendering(true);
		pixels = render(two, false);
		assertEquals(127f, Color.green(pixels.getPixel(45, 80)), 2f);
		assertEquals(127f, Color.green(pixels.getPixel(80, 80)), 2f);
		two.setAlpha(0);
		assertPixel(Color.WHITE, render(two, false), 80, 80);
	}
}
