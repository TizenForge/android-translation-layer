package test.junit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderNode;

public class RenderNodeTest extends GraphicsTestCase {
	private static Bitmap onBlue(final RenderNode child) throws Exception {
		return drawHardware(100, 100, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawColor(Color.BLUE);
				canvas.drawRenderNode(child);
			}
		});
	}

	private static RenderNode child(Drawing drawing) {
		RenderNode node = record(60, 60, drawing);
		node.setPosition(20, 20, 80, 80);
		return node;
	}

	private static RenderNode red() {
		return child(new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawColor(Color.RED);
			}
		});
	}

	private static RenderNode redWithHole() {
		return child(new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawColor(Color.RED);
				Paint clear = new Paint();
				clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
				canvas.drawRect(30, 0, 60, 60, clear);
			}
		});
	}

	private static RenderNode clearing() {
		RenderNode node = child(new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawColor(0, PorterDuff.Mode.CLEAR);
			}
		});
		node.setHasOverlappingRendering(false);
		return node;
	}

	public void testBlendModeStaysInTheLayer() throws Exception {
		RenderNode node = redWithHole();
		assertTrue(node.setUseCompositingLayer(true, null));
		assertFalse(node.setUseCompositingLayer(true, null));
		Bitmap layer = onBlue(node);
		assertPixel(Color.RED, layer, 30, 50);
		assertPixel(Color.BLUE, layer, 70, 50);
		assertPixel(Color.BLUE, layer, 90, 50);
		assertTrue(node.setUseCompositingLayer(false, null));
		Bitmap direct = onBlue(node);
		assertPixel(Color.RED, direct, 30, 50);
		assertPixel(0, direct, 70, 50);
	}

	public void testLayerPaintIsCopied() throws Exception {
		RenderNode node = redWithHole();
		Paint paint = new Paint();
		paint.setAlpha(128);
		paint.setColorFilter(new PorterDuffColorFilter(Color.GREEN, PorterDuff.Mode.SRC_IN));
		assertTrue(node.setUseCompositingLayer(true, paint));
		assertPixelNear(0xff00807f, onBlue(node), 30, 50);
		paint.reset();
		Bitmap after = onBlue(node);
		assertPixelNear(0xff00807f, after, 30, 50);
		assertPixel(Color.BLUE, after, 70, 50);
		assertTrue(node.setUseCompositingLayer(true, null));
		assertPixel(Color.RED, onBlue(node), 30, 50);
	}

	public void testAlphaAndLayerPaintAlphaMultiply() throws Exception {
		RenderNode node = child(new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawRect(0, 0, 40, 60, fill(Color.RED));
				canvas.drawRect(20, 0, 60, 60, fill(Color.RED));
			}
		});
		node.setAlpha(0.5f);
		assertFalse(node.hasOverlappingRendering());
		assertPixelNear(0xffbf0040, onBlue(node), 50, 50);
		node.setHasOverlappingRendering(true);
		assertPixelNear(0xff80007f, onBlue(node), 50, 50);
		node.setHasOverlappingRendering(false);
		node.setUseCompositingLayer(true, null);
		assertPixelNear(0xff80007f, onBlue(node), 50, 50);
		node.setUseCompositingLayer(true, fill(0x80000000));
		assertPixelNear(0xff4000bf, onBlue(node), 50, 50);
	}

	public void testLayerClipsToTheBounds() throws Exception {
		RenderNode node = child(new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawRect(-10, -10, 70, 70, fill(Color.RED));
			}
		});
		assertPixel(Color.BLUE, onBlue(node), 85, 50);
		node.setClipToBounds(false);
		assertPixel(Color.RED, onBlue(node), 85, 50);
		node.setUseCompositingLayer(true, null);
		Bitmap layer = onBlue(node);
		assertPixel(Color.BLUE, layer, 85, 50);
		assertPixel(Color.RED, layer, 75, 50);
	}

	public void testOutlineClips() throws Exception {
		RenderNode node = red();
		Outline outline = new Outline();
		outline.setRoundRect(0, 0, 60, 60, 25);
		node.setOutline(outline);
		assertPixel(Color.RED, onBlue(node), 22, 22);
		node.setClipToOutline(true);
		Bitmap round = onBlue(node);
		assertPixel(Color.BLUE, round, 22, 22);
		assertPixel(Color.RED, round, 50, 50);
	}

	public void testPathOutlineDoesNotClip() throws Exception {
		Path triangle = new Path();
		triangle.lineTo(60, 0);
		triangle.lineTo(0, 60);
		triangle.close();
		Outline outline = new Outline();
		outline.setConvexPath(triangle);
		outline.setAlpha(1);
		RenderNode node = red();
		node.setOutline(outline);
		node.setClipToOutline(true);
		assertPixel(Color.RED, onBlue(node), 75, 75);
	}

	public void testInvisibleNodeDoesNotClearTheParent() throws Exception {
		assertPixel(0, onBlue(clearing()), 50, 50);
		RenderNode node = clearing();
		node.setAlpha(0);
		assertPixel(Color.BLUE, onBlue(node), 50, 50);
		node = clearing();
		node.setScaleX(0);
		assertPixel(Color.BLUE, onBlue(node), 50, 50);
		node = clearing();
		node.setClipToBounds(false);
		Outline outline = new Outline();
		outline.setEmpty();
		node.setOutline(outline);
		node.setClipToOutline(true);
		assertPixel(Color.BLUE, onBlue(node), 50, 50);
	}

	public void testTransformOrder() throws Exception {
		RenderNode node = red();
		node.setTranslationX(10);
		node.setScaleX(0.5f);
		node.setPivotX(0);
		node.setPivotY(0);
		assertEquals("30,20,59,79", ink(onTransparent(node)));
		node.setRotationZ(90);
		node.setScaleX(1);
		node.setPivotX(30);
		node.setPivotY(30);
		assertEquals("30,20,89,79", ink(onTransparent(node)));
	}

	private static Bitmap onTransparent(final RenderNode node) throws Exception {
		return drawHardware(100, 100, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.drawRenderNode(node);
			}
		});
	}

	public void testHardwareCanvasDrawsLikeABitmapCanvas() throws Exception {
		Drawing drawing = new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				Bitmap texture = bitmap(10, 10);
				texture.eraseColor(Color.GREEN);
				canvas.drawColor(Color.WHITE);
				canvas.save();
				canvas.clipOutRect(0, 0, 10, 10);
				canvas.drawRect(0, 0, 20, 20, fill(Color.RED));
				canvas.restore();
				canvas.drawBitmap(texture, null, new Rect(20, 0, 40, 20), null);
				canvas.drawBitmapMesh(texture, 1, 1, new float[] {60, 0, 40, 0, 60, 20, 40, 20}, 0, null, 0, null);
				canvas.drawDoubleRoundRect(new RectF(0, 30, 40, 70), 0, 0, new RectF(10, 40, 30, 60), 0, 0, fill(Color.BLUE));
				canvas.saveLayerAlpha(50, 30, 90, 70, 128);
				canvas.drawRect(50, 30, 90, 70, fill(Color.BLACK));
				canvas.drawRect(60, 40, 80, 60, fill(Color.BLACK));
				canvas.restore();
				canvas.drawLine(0, 85, 100, 85, stroke(Color.RED, 4));
			}
		};
		Bitmap software = draw(100, 100, drawing);
		Bitmap hardware = drawHardware(100, 100, drawing);
		int[][] points = {{5, 5}, {15, 15}, {30, 10}, {50, 10}, {5, 50}, {20, 50}, {55, 35}, {70, 50}, {95, 50}, {50, 85}, {50, 95}};
		for (int[] point : points)
			assertPixelNear(software.getPixel(point[0], point[1]), hardware, point[0], point[1]);
	}

	public void testMatrixAfterZeroScaleInAHardwareCanvas() throws Exception {
		Bitmap bitmap = drawHardware(60, 40, new Drawing() {
			@Override
			public void draw(Canvas canvas) {
				canvas.scale(0, 0);
				Matrix matrix = new Matrix();
				matrix.setTranslate(10, 5);
				canvas.setMatrix(matrix);
				canvas.drawRect(0, 0, 20, 20, fill(Color.RED));
			}
		});
		assertEquals("10,5,29,24", ink(bitmap));
	}
}
