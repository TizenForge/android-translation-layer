package test.junit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.view.ContextThemeWrapper;
import java.util.Locale;

public class ConfigurationContextTest extends ResourceTestCase {
	public static class TestActivity extends Activity {
	}

	private Activity activity;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		Intent intent = new Intent(context(), TestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		activity = getInstrumentation().startActivitySync(intent);
	}

	@Override
	protected void tearDown() throws Exception {
		activity.finish();
		getInstrumentation().waitForIdleSync();
		super.tearDown();
	}

	private static Configuration locale(Locale locale) {
		Configuration configuration = new Configuration();
		configuration.setLocale(locale);
		return configuration;
	}

	private Context german() {
		return activity.createConfigurationContext(locale(Locale.GERMAN));
	}

	private String greeting(Context context) {
		return context.getString(id("string", "greeting"));
	}

	private static String language(Context context) {
		return context.getResources().getConfiguration().getLocales().get(0).getLanguage();
	}

	private static int scaledRatio(Resources resources) {
		return Math.round(100 * resources.getDisplayMetrics().scaledDensity / resources.getDisplayMetrics().density);
	}

	private void assertActivityAndApplicationAreEnglish() {
		assertEquals("Hello", greeting(activity));
		assertEquals("en", language(activity));
		assertEquals("Hello", greeting(activity.getApplicationContext()));
		assertEquals("en", language(activity.getApplicationContext()));
	}

	public void testLocaleChangesOnlyTheNewContext() {
		Context german = german();
		assertEquals("Hallo", greeting(german));
		assertEquals("de", language(german));
		assertActivityAndApplicationAreEnglish();
		assertNotSame(activity.getResources(), german.getResources());
		assertNotSame(activity.getAssets(), german.getAssets());
		assertEquals("Hallo", greeting(german));
	}

	public void testEqualConfigurationsShareTheAssets() {
		Context first = german();
		Context second = german();
		assertNotSame(first.getResources(), second.getResources());
		assertSame(first.getAssets(), second.getAssets());
		assertEquals(first.getResources().getConfiguration(), second.getResources().getConfiguration());
		Context english = activity.createConfigurationContext(locale(Locale.ENGLISH));
		assertNotSame(first.getAssets(), english.getAssets());
		assertEquals("Hello", greeting(english));
		assertEquals("Hallo", greeting(first));
	}

	public void testConfigurationOfAContextReplacesTheOneOfItsParent() {
		Context context = german().createConfigurationContext(new Configuration());
		assertEquals("en", language(context));
	}

	public void testFontScaleChangesTheTextSize() {
		Configuration configuration = new Configuration();
		configuration.fontScale = 1.5f;
		Context large = activity.createConfigurationContext(configuration);
		int size = id("dimen", "text_size");
		assertEquals(1.5f, large.getResources().getConfiguration().fontScale);
		assertEquals(1f, activity.getResources().getConfiguration().fontScale);
		assertEquals(150, scaledRatio(large.getResources()));
		assertEquals(100, scaledRatio(activity.getResources()));
		assertEquals(1.5f, large.getResources().getDimension(size) / activity.getResources().getDimension(size), 0.01f);
		assertSame(large.getAssets(), activity.createConfigurationContext(configuration).getAssets());
		assertNotSame(large.getAssets(), activity.createConfigurationContext(new Configuration()).getAssets());
	}

	public void testDensityChangesTheMetricsAndTheQualifier() {
		Configuration configuration = new Configuration();
		configuration.densityDpi = 120;
		Context low = activity.createConfigurationContext(configuration);
		assertEquals(120, low.getResources().getConfiguration().densityDpi);
		assertEquals(120, low.getResources().getDisplayMetrics().densityDpi);
		assertEquals(0.75f, low.getResources().getDisplayMetrics().density);
		assertEquals(8, low.getResources().getDimensionPixelSize(id("dimen", "width")));
		assertEquals("ldpi", low.getString(id("string", "density")));
		assertEquals("default", activity.getString(id("string", "density")));
	}

	public void testLayoutDirectionFollowsTheLocale() {
		Context arabic = activity.createConfigurationContext(locale(new Locale("ar")));
		assertEquals(1, arabic.getResources().getConfiguration().getLayoutDirection());
	}

