package test.junit;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.test.InstrumentationTestCase;
import android.util.TypedValue;

abstract class ResourceTestCase extends InstrumentationTestCase {
	protected Context context() {
		return getInstrumentation().getTargetContext();
	}

	protected Resources resources() {
		return context().getResources();
	}

	protected int id(String type, String name) {
		int id = resources().getIdentifier(name, type, context().getPackageName());
		assertTrue(type + "/" + name, id != 0);
		return id;
	}

	protected Resources.Theme theme(String style) {
		Resources.Theme theme = resources().newTheme();
		theme.applyStyle(id("style", style), true);
		return theme;
	}

	protected static String color(Resources.Theme theme, int attribute) {
		TypedValue value = new TypedValue();
		return theme.resolveAttribute(attribute, value, true) ? Integer.toHexString(value.data) : "none";
	}

	protected static String centerColor(Drawable drawable) {
		Bitmap bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
		drawable.setBounds(0, 0, 32, 32);
		drawable.draw(new Canvas(bitmap));
		return Integer.toHexString(bitmap.getPixel(16, 16));
	}
}
