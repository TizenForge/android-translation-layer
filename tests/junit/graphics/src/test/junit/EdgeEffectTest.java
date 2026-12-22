package test.junit;

import android.graphics.Canvas;
import android.graphics.RenderNode;
import android.widget.EdgeEffect;

public class EdgeEffectTest extends GraphicsTestCase {
	public void testPullRunsUntilFinish() {
		EdgeEffect effect = new EdgeEffect(getInstrumentation().getTargetContext());
		effect.setSize(100, 100);
		assertTrue(effect.isFinished());
		effect.onPull(0.5f);
		assertFalse(effect.isFinished());
		RenderNode node = new RenderNode("edge");
		node.setPosition(0, 0, 100, 100);
		assertTrue(effect.draw(node.beginRecording()));
		node.endRecording();
		effect.finish();
		assertTrue(effect.isFinished());
	}

	public void testSoftwareCanvasEndsTheStretch() {
		EdgeEffect effect = new EdgeEffect(getInstrumentation().getTargetContext());
		effect.setSize(100, 100);
		effect.onPull(0.5f);
		assertFalse(effect.draw(new Canvas(bitmap(100, 100))));
		assertTrue(effect.isFinished());
	}
}
