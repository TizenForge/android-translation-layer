package test.junit;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.drawable.ColorDrawable;
import android.text.Html;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.util.TypedValue;
import java.util.Arrays;
import java.util.Locale;

public class ResourcesTest extends ResourceTestCase {
	private static final int MISSING = 0x7f0fff00;

	private static int only(Spanned text, Class<?> type) {
		assertEquals(1, text.getSpans(0, text.length(), type).length);
		return text.getSpanStart(text.getSpans(0, text.length(), type)[0]);
	}

	private static void assertStyled(CharSequence text) {
		assertEquals("a bold it und red", text.toString());
		Spanned spanned = (Spanned)text;
		assertEquals(4, spanned.getSpans(0, text.length(), Object.class).length);
		StyleSpan[] styles = spanned.getSpans(0, text.length(), StyleSpan.class);
		assertEquals(2, styles.length);
		for (StyleSpan style : styles)
			assertEquals(style.getStyle() == 1 ? 2 : 7, spanned.getSpanStart(style));
		assertEquals(10, only(spanned, UnderlineSpan.class));
		assertEquals(14, only(spanned, ForegroundColorSpan.class));
		ForegroundColorSpan color = spanned.getSpans(0, text.length(), ForegroundColorSpan.class)[0];
		assertEquals(0xffff0000, color.getForegroundColor());
		assertEquals(17, spanned.getSpanEnd(color));
		assertEquals(Spanned.SPAN_EXCLUSIVE_EXCLUSIVE, spanned.getSpanFlags(color));
	}

	public void testTextKeepsTheStylesOfTheResource() {
		int styled = id("string", "styled");
		assertStyled(resources().getText(styled));
		TypedValue value = new TypedValue();
		resources().getValue(styled, value, true);
		assertStyled(value.string);
		TypedArray array = context().obtainStyledAttributes(id("style", "StyledText"), new int[] {android.R.attr.text});
		assertStyled(array.getText(0));
		array.recycle();
		assertEquals("a bold it und red", resources().getString(styled));
		assertFalse(resources().getText(id("string", "plain")) instanceof Spanned);
	}

	public void testTextArrayKeepsTheStyles() {
		CharSequence[] texts = resources().getTextArray(id("array", "texts"));
		assertEquals(2, texts.length);
		assertEquals("x y", texts[0].toString());
		assertEquals(2, only((Spanned)texts[0], StyleSpan.class));
		assertFalse(texts[1] instanceof Spanned);
		assertEquals("[x y, z]", Arrays.toString(resources().getStringArray(id("array", "texts"))));
	}

	public void testArraysResolveTheirItems() {
		assertEquals("[one, Hello]", Arrays.toString(resources().getStringArray(id("array", "strings"))));
		assertEquals("[3, -7]", Arrays.toString(resources().getIntArray(id("array", "integers"))));
		assertEquals("[5, 0, 0, -16711936, 0, -1, 32]", Arrays.toString(resources().getIntArray(id("array", "mixed"))));
	}

	public void testArrayGettersRefuseAnIdThatIsNoArray() {
		int[] ids = {id("string", "greeting"), MISSING};
		for (int id : ids) {
			for (int getter = 0; getter < 4; getter++) {
				try {
					if (getter == 0)
						resources().getStringArray(id);
					else if (getter == 1)
						resources().getIntArray(id);
					else if (getter == 2)
						resources().getTextArray(id);
					else
						resources().obtainTypedArray(id);
					fail(Integer.toHexString(id) + " getter " + getter);
				} catch (Resources.NotFoundException expected) {
				}
			}
		}
	}

	public void testTextOfIdZeroIsNotFound() {
		try {
			resources().getString(0);
			fail();
		} catch (Resources.NotFoundException expected) {
		}
		try {
			resources().getText(0);
			fail();
		} catch (Resources.NotFoundException expected) {
		}
		assertEquals("fallback", resources().getText(0, "fallback"));
	}

	public void testHighestVersionUpToThePlatformWins() {
		assertEquals("v31", resources().getString(id("string", "level")));
	}

	private String localized(String tag) {
		Configuration configuration = new Configuration();
		configuration.setLocale(Locale.forLanguageTag(tag));
		return context().createConfigurationContext(configuration).getString(id("string", "greeting"));
	}

