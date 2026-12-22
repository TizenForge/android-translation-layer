package test.junit;

import android.service.dreams.DreamService;
import junit.framework.TestCase;

public class DreamServiceTest extends TestCase {
	public void testConstants() {
		assertEquals("android.service.dreams.DreamService", DreamService.SERVICE_INTERFACE);
		assertEquals("android.service.dream", DreamService.DREAM_META_DATA);
	}

	public void testDefaults() {
		DreamService dream = new DreamService();
		assertFalse(dream.isInteractive());
		assertFalse(dream.isFullscreen());
		assertTrue(dream.isScreenBright());
	}

	public void testSetters() {
		DreamService dream = new DreamService();
		dream.setInteractive(true);
		dream.setFullscreen(true);
		dream.setScreenBright(false);
		assertTrue(dream.isInteractive());
		assertTrue(dream.isFullscreen());
		assertFalse(dream.isScreenBright());
	}

	public void testNoWindowBeforeAttach() {
		DreamService dream = new DreamService();
		assertNull(dream.getWindow());
		assertNull(dream.getWindowManager());
		try {
			dream.setContentView(0);
			fail("setContentView gave no exception");
		} catch (NullPointerException expected) {
		}
	}
}
