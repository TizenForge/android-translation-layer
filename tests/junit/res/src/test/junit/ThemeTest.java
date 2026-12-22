package test.junit;

import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import java.util.Locale;

public class ThemeTest extends ResourceTestCase {
	private static final int ACCENT = android.R.attr.colorAccent;

	private TypedValue resolve(String attribute, boolean resolveReferences) {
		TypedValue value = new TypedValue();
		value.resourceId = 0x12345;
		value.density = 777;
		value.changingConfigurations = 999;
		assertTrue(theme("References").resolveAttribute(id("attr", attribute), value, resolveReferences));
		return value;
	}

	private static void assertValue(TypedValue value, int type, int resource, int changes) {
		assertEquals(type, value.type);
		assertEquals(resource, value.resourceId);
		assertEquals(changes, value.changingConfigurations);
	}

	public void testAttributeGivesTheReference() {
		String[] attributes = {"testColor", "testDrawable", "testString"};
		int[] targets = {id("color", "green"), id("drawable", "plain"), id("string", "greeting")};
		for (int i = 0; i < targets.length; i++) {
			TypedValue value = resolve(attributes[i], false);
			assertValue(value, TypedValue.TYPE_REFERENCE, 0, 0);
			assertEquals(targets[i], value.data);
			assertEquals(0, value.density);
		}
	}

	public void testAttributeGivesTheResolvedValue() {
		TypedValue color = resolve("testColor", true);
		assertValue(color, TypedValue.TYPE_INT_COLOR_ARGB8, id("color", "green"), 0);
		assertEquals(0xff00ff00, color.data);
		TypedValue drawable = resolve("testDrawable", true);
		assertValue(drawable, TypedValue.TYPE_STRING, id("drawable", "plain"), 0);
		assertEquals("res/drawable/plain.xml", drawable.string.toString());
		TypedValue text = resolve("testString", true);
		assertValue(text, TypedValue.TYPE_STRING, id("string", "greeting"), android.content.pm.ActivityInfo.CONFIG_LOCALE);
		TypedValue dimension = resolve("testDimension", true);
		assertValue(dimension, TypedValue.TYPE_DIMENSION, 0, 0);
		assertEquals(0x701, dimension.data);
	}

	private String colorAfterApplyTheme(String name, Resources.Theme theme) {
		Drawable drawable = resources().getDrawable(id("drawable", name), null);
		assertTrue(name, drawable.canApplyTheme());
		drawable.applyTheme(theme);
		assertFalse(name, drawable.canApplyTheme());
		return centerColor(drawable);
	}

	public void testDrawableLoadedWithoutThemeTakesALaterTheme() {
		Resources.Theme theme = theme("TestTheme");
		String[] names = {"shape_attr", "selector_attr", "inset_attr", "layer_attr", "bitmap_attr"};
		String[] colors = {"ff112233", "ff112233", "ff778899", "ff112233", "ff112233"};
		for (int i = 0; i < names.length; i++) {
			assertEquals(names[i], colors[i], colorAfterApplyTheme(names[i], theme));
			assertEquals(names[i], colors[i], centerColor(resources().getDrawable(id("drawable", names[i]), theme)));
		}
		colorAfterApplyTheme("ripple_attr", theme);
	}

	public void testSelectorItemCannotNameADrawableAttribute() {
		int selector = id("drawable", "selector_attr_drawable");
		Resources.Theme[] themes = {null, theme("TestTheme")};
		for (Resources.Theme theme : themes) {
			try {
				resources().getDrawable(selector, theme);
				fail();
			} catch (Resources.NotFoundException expected) {
			}
		}
	}

	public void testColorListWithoutThemeUsesTheErrorColor() {
		int color = id("color", "csl_attr");
		ColorStateList unthemed = resources().getColorStateList(color, null);
		assertEquals("ffff00ff", Integer.toHexString(unthemed.getDefaultColor()));
		ColorStateList themed = resources().getColorStateList(color, theme("TestTheme"));
		assertEquals("ff112233", Integer.toHexString(themed.getDefaultColor()));
	}

