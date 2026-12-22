package test.junit;

import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.os.Build;
import android.test.AndroidTestCase;

public class NativeConfigurationTest extends AndroidTestCase {
	static {
		System.loadLibrary("confnative");
	}

	private static final int DENSITY = 0;
	private static final int SDK = 1;
	private static final int ORIENTATION = 2;
	private static final int UI_TYPE = 3;
	private static final int UI_NIGHT = 4;
	private static final int TOUCHSCREEN = 5;
	private static final int KEYBOARD = 6;
	private static final int NAVIGATION = 7;
	private static final int KEYS_HIDDEN = 8;
	private static final int NAV_HIDDEN = 9;
	private static final int SCREEN_SIZE = 10;
	private static final int SCREEN_LONG = 11;
	private static final int WIDTH = 12;
	private static final int HEIGHT = 13;
	private static final int SMALLEST_WIDTH = 14;
	private static final int LAYOUT_DIRECTION = 15;
	private static final int MCC = 16;
	private static final int MNC = 17;
	private static final int FIELD_COUNT = 18;

	private static native long create();
	private static native void delete(long config);
	private static native void load(long config, AssetManager assets);
	private static native int get(long config, int field);
	private static native void set(long config, int field, int value);
	private static native int screenRound(long config);
	private static native int code(long config, boolean country);
	private static native void setCode(long config, boolean country, int code);
	private static native void copy(long to, long from);
	private static native int diff(long a, long b);
	private static native int match(long base, long wanted);
	private static native int isBetter(long a, long b, long wanted);

	private long config;
	private long other;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		config = create();
		other = create();
	}

	@Override
	protected void tearDown() throws Exception {
		delete(config);
		delete(other);
		super.tearDown();
	}

	private static int pack(String text) {
		int code = 0;
		for (int i = 0; i < text.length(); i++)
			code = code << 8 | text.charAt(i);
		return code;
	}

	private void setAll() {
		setCode(config, false, pack("fr"));
		setCode(config, true, pack("CA"));
		int[][] values = {{MCC, 310}, {MNC, 260}, {ORIENTATION, 2}, {TOUCHSCREEN, 3}, {DENSITY, 240}, {KEYBOARD, 2}, {NAVIGATION, 2}, {KEYS_HIDDEN, 2},
			{NAV_HIDDEN, 1}, {SDK, 29}, {SCREEN_SIZE, 4}, {SCREEN_LONG, 2}, {UI_TYPE, 4}, {UI_NIGHT, 2}, {WIDTH, 960}, {HEIGHT, 540}, {SMALLEST_WIDTH, 540},
			{LAYOUT_DIRECTION, 2}};
		for (int[] value : values)
			set(config, value[0], value[1]);
		for (int[] value : values)
			assertEquals("field " + value[0], value[1], get(config, value[0]));
	}

	public void testAssetManagerGivesTheJavaConfiguration() {
		Configuration java = getContext().getResources().getConfiguration();
		load(config, getContext().getAssets());
		assertEquals(pack(java.locale.getLanguage()), code(config, false));
		assertEquals(pack(java.locale.getCountry()), code(config, true));
		assertEquals(java.densityDpi, get(config, DENSITY));
		assertEquals(Build.VERSION.SDK_INT, get(config, SDK));
		assertEquals(java.orientation, get(config, ORIENTATION));
		assertEquals(java.uiMode & Configuration.UI_MODE_TYPE_MASK, get(config, UI_TYPE));
		assertEquals((java.uiMode & Configuration.UI_MODE_NIGHT_MASK) >> 4, get(config, UI_NIGHT));
		assertEquals(java.touchscreen, get(config, TOUCHSCREEN));
		assertEquals(java.keyboard, get(config, KEYBOARD));
		assertEquals(java.navigation, get(config, NAVIGATION));
		boolean softKeys = java.keyboardHidden == Configuration.KEYBOARDHIDDEN_NO && java.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_YES;
		assertEquals(softKeys ? 3 : java.keyboardHidden, get(config, KEYS_HIDDEN));
		assertEquals(0, get(config, NAV_HIDDEN));
		assertEquals(java.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK, get(config, SCREEN_SIZE));
		assertEquals((java.screenLayout & Configuration.SCREENLAYOUT_LONG_MASK) >> 4, get(config, SCREEN_LONG));
		assertEquals((java.screenLayout & Configuration.SCREENLAYOUT_ROUND_MASK) >> 8, screenRound(config));
		assertEquals((java.screenLayout & Configuration.SCREENLAYOUT_LAYOUTDIR_MASK) >> 6, get(config, LAYOUT_DIRECTION));
		assertEquals(java.screenWidthDp, get(config, WIDTH));
		assertEquals(java.screenHeightDp, get(config, HEIGHT));
		assertEquals(java.smallestScreenWidthDp, get(config, SMALLEST_WIDTH));
		assertEquals(java.mcc, get(config, MCC));
		assertEquals(java.mnc, get(config, MNC));
		assertEquals(java.colorMode != 0, (diff(config, other) & 0x10000) != 0);
	}

	public void testNewConfigurationIsEmpty() {
		for (int field = 0; field < FIELD_COUNT; field++)
			assertEquals("field " + field, 0, get(config, field));
		assertEquals(0, code(config, false));
		assertEquals(0, code(config, true));
		assertEquals(0, screenRound(config));
	}

	public void testSettersKeepTheOtherFields() {
		setAll();
		assertEquals(pack("fr"), code(config, false));
		assertEquals(pack("CA"), code(config, true));
		assertEquals(0, screenRound(config));
	}

	public void testLargeValuesAreCut() {
		set(config, DENSITY, 70000);
		assertEquals(70000 & 0xffff, get(config, DENSITY));
		set(config, SCREEN_SIZE, 0x1f);
		assertEquals(0xf, get(config, SCREEN_SIZE));
		assertEquals(0, get(config, SCREEN_LONG));
	}

	public void testLanguageUsesTwoLetters() {
		setCode(config, false, pack("fil"));
		assertEquals(pack("fi"), code(config, false));
	}

	public void testCopyHasNoDifference() {
		setAll();
		copy(other, config);
		assertEquals(240, get(other, DENSITY));
		assertEquals(pack("fr"), code(other, false));
		assertEquals(0, diff(config, other));
	}

	public void testDiffNamesTheChangedFields() {
		setAll();
		assertEquals(0x7fff, diff(config, other));
		copy(other, config);
		set(other, DENSITY, 320);
		set(other, UI_NIGHT, 1);
		assertEquals(0x1100, diff(config, other));
	}

	public void testMatch() {
		setAll();
		setCode(other, false, pack("fr"));
		assertEquals(1, match(other, config));
		set(other, UI_TYPE, 4);
		assertEquals(1, match(other, config));
		set(other, SDK, 30);
		assertEquals(0, match(other, config));
		set(other, SDK, 0);
		setCode(other, false, pack("de"));
		assertEquals(0, match(other, config));
	}

	public void testSpecificConfigurationIsBetter() {
		setAll();
		setCode(other, false, pack("fr"));
		long empty = create();
		assertEquals(1, isBetter(other, empty, config));
		assertEquals(0, isBetter(empty, other, config));
		delete(empty);
	}
}
