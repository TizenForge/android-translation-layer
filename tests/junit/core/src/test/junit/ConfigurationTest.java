package test.junit;

import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.LocaleList;

import junit.framework.TestCase;

public class ConfigurationTest extends TestCase {
	private static int compare(String a, String b) {
		Configuration first = new Configuration();
		first.setLocales(LocaleList.forLanguageTags(a));
		Configuration second = new Configuration();
		second.setLocales(LocaleList.forLanguageTags(b));
		int order = first.compareTo(second);
		assertEquals(order == 0, first.equals(second));
		assertEquals(order != 0, (first.diff(second) & ActivityInfo.CONFIG_LOCALE) != 0);
		return Integer.signum(order);
	}

	public void testLocaleListsDefineTheOrder() {
		assertEquals(0, compare("en-US", "en-US"));
		assertEquals(-1, compare("en-US", "en-US,de-DE"));
		assertEquals(1, compare("en-US,de-DE", "en-US"));
		assertEquals(-1, compare("en-US,de-DE", "en-US,fr-FR"));
		assertEquals(-1, compare("zh-Hans-CN", "zh-Hant-CN"));
		assertEquals(1, compare("sr-Latn-RS", "sr-Cyrl-RS"));
	}
}
