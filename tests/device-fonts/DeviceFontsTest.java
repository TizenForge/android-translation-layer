import android.atl.AtlDeviceFonts;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Usage: DeviceFontsTest fonts.xml tizen-5.txt tizen-7.txt, where a list has the names of the files in /usr/share/fonts. */
public class DeviceFontsTest {
	private static AtlDeviceFonts tv(List<String> names, String... runtime) throws Exception {
		Path device = Files.createTempDirectory("device");
		for (String name : names)
			Files.createFile(device.resolve(name));
		Path own = Files.createTempDirectory("runtime");
		for (String name : runtime)
			Files.createFile(own.resolve(name));
		return new AtlDeviceFonts(device.toFile(), own.toFile());
	}

	private static void check(AtlDeviceFonts fonts, String name, String expected) {
		File file = fonts.get(name);
		String found = file == null ? null : file.getName();
		if (expected == null ? found != null : !expected.equals(found))
			throw new AssertionError(name + ": expected " + expected + ", found " + found);
	}

	public static void main(String[] args) throws Exception {
		AtlDeviceFonts old = tv(Files.readAllLines(Paths.get(args[1])));
		AtlDeviceFonts tizen7 = tv(Files.readAllLines(Paths.get(args[2])));
		Matcher names = Pattern.compile("postScriptName=\"(Samsung[^\"]*)\"").matcher(new String(Files.readAllBytes(Paths.get(args[0]))));
		int count = 0;
		while (names.find()) {
			check(tizen7, names.group(1), names.group(1) + ".ttf");
			if (old.get(names.group(1)) == null)
				throw new AssertionError(names.group(1) + ": no font on Tizen 5.0");
			count++;
		}
		if (count < 40)
			throw new AssertionError("fonts.xml names only " + count + " fonts of the TV");
		check(old, "SamsungOneUIThai-450", "SamsungOneUIThai-400.ttf");
		check(old, "SamsungOneUIThai-700", "SamsungOneUIThai-600.ttf");
		check(old, "SamsungOneUIJP-400", "SamsungOneUIJP-400.ttf");
		check(old, "SamsungColorEmoji", "BreezeColorEmoji.ttf");
		check(old, "SamsungOneUIKlingon-400", null);
		check(old, "Roboto-Regular", null);
		check(tv(List.of("Font-400.ttf", "Font-600.ttf")), "Font-500", "Font-400.ttf");
		check(tv(List.of("BreezeColorEmoji.ttf", "SamsungColorEmoji.ttf")), "SamsungColorEmoji", "SamsungColorEmoji.ttf");
		check(tv(List.of("Font-400.ttf"), "Font-400.ttf"), "Font-400", null);
		check(tv(List.of()), "SamsungColorEmoji", null);
		System.out.println("pass, " + count + " fonts");
	}
}