	public void testNullConfigurationIsRefused() {
		try {
			activity.createConfigurationContext(null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	public void testContextKeepsTheStorageOfItsParent() {
		Context context = activity.createDeviceProtectedStorageContext().createConfigurationContext(locale(Locale.GERMAN));
		assertTrue(context.isDeviceProtectedStorage());
		assertEquals("Hallo", greeting(context));
		assertFalse(german().isDeviceProtectedStorage());
	}

	public void testNewContextHasNoThemeOfTheActivity() {
		int attribute = id("attr", "testColor");
		int other = id("style", "OtherTheme");
		Context german = german();
		assertEquals("ff112233", color(activity.getTheme(), attribute));
		assertEquals("none", color(german.getTheme(), attribute));
		assertFalse("none".equals(color(german.getTheme(), android.R.attr.textAppearance)));
		Context themed = new ContextThemeWrapper(german, other);
		assertEquals("ff445566", color(themed.getTheme(), attribute));
		assertEquals("Hallo", greeting(themed));
		german.setTheme(other);
		assertEquals("ff445566", color(german.getTheme(), attribute));
		assertEquals("ff112233", color(activity.getTheme(), attribute));
	}

	public void testWrapperOverrideKeepsTheThemeOfItsParent() {
		ContextThemeWrapper wrapper = new ContextThemeWrapper(activity, 0);
		wrapper.applyOverrideConfiguration(locale(Locale.GERMAN));
		assertEquals("Hallo", greeting(wrapper));
		assertEquals("ff112233", color(wrapper.getTheme(), id("attr", "testColor")));
		assertSame(german().getAssets(), wrapper.getAssets());
		assertEquals("Hello", greeting(activity));
	}

	public void testContextsStayCorrectAfterACollection() {
		Context kept = german();
		String[] tags = {"it", "es", "nl", "pl", "sv", "da", "fi"};
		for (int round = 0; round < 3; round++) {
			for (String tag : tags)
				assertEquals("Hello", greeting(activity.createConfigurationContext(locale(new Locale(tag)))));
			Runtime.getRuntime().gc();
			System.runFinalization();
		}
		assertEquals("Hallo", greeting(kept));
		assertEquals("Hallo", greeting(german()));
		assertActivityAndApplicationAreEnglish();
	}

	public void testUpdateAlsoChangesContextsWithTheSameConfiguration() {
		Context first = activity.createConfigurationContext(locale(Locale.GERMANY));
		Context sibling = activity.createConfigurationContext(locale(Locale.GERMANY));
		int swatch = id("drawable", "swatch");
		assertEquals("ff00ff00", centerColor(sibling.getDrawable(swatch)));
		Configuration configuration = new Configuration(first.getResources().getConfiguration());
		configuration.setLocale(Locale.ENGLISH);
		configuration.fontScale = 2;
		first.getResources().updateConfiguration(configuration, first.getResources().getDisplayMetrics());
		Context[] contexts = {first, sibling};
		for (Context context : contexts) {
			assertEquals("Hello", greeting(context));
			assertEquals("en", language(context));
			assertEquals(2f, context.getResources().getConfiguration().fontScale);
			assertEquals(200, scaledRatio(context.getResources()));
			assertEquals("ff0000ff", Integer.toHexString(context.getColor(id("color", "tone"))));
			assertEquals("ff0000ff", centerColor(context.getDrawable(swatch)));
		}
		assertEquals("Hello", greeting(activity.createConfigurationContext(locale(Locale.GERMANY))));
		assertActivityAndApplicationAreEnglish();
	}

	public void testUpdateOfTheActivityDoesNotChangeTheApplication() {
		Resources resources = activity.getResources();
		Configuration saved = new Configuration(resources.getConfiguration());
		Configuration german = new Configuration(saved);
		german.setLocale(Locale.GERMAN);
		resources.updateConfiguration(german, resources.getDisplayMetrics());
		assertEquals("Hallo", greeting(activity));
		assertEquals("de", language(activity));
		assertEquals("Hello", greeting(activity.getApplicationContext()));
		assertEquals("Hello", greeting(activity.createConfigurationContext(new Configuration())));
		resources.updateConfiguration(saved, resources.getDisplayMetrics());
		assertActivityAndApplicationAreEnglish();
	}
}
