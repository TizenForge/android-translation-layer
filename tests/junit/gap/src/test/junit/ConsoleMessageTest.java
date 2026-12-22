package test.junit;

import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import junit.framework.TestCase;

public class ConsoleMessageTest extends TestCase {
	public void testFields() {
		ConsoleMessage message = new ConsoleMessage("text", "https://a/b.js", 12, ConsoleMessage.MessageLevel.WARNING);
		assertEquals("text", message.message());
		assertEquals("https://a/b.js", message.sourceId());
		assertEquals(12, message.lineNumber());
		assertEquals(ConsoleMessage.MessageLevel.WARNING, message.messageLevel());
	}

	public void testChromeClientForwardsToTheOldCallback() {
		final StringBuilder seen = new StringBuilder();
		WebChromeClient client = new WebChromeClient() {
			@Override
			public void onConsoleMessage(String message, int lineNumber, String sourceID) {
				seen.append(message).append(' ').append(lineNumber).append(' ').append(sourceID);
			}
		};
		assertFalse(client.onConsoleMessage(new ConsoleMessage("m", "s", 3, ConsoleMessage.MessageLevel.LOG)));
		assertEquals("m 3 s", seen.toString());
	}
}
