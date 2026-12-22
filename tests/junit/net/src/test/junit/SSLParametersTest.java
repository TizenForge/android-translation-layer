package test.junit;

import java.util.Arrays;
import javax.net.ssl.SSLParameters;
import junit.framework.TestCase;

public class SSLParametersTest extends TestCase {
	private static void assertProtocols(SSLParameters parameters, String... expected) {
		assertEquals(Arrays.toString(expected), Arrays.toString(parameters.getApplicationProtocols()));
	}

	public void testNewParametersHaveNoProtocols() {
		String[] suites = {"TLS_AES_128_GCM_SHA256"};
		assertProtocols(new SSLParameters());
		assertProtocols(new SSLParameters(suites));
		assertProtocols(new SSLParameters(suites, new String[] {"TLSv1.3"}));
	}

	public void testProtocolsAreCopied() {
		SSLParameters parameters = new SSLParameters();
		String[] protocols = {"h2", "http/1.1"};
		parameters.setApplicationProtocols(protocols);
		protocols[0] = "changed";
		assertProtocols(parameters, "h2", "http/1.1");
		parameters.getApplicationProtocols()[0] = "changed";
		assertProtocols(parameters, "h2", "http/1.1");
		parameters.setApplicationProtocols(new String[0]);
		assertProtocols(parameters);
	}

	public void testBadProtocolsAreRefused() {
		String[][] bad = {null, {"h2", ""}, {null, "h2"}};
		SSLParameters parameters = Tls.withProtocols(new SSLParameters(), "h2");
		for (String[] protocols : bad) {
			try {
				parameters.setApplicationProtocols(protocols);
				fail(Arrays.toString(protocols));
			} catch (IllegalArgumentException e) {
				assertEquals(protocols == null ? "protocols was null" : "An element of protocols was null/empty", e.getMessage());
			}
		}
		assertProtocols(parameters, "h2");
	}
}
