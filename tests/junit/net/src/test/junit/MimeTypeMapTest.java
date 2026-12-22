package test.junit;

import android.webkit.MimeTypeMap;
import junit.framework.TestCase;

public class MimeTypeMapTest extends TestCase {
	private static final String[][] TYPES = {
		{"mp4", "video/mp4"}, {"MP4", "video/mp4"}, {"Mp3", "audio/mpeg"}, {"webm", "video/webm"},
		{"webp", "image/webp"}, {"json", "application/json"}, {"mkv", "video/x-matroska"}, {"vtt", null},
		{"m3u8", "audio/x-mpegurl"}, {"m4a", "audio/mpeg"}, {"jpg", "image/jpeg"}, {"JPG", "image/jpeg"},
		{"jpeg", "image/jpeg"}, {"png", "image/png"}, {"gif", "image/gif"}, {"svg", "image/svg+xml"},
		{"html", "text/html"}, {"htm", "text/html"}, {"txt", "text/plain"}, {"xml", "text/xml"},
		{"js", "application/javascript"}, {"css", "text/css"}, {"apk", "application/vnd.android.package-archive"},
		{"ts", "video/mp2ts"}, {"srt", "application/x-subrip"}, {"mpd", null}, {"aac", "audio/aac"},
		{"flac", "audio/flac"}, {"ogg", "audio/ogg"}, {"opus", "audio/ogg"}, {"wav", "audio/x-wav"},
		{"zip", "application/zip"}, {"pdf", "application/pdf"}, {"3gp", "video/3gpp"}, {"avi", "video/avi"},
		{"mov", "video/quicktime"}, {"ttml", "application/ttml+xml"}, {"ass", null}, {"", null}, {"nope", null},
	};
	private static final String[][] EXTENSIONS = {
		{"video/mp4", "mp4"}, {"VIDEO/MP4", "mp4"}, {"video/webm", "webm"}, {"image/webp", "webp"},
		{"application/json", "json"}, {"audio/mp4", "m4a"}, {"audio/mpeg", "mp3"}, {"image/jpeg", "jpg"},
		{"image/png", "png"}, {"text/html", "html"}, {"text/plain", "txt"}, {"application/vnd.apple.mpegurl", "m3u8"},
		{"application/x-mpegurl", "m3u8"}, {"audio/x-mpegurl", "m3u"}, {"text/vtt", null}, {"video/x-matroska", "mkv"},
		{"application/dash+xml", null}, {"audio/x-wav", "wav"}, {"audio/aac", "aac"}, {"audio/ogg", "oga"},
		{"application/octet-stream", "bin"}, {"application/zip", "zip"}, {"video/mp2t", "ts"},
		{"application/x-subrip", "srt"}, {"nope/nope", null},
	};
	private static final String[][] URLS = {
		{"http://a/b/c.mp4#t=10", "mp4"}, {"http://a/b/c.mp4?x=1#f", "mp4"}, {"http://a/b/c.MP4", "MP4"},
		{"http://a/b/", ""}, {"http://a/b/c d.mp4", ""}, {"c.tar.gz", "gz"}, {"", ""},
		{"http://a/b/c.mp4?x=a/b.c", "mp4"}, {"http://a/b#c.d/e", ""},
	};

	private final MimeTypeMap map = MimeTypeMap.getSingleton();

	public void testTypeOfAnExtension() {
		for (String[] row : TYPES)
			assertEquals(row[0], row[1], map.getMimeTypeFromExtension(row[0]));
	}

	public void testExtensionOfAType() {
		for (String[] row : EXTENSIONS)
			assertEquals(row[0], row[1], map.getExtensionFromMimeType(row[0]));
	}

	public void testExtensionOfAUrl() {
		for (String[] row : URLS)
			assertEquals(row[0], row[1], MimeTypeMap.getFileExtensionFromUrl(row[0]));
	}

	public void testCaseIsIgnored() {
		assertTrue(map.hasExtension("MP4"));
		assertTrue(map.hasExtension("json"));
		assertFalse(map.hasExtension("nope"));
		assertTrue(map.hasMimeType("Video/Mp4"));
		assertTrue(map.hasMimeType("application/json"));
		assertFalse(map.hasMimeType("nope/nope"));
	}
}
