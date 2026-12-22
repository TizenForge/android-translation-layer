package test.junit;

import android.net.http.X509TrustManagerExtensions;
import android.test.InstrumentationTestCase;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

public class X509TrustManagerExtensionsTest extends InstrumentationTestCase {
	private static class PlainTrustManager implements X509TrustManager {
		@Override
		public void checkClientTrusted(X509Certificate[] chain, String type) {
		}

		@Override
		public void checkServerTrusted(X509Certificate[] chain, String type) {
		}

		@Override
		public X509Certificate[] getAcceptedIssuers() {
			return new X509Certificate[0];
		}
	}

	public static class HostTrustManager extends PlainTrustManager {
		public List<X509Certificate> checkServerTrusted(X509Certificate[] chain, String type, String host) throws CertificateException {
			if (!host.equals("good.test"))
				throw new CertificateException("bad host");
			return Arrays.asList(chain);
		}
	}

	private X509Certificate[] chain() throws Exception {
		return new X509Certificate[] {Tls.certificate(getInstrumentation().getTargetContext().getAssets(), "selfsigned.pem")};
	}

	public void testSystemTrustManagerRefusesASelfSignedCertificate() throws Exception {
		TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		factory.init((KeyStore)null);
		X509TrustManagerExtensions extensions = new X509TrustManagerExtensions((X509TrustManager)factory.getTrustManagers()[0]);
		try {
			extensions.checkServerTrusted(chain(), "RSA", "localhost");
			fail();
		} catch (CertificateException expected) {
		}
	}

	public void testSystemTrustManagerHasTheRootsOfTheSystem() throws Exception {
		TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		factory.init((KeyStore)null);
		int count = ((X509TrustManager)factory.getTrustManagers()[0]).getAcceptedIssuers().length;
		assertTrue("accepted issuers: " + count, count > 100);
	}

	public void testTrustManagerGetsTheHost() throws Exception {
		X509TrustManagerExtensions extensions = new X509TrustManagerExtensions(new HostTrustManager());
		assertEquals(Arrays.asList(chain()), extensions.checkServerTrusted(chain(), "RSA", "good.test"));
		try {
			extensions.checkServerTrusted(chain(), "RSA", "bad.test");
			fail();
		} catch (CertificateException e) {
			assertEquals("bad host", e.getMessage());
		}
	}

	public void testTrustManagerWithoutHostCheckIsRefused() {
		try {
			new X509TrustManagerExtensions(new PlainTrustManager());
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	// The chain of googlevideo.com ends with its root, cross-signed by an older root.
	public void testChainThatEndsWithACrossSignedTrustedRootIsTrusted() throws Exception {
		android.content.res.AssetManager assets = getInstrumentation().getTargetContext().getAssets();
		KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
		store.load(null, null);
		store.setCertificateEntry("root", Tls.certificate(assets, "cross-root.pem"));
		TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		factory.init(store);
		X509TrustManager manager = (X509TrustManager)factory.getTrustManagers()[0];
		X509Certificate leaf = Tls.certificate(assets, "cross-leaf.pem");
		X509Certificate[] chain = {leaf, Tls.certificate(assets, "cross-intermediate.pem"), Tls.certificate(assets, "cross-signed.pem")};
		manager.checkServerTrusted(chain, "ECDHE_ECDSA");
		List<X509Certificate> trusted = new X509TrustManagerExtensions(manager).checkServerTrusted(chain, "ECDHE_ECDSA", "good.test");
		assertEquals(leaf, trusted.get(0));
	}
}
