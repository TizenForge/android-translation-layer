package test.junit;

import android.app.NotificationManager;
import android.app.UiModeManager;
import android.content.ContentResolver;
import android.content.Context;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.UserManager;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.test.InstrumentationTestCase;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.view.accessibility.CaptioningManager;

public class SystemServicesTest extends InstrumentationTestCase {
	private Context context;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
	}

	public void testNightModeIsAKnownMode() {
		int mode = ((UiModeManager)context.getSystemService(Context.UI_MODE_SERVICE)).getNightMode();
		assertTrue("mode " + mode, mode >= UiModeManager.MODE_NIGHT_AUTO && mode <= UiModeManager.MODE_NIGHT_CUSTOM);
	}

	public void testNotificationsAreNotFiltered() {
		NotificationManager manager = (NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
		assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.getCurrentInterruptionFilter());
	}

	public void testAppHasNoRestrictions() {
		UserManager manager = (UserManager)context.getSystemService(Context.USER_SERVICE);
		assertTrue(manager.getApplicationRestrictions(context.getPackageName()).isEmpty());
	}

	public void testUnknownSettingIsNull() {
		ContentResolver resolver = context.getContentResolver();
		assertNull(Settings.Secure.getString(resolver, "junit_no_such_key"));
		assertNull(Settings.Global.getString(resolver, "junit_no_such_key"));
		assertNull(Settings.System.getString(resolver, "junit_no_such_key"));
	}

	public void testDefaultCaptionStyle() {
		CaptioningManager.CaptionStyle style = ((CaptioningManager)context.getSystemService(Context.CAPTIONING_SERVICE)).getUserStyle();
		assertEquals(0xffffffff, style.foregroundColor);
		assertEquals(0xff000000, style.backgroundColor);
		assertEquals(CaptioningManager.CaptionStyle.EDGE_TYPE_NONE, style.edgeType);
		assertEquals(0xff000000, style.edgeColor);
		assertEquals(0x000000ff, style.windowColor);
		assertTrue(style.hasForegroundColor());
		assertNull(style.getTypeface());
	}

	public void testDisplayHasTheDensityOfTheResources() {
		DisplayMetrics expected = context.getResources().getDisplayMetrics();
		Display display = ((WindowManager)context.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
		DisplayMetrics metrics = new DisplayMetrics();
		metrics.setToDefaults();
		metrics.density = metrics.scaledDensity = metrics.xdpi = metrics.ydpi = 0;
		display.getMetrics(metrics);
		assertEquals(expected.densityDpi, metrics.densityDpi);
		assertEquals(expected.density, metrics.density);
		assertEquals(expected.scaledDensity, metrics.scaledDensity);
		assertTrue(metrics.xdpi > 0 && metrics.ydpi > 0);
		DisplayMetrics real = new DisplayMetrics();
		display.getRealMetrics(real);
		assertEquals(expected.densityDpi, real.densityDpi);
		assertTrue(real.xdpi > 0);
	}

	public void testUnknownRingtoneTypeIsIgnored() {
		RingtoneManager.setActualDefaultRingtoneUri(context, 0, null);
	}

	public void testDocumentOfAnUnknownProviderCannotBeRemoved() throws Exception {
		Uri document = DocumentsContract.buildDocumentUri("test.junit.nodocs", "a");
		try {
			DocumentsContract.removeDocument(context.getContentResolver(), document, document);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
