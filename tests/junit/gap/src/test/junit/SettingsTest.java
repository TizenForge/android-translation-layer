package test.junit;

import android.provider.Settings;
import android.test.InstrumentationTestCase;

public class SettingsTest extends InstrumentationTestCase {
	public void testAppCannotWriteSystemSettings() {
		assertFalse(Settings.System.canWrite(getInstrumentation().getTargetContext()));
	}
}
