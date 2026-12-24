package android.atl;

import java.io.File;
import java.util.HashMap;

/**
 * The fonts of the TV by the name of their file without its end. fonts.xml has the names of Tizen 7. For a name that an
 * older TV does not have, the map gives the font of the same family with the nearest weight, or its other emoji font.
 */
public final class AtlDeviceFonts extends HashMap<String, File> {
	private static final String[] EMOJI = {"SamsungColorEmoji", "BreezeColorEmoji"};

	/** Takes the fonts of the folder that the runtime does not have in its own folder. */
	public AtlDeviceFonts(File folder, File runtimeFolder) {
		File[] files = folder.listFiles();
		if (files == null)
			return;
		for (File file : files) {
			String name = file.getName();
			int dot = name.lastIndexOf('.');
			if (dot > 0 && !new File(runtimeFolder, name).exists())
				put(name.substring(0, dot), file);
		}
	}

	@Override
	public File get(Object key) {
		File exact = super.get(key);
		return exact != null || isEmpty() ? exact : substitute((String)key);
	}

	private File substitute(String name) {
		if (name.equals(EMOJI[0]))
			return super.get(EMOJI[1]);
		int wanted = weight(name);
		if (wanted < 0)
			return null;
		String family = name.substring(0, name.lastIndexOf('-') + 1);
		File nearest = null;
		int best = 0;
		for (Entry<String, File> font : entrySet()) {
			int weight = font.getKey().startsWith(family) ? weight(font.getKey()) : -1;
			if (weight < 0)
				continue;
			int difference = Math.abs(weight - wanted);
			// The lighter font wins when two weights are equally near, so that the result does not depend on the order.
			if (nearest == null || difference < Math.abs(best - wanted) || (difference == Math.abs(best - wanted) && weight < best)) {
				nearest = font.getValue();
				best = weight;
			}
		}
		return nearest;
	}

	/** The number after the last hyphen, for example 450 of SamsungOneUIThai-450, or -1. */
	private static int weight(String name) {
		int hyphen = name.lastIndexOf('-');
		if (hyphen < 0 || !name.substring(hyphen + 1).matches("[0-9]{3}"))
			return -1;
		return Integer.parseInt(name.substring(hyphen + 1));
	}
}
