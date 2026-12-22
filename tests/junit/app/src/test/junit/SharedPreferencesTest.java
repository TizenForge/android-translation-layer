package test.junit;

import android.content.Context;
import android.content.SharedPreferences;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class SharedPreferencesTest extends InstrumentationTestCase {
	public void testNullRemovesTheValue() {
		SharedPreferences preferences = getInstrumentation().getTargetContext().getSharedPreferences("null", Context.MODE_PRIVATE);
		preferences.edit().clear().putString("text", "a").putString("set", "b").commit();
		final List<String> changed = Collections.synchronizedList(new ArrayList<String>());
		SharedPreferences.OnSharedPreferenceChangeListener listener = new SharedPreferences.OnSharedPreferenceChangeListener() {
			@Override
			public void onSharedPreferenceChanged(SharedPreferences source, String key) {
				changed.add(key);
			}
		};
		preferences.registerOnSharedPreferenceChangeListener(listener);
		preferences.edit().putString("missing", null).putString("text", null).putStringSet("set", null).commit();
		getInstrumentation().waitForIdleSync();
		assertTrue(preferences.getAll().isEmpty());
		assertFalse(preferences.contains("missing"));
		assertEquals("default", preferences.getString("text", "default"));
		Collections.sort(changed);
		assertEquals(Arrays.asList("set", "text"), changed);
	}

	public void testFileWithoutAMapGivesNoValues() throws Exception {
		Context context = getInstrumentation().getTargetContext();
		File directory = new File(context.getDataDir(), "shared_prefs");
		directory.mkdirs();
		FileOutputStream file = new FileOutputStream(new File(directory, "broken.xml"));
		file.write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<string name=\"key\">a</string>\n".getBytes("UTF-8"));
		file.close();
		SharedPreferences preferences = context.getSharedPreferences("broken", Context.MODE_PRIVATE);
		assertEquals("default", preferences.getString("key", "default"));
		assertTrue(preferences.getAll().isEmpty());
	}
}