	public void testLocaleSelectsTheNearestText() {
		assertEquals("Hello", localized("en-US"));
		assertEquals("Hallo", localized("de"));
		assertEquals("Servus", localized("de-AT"));
		assertEquals("Hallo", localized("de-CH"));
		assertEquals("Bonjour", localized("fr-FR"));
		assertEquals("Hello", localized("ja-JP"));
	}

	public void testOldLanguageCodesMatchTheNewOnes() {
		assertEquals("Shalom", localized("he"));
		assertEquals("Shalom", localized("he-IL"));
		assertEquals("Halo", localized("id"));
	}

	public void testKeyboardAndRoundScreenSelectTheirText() {
		Configuration keyboard = new Configuration();
		keyboard.keyboardHidden = Configuration.KEYBOARDHIDDEN_YES;
		assertEquals("hidden", context().createConfigurationContext(keyboard).getString(id("string", "keyboard")));
		Configuration round = new Configuration(resources().getConfiguration());
		round.screenLayout = round.screenLayout & ~Configuration.SCREENLAYOUT_ROUND_MASK | Configuration.SCREENLAYOUT_ROUND_YES;
		assertEquals("round", context().createConfigurationContext(round).getString(id("string", "screen")));
	}

	private String colorForDensity(String name, int density) {
		return Integer.toHexString(((ColorDrawable)resources().getDrawableForDensity(id("drawable", name), density, null)).getColor());
	}

	public void testDrawableForDensityDoesNotDependOnTheOrder() {
		assertEquals("ffff0000", colorForDensity("dens_a", 160));
		assertEquals("ff0000ff", colorForDensity("dens_a", 320));
		assertEquals("ff0000ff", colorForDensity("dens_b", 320));
		assertEquals("ffff0000", colorForDensity("dens_b", 160));
	}

	public void testColorReportsTheConfigurationsThatChangeIt() {
		int[] changes = {Configuration.UI_MODE_NIGHT_MASK, 0};
		String[] names = {"pressed", "single"};
		changes[0] = android.content.pm.ActivityInfo.CONFIG_UI_MODE;
		for (int i = 0; i < names.length; i++) {
			int color = id("color", names[i]);
			TypedValue value = new TypedValue();
			resources().getValue(color, value, true);
			assertEquals(changes[i], value.changingConfigurations);
			assertEquals(changes[i], resources().getColorStateList(color, null).getChangingConfigurations());
			assertEquals(changes[i], resources().getColorStateList(color, null).getChangingConfigurations());
		}
	}

	public void testDrawableOfANonDrawableIsNotFound() {
		int[] ids = {android.R.integer.config_shortAnimTime, android.R.string.ok};
		for (int id : ids) {
			try {
				resources().getDrawable(id, null);
				fail();
			} catch (Resources.NotFoundException expected) {
			}
		}
		try {
			context().getDrawable(android.R.string.ok);
			fail();
		} catch (Resources.NotFoundException expected) {
		}
	}

	public void testPluralNeedsNoLocaleInALaterConfiguration() {
		int plural = resources().getIdentifier("pinpuk_attempts", "plurals", "android");
		Configuration russian = new Configuration(resources().getConfiguration());
		russian.setLocale(new Locale("ru"));
		Resources resources = new Resources(context().getAssets(), resources().getDisplayMetrics(), russian);
		assertTrue(resources.getQuantityString(plural, 2, 2).length() > 0);
		resources.updateConfiguration(null, null);
		resources.updateConfiguration(new Configuration(), null);
		assertTrue(resources.getQuantityString(plural, 2, 2).length() > 0);
	}

	public void testHtmlImageWithoutGetterShowsThePlaceholder() {
		Spanned text = Html.fromHtml("a<img src=\"x\">b", Html.FROM_HTML_MODE_LEGACY);
		ImageSpan[] spans = text.getSpans(0, text.length(), ImageSpan.class);
		assertEquals(1, spans.length);
		float density = resources().getDisplayMetrics().density;
		assertEquals(20, Math.round(spans[0].getDrawable().getBounds().width() / density));
		assertEquals("ffaceadc", centerColor(spans[0].getDrawable()));
	}

	public void testImageSpanOfIdZeroHasNoDrawable() {
		assertNull(new ImageSpan(context(), 0).getDrawable());
	}
}