	public void testColorOfTheContextUsesItsTheme() {
		ContextThemeWrapper context = new ContextThemeWrapper(getInstrumentation().getTargetContext(), android.R.style.Theme_Material);
		int highlight = resources().getIdentifier("highlighted_text_material", "color", "android");
		String accent = color(context.getTheme(), ACCENT).substring(2);
		assertEquals(accent, Integer.toHexString(context.getColor(highlight)).substring(2));
		assertEquals(accent, Integer.toHexString(context.getColorStateList(highlight).getDefaultColor()).substring(2));
	}

	public void testSameThemeAgainKeepsTheAppliedStyle() {
		int background = android.R.attr.colorBackground;
		ContextThemeWrapper context = new ContextThemeWrapper(getInstrumentation().getTargetContext(), android.R.style.Theme_Material);
		String dark = color(context.getTheme(), background);
		context.getTheme().applyStyle(android.R.style.Theme_Material_Light, true);
		String light = color(context.getTheme(), background);
		assertFalse(dark.equals(light));
		context.setTheme(android.R.style.Theme_Material);
		assertEquals(light, color(context.getTheme(), background));
	}

	public void testCachedDrawableKeepsTheColorOfItsTheme() {
		int popup = resources().getIdentifier("popup_background_material", "drawable", "android");
		int attribute = resources().getIdentifier("colorPopupBackground", "attr", "android");
		Resources.Theme dark = resources().newTheme();
		dark.applyStyle(android.R.style.Theme_Material, true);
		Resources.Theme light = resources().newTheme();
		light.applyStyle(android.R.style.Theme_Material_Light, true);
		Resources.Theme copy = resources().newTheme();
		copy.setTo(light);
		Resources.Theme[] themes = {dark, light, copy};
		for (Resources.Theme theme : themes)
			assertEquals(color(theme, attribute), centerColor(resources().getDrawable(popup, theme)));
		assertFalse(color(dark, attribute).equals(color(light, attribute)));
	}

	public void testCachedDrawableSurvivesALocaleChange() {
		Configuration saved = new Configuration(resources().getConfiguration());
		int shape = id("drawable", "swatch");
		int plain = id("drawable", "plain");
		assertEquals("ff0000ff", centerColor(resources().getDrawable(shape, null)));
		assertEquals("ff778899", centerColor(resources().getDrawable(plain, null)));
		Configuration german = new Configuration(saved);
		german.setLocale(Locale.GERMAN);
		try {
			resources().updateConfiguration(german, resources().getDisplayMetrics());
			assertEquals("ff00ff00", centerColor(resources().getDrawable(shape, null)));
			assertEquals("ff778899", centerColor(resources().getDrawable(plain, null)));
		} finally {
			resources().updateConfiguration(saved, resources().getDisplayMetrics());
		}
	}

	public void testThemesStayCorrectWhileManyOthersAreCollected() {
		int accent = id("style", "Accent");
		Resources.Theme kept = resources().newTheme();
		kept.applyStyle(android.R.style.Theme_Material, true);
		String material = color(kept, ACCENT);
		kept.applyStyle(accent, true);
		TypedArray held = theme("Accent").obtainStyledAttributes(new int[] {ACCENT});
		for (int i = 0; i < 5000; i++) {
			Resources.Theme theme = resources().newTheme();
			theme.applyStyle(android.R.style.Theme_Material, true);
			if (i % 2 == 0)
				theme.applyStyle(accent, true);
			assertEquals(i % 2 == 0 ? "ff123456" : material, color(theme, ACCENT));
			if (i % 1000 == 999) {
				Runtime.getRuntime().gc();
				System.runFinalization();
			}
		}
		assertEquals("ff123456", color(kept, ACCENT));
		assertEquals(0xff123456, held.getColor(0, 0));
		assertSame(resources(), held.getResources());
		assertEquals("ff123456", color(new ContextThemeWrapper(context(), accent).getTheme(), ACCENT));
	}
}
