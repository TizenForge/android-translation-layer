package test.junit;

import android.webkit.URLUtil;
import junit.framework.TestCase;

public class URLUtilTest extends TestCase {
	private static void assertName(String expected, String url, String disposition, String type) {
		assertEquals(url + " " + disposition + " " + type, expected, URLUtil.guessFileName(url, disposition, type));
	}

	public void testFileNameComesFromTheUrlAndTheType() {
		assertName("downloadfile.bin", "http://a.test/dir/", null, null);
		assertName("downloadfile.mp4", "http://a.test/dir/", null, "video/mp4");
		assertName("file.mp4", "http://a.test/file", null, "video/mp4");
		assertName("file.html", "http://a.test/file", null, "text/html");
		assertName("file.txt", "http://a.test/file", null, "text/x-foo");
		assertName("file.bin", "http://a.test/file", null, null);
		assertName("file.mp3", "http://a.test/file.mp4", null, "audio/mpeg");
		assertName("file.mp4", "http://a.test/file.mp4", null, null);
		assertName("file.tar.gz", "http://a.test/file.tar.gz", null, null);
		assertName("my file.txt", "http://a.test/my%20file.txt?x=1", null, "text/plain");
	}

	public void testAttachmentGivesTheFileName() {
		assertName("report.pdf", "http://a.test/file.bin", "attachment; filename=\"report.pdf\"", "application/pdf");
		assertName("video.webm", "http://a.test/file.bin", "attachment; filename=video.webm", null);
		assertName("file.bin", "http://a.test/file.bin", "inline; filename=\"x.pdf\"", null);
		assertName("x.pdf", "http://a.test/file.bin", "attachment; filename=\"dir/x.pdf\"", null);
	}

	private static void assertKind(String url, boolean valid, boolean network, boolean file) {
		assertEquals(url, valid, URLUtil.isValidUrl(url));
		assertEquals(url, network, URLUtil.isNetworkUrl(url));
		assertEquals(url, file, URLUtil.isFileUrl(url));
	}

	public void testKindOfAUrl() {
		assertKind("http://a", true, true, false);
		assertKind("HTTPS://a", true, true, false);
		assertKind("file:///x", true, false, true);
		assertKind("file:///android_asset/x", true, false, false);
		assertKind("file:///android_res/x", true, false, true);
		assertKind("content://a/b", true, false, false);
		assertKind("data:text/plain,x", false, false, false);
		assertKind("about:blank", true, false, false);
		assertKind("javascript:void(0)", true, false, false);
		assertKind("ftp://a", false, false, false);
		assertKind("rtsp://a", false, false, false);
		assertKind("", false, false, false);
		assertFalse(URLUtil.isValidUrl(null));
		assertFalse(URLUtil.isContentUrl(null));
	}

	public void testStripAnchorRemovesTheFirstAnchor() {
		assertEquals("http://a/b", URLUtil.stripAnchor("http://a/b#c#d"));
	}
}
