package test.junit;

import android.content.Context;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.icu.text.DateFormat;
import android.icu.util.GregorianCalendar;
import android.icu.util.TimeZone;
import android.os.LocaleList;
import android.test.AndroidTestCase;
import java.text.DateFormatSymbols;
import java.util.Locale;

public class LocaleTest extends AndroidTestCase {
	private LocaleList previousList;
	private Locale previous;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		previousList = LocaleList.getDefault();
		previous = Locale.getDefault();
	}

	@Override
	protected void tearDown() throws Exception {
		LocaleList.setDefault(previousList);
		Locale.setDefault(previous);
		super.tearDown();
	}

	private Context german() {
		Configuration configuration = new Configuration();
		configuration.setLocale(Locale.GERMANY);
		return getContext().createConfigurationContext(configuration);
	}

	private static native int configurationCode(AssetManager assets, boolean country);

	private static String code(int packed) {
		return packed == 0 ? "" : "" + (char)(packed >> 8) + (char)(packed & 0xff);
	}

	private static String headerDate(String tag) {
		GregorianCalendar calendar = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
		calendar.clear();
		calendar.set(2026, 11, 9, 12, 0);
		DateFormat format = DateFormat.getInstanceForSkeleton("EMMMd", Locale.forLanguageTag(tag));
		format.setTimeZone(TimeZone.getTimeZone("UTC"));
		return format.format(calendar.getTime());
	}

	public void testSystemLocaleReachesTheDefaultLists() {
		Configuration app = getContext().getApplicationContext().getResources().getConfiguration();
		assertEquals(Locale.getDefault(), app.getLocales().get(0));
		assertEquals(Locale.getDefault(), app.locale);
		assertEquals(Locale.getDefault(), LocaleList.getDefault().get(0));
		assertEquals(Locale.getDefault(), LocaleList.getAdjustedDefault().get(0));
		assertEquals(Locale.getDefault(Locale.Category.FORMAT), Locale.getDefault(Locale.Category.DISPLAY));
	}

	public void testDefaultListSetsTheDefaultLocale() {
		LocaleList.setDefault(LocaleList.forLanguageTags("de-DE,fr-FR"));
		assertEquals(Locale.GERMANY, Locale.getDefault());
		assertEquals(Locale.GERMANY, Locale.getDefault(Locale.Category.FORMAT));
		assertEquals("M\u00e4rz", new DateFormatSymbols().getMonths()[2]);
		assertEquals("1,5", String.format("%.1f", 1.5));
	}

	public void testConfigurationContextLoadsTheStringsOfItsLocale() {
		Context context = german();
		assertEquals("de-DE", context.getResources().getConfiguration().getLocales().toLanguageTags());
		int id = context.getResources().getIdentifier("greeting", "string", context.getPackageName());
		assertEquals("Hallo", context.getString(id));
		assertEquals("Hello", getContext().getString(id));
	}

	public void testNativeConfigurationHasTheLocaleOfTheAssets() {
		System.loadLibrary("confnative");
		AssetManager assets = german().getAssets();
		assertEquals("de", code(configurationCode(assets, false)));
		assertEquals("DE", code(configurationCode(assets, true)));
	}

	public void testDatePatternOfALocale() {
		assertEquals("Wed, Dec 9", headerDate("en-US"));
		assertEquals("mer. 9 d\u00e9c.", headerDate("fr-FR"));
		assertEquals("mer 9 dic", headerDate("it-IT"));
		assertEquals("st 9. 12.", headerDate("cs-CZ"));
		assertEquals("ons 9 dec.", headerDate("sv-SE"));
		assertEquals("\u0441\u0440, 9 \u0434\u0435\u043a.", headerDate("ru-RU"));
		assertEquals("\u015br., 9 gru", headerDate("pl-PL"));
		assertEquals("dc., 9 de des.", headerDate("ca-ES"));
	}
}
