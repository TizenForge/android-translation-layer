package test.junit;

import android.net.ProxyInfo;
import android.net.Uri;
import java.util.Arrays;
import junit.framework.TestCase;

public class ProxyInfoTest extends TestCase {
	public void testDirectProxy() {
		ProxyInfo proxy = ProxyInfo.buildDirectProxy("proxy.example", 3128);
		assertEquals("proxy.example", proxy.getHost());
		assertEquals(3128, proxy.getPort());
		assertEquals(Uri.EMPTY, proxy.getPacFileUrl());
		assertEquals(0, proxy.getExclusionList().length);
		assertTrue(proxy.isValid());
	}

	public void testExclusionListKeepsTheCase() {
		ProxyInfo proxy = ProxyInfo.buildDirectProxy("h", 80, Arrays.asList("LOCALHOST", "*.Example.com"));
		assertEquals("[LOCALHOST, *.Example.com]", Arrays.toString(proxy.getExclusionList()));
	}

	public void testPacProxy() {
		Uri pac = Uri.parse("http://wpad/wpad.dat");
		ProxyInfo proxy = ProxyInfo.buildPacProxy(pac);
		assertEquals(pac, proxy.getPacFileUrl());
		assertEquals("localhost", proxy.getHost());
		assertEquals(-1, proxy.getPort());
		assertTrue(proxy.isValid());
	}

	public void testEquality() {
		assertEquals(ProxyInfo.buildDirectProxy("h", 80), ProxyInfo.buildDirectProxy("h", 80));
		assertEquals(ProxyInfo.buildDirectProxy("h", 80).hashCode(), ProxyInfo.buildDirectProxy("h", 80).hashCode());
		assertFalse(ProxyInfo.buildDirectProxy("h", 80).equals(ProxyInfo.buildDirectProxy("h", 81)));
		assertEquals(ProxyInfo.buildDirectProxy("h", 80), new ProxyInfo(ProxyInfo.buildDirectProxy("h", 80)));
	}

	public void testInvalidPort() {
		assertFalse(ProxyInfo.buildDirectProxy("h", 0).isValid());
		assertFalse(ProxyInfo.buildDirectProxy("h", 70000).isValid());
	}
}
