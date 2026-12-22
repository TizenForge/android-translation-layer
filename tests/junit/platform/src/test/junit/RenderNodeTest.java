package test.junit;

import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.RenderNode;
import android.test.AndroidTestCase;

public class RenderNodeTest extends AndroidTestCase {
	private final RenderNode node = new RenderNode("node");

	private static void assertMatrix(RenderNode node, float... expected) {
		Matrix matrix = new Matrix();
		node.getMatrix(matrix);
		float[] values = new float[9];
		matrix.getValues(values);
		for (int i = 0; i < 9; i++)
			assertEquals("value " + i, expected[i], values[i], i == 6 || i == 7 ? 1e-6f : 1e-3f);
	}

	private static Outline rect(int right, int bottom) {
		Outline outline = new Outline();
		outline.setRect(0, 0, right, bottom);
		outline.setAlpha(1);
		return outline;
	}

	public void testSettersTellIfTheValueChanged() {
		assertTrue(node.setPosition(30, 40, 70, 80));
		assertFalse(node.setPosition(30, 40, 70, 80));
		assertTrue(node.offsetLeftAndRight(10));
		assertFalse(node.offsetLeftAndRight(0));
		assertTrue(node.setTranslationX(5));
		assertFalse(node.setTranslationX(5));
		assertTrue(node.setPivotX(20));
		assertFalse(node.setPivotX(20));
		assertTrue(node.setElevation(16));
		assertFalse(node.setElevation(16));
		assertTrue(node.setCameraDistance(12));
		assertFalse(node.setCameraDistance(12));
		assertTrue(node.setSpotShadowColor(Color.BLUE));
		assertFalse(node.setSpotShadowColor(Color.BLUE));
		assertTrue(node.setAmbientShadowColor(Color.BLUE));
		assertTrue(node.setAlpha(0.5f));
		assertTrue(node.setRotationY(60));
		assertTrue(node.setHasOverlappingRendering(true));
		assertTrue(node.setClipToBounds(false));
	}

	public void testNewNodeHasDefaults() {
		assertEquals(Color.BLACK, node.getAmbientShadowColor());
		assertEquals(Color.BLACK, node.getSpotShadowColor());
		assertEquals(8f, node.getCameraDistance());
		assertFalse(node.hasOverlappingRendering());
	}

	public void testSetOutlineAlwaysChanges() {
		Outline outline = rect(20, 40);
		assertTrue(node.setOutline(outline));
		assertTrue(node.setOutline(outline));
		assertTrue(node.setOutline(rect(20, 40)));
		assertTrue(node.setOutline(null));
	}

	public void testPositionIsNotInTheMatrix() {
		node.setPosition(30, 40, 70, 80);
		assertEquals(0f, node.getTranslationX());
		assertMatrix(node, 1, 0, 0, 0, 1, 0, 0, 0, 1);
		node.setTranslationX(5);
		node.offsetLeftAndRight(10);
		assertMatrix(node, 1, 0, 5, 0, 1, 0, 0, 0, 1);
	}

	public void testRotationTurnsAroundTheCenter() {
		node.setPosition(0, 0, 40, 20);
		node.setRotationZ(90);
		assertEquals(20f, node.getPivotX());
		assertEquals(10f, node.getPivotY());
		assertMatrix(node, 0, -1, 30, 1, 0, -10, 0, 0, 1);
	}

	public void testRotationInSpaceUsesTheCamera() {
		node.setPosition(0, 0, 40, 40);
		node.setRotationY(60);
		assertMatrix(node, 0.5301f, 0, 9.3986f, 0.0301f, 1, -0.6014f, 0.0015035f, 0, 0.9699f);
		node.setRotationX(30);
		node.setRotationZ(10);
		assertMatrix(node, 0.5150f, -0.1084f, 11.8682f, 0.5994f, 0.7561f, -7.1101f, 0.0011316f, -0.0010810f, 0.9990f);
		node.setCameraDistance(2);
		assertMatrix(node, 0.5829f, -0.1733f, 11.8075f, 0.6673f, 0.6912f, -7.1708f, 0.0045263f, -0.0043239f, 0.9960f);
	}
}
