package test.junit;

import android.content.res.AssetManager;
import android.net.SSLCertificateSocketFactory;
import android.net.ssl.SSLSockets;
import android.test.InstrumentationTestCase;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

public class SSLSocketTest extends InstrumentationTestCase {
	private static final int LIMIT_MS = 10000;
	private static final String[] NONE = {};

	private AssetManager assets() {
		return getInstrumentation().getTargetContext().getAssets();
	}

	private static SSLSocket unconnected() throws IOException {
		return (SSLSocket)SSLSocketFactory.getDefault().createSocket();
	}

	private static void assertProtocols(SSLSocket socket, String... expected) {
		assertEquals(Arrays.toString(expected), Arrays.toString(socket.getSSLParameters().getApplicationProtocols()));
	}

	public void testNewSocketHasNoProtocol() throws Exception {
		SSLSocket socket = unconnected();
		assertNull(socket.getApplicationProtocol());
		assertNull(socket.getHandshakeApplicationProtocol());
		assertProtocols(socket);
		SSLContext context = SSLContext.getDefault();
		assertEquals(0, context.getDefaultSSLParameters().getApplicationProtocols().length);
		assertEquals(0, context.getSupportedSSLParameters().getApplicationProtocols().length);
		socket.close();
	}

	public void testSocketCopiesTheProtocols() throws Exception {
		SSLSocket socket = unconnected();
		String[] protocols = {"h2", "http/1.1"};
		socket.setSSLParameters(Tls.withProtocols(socket.getSSLParameters(), protocols));
		protocols[0] = "changed";
		socket.getSSLParameters().getApplicationProtocols()[1] = "changed";
		assertProtocols(socket, "h2", "http/1.1");
		socket.setSSLParameters(Tls.withProtocols(socket.getSSLParameters()));
		assertProtocols(socket);
		socket.setSSLParameters(Tls.withProtocols(socket.getSSLParameters(), "http/1.1"));
		socket.close();
		assertNull(socket.getApplicationProtocol());
		assertNull(socket.getHandshakeApplicationProtocol());
	}

	private static SSLSocket connect(SSLContext client, SSLServerSocket server) throws IOException {
		Socket raw = new Socket();
		raw.connect(new InetSocketAddress(server.getInetAddress(), server.getLocalPort()), LIMIT_MS);
		raw.setSoTimeout(LIMIT_MS);
		return (SSLSocket)client.getSocketFactory().createSocket(raw, "localhost", server.getLocalPort(), true);
	}

	private static SSLServerSocket listen(SSLContext context) throws IOException {
		return (SSLServerSocket)context.getServerSocketFactory().createServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
	}

	private static FutureTask<String> answer(final SSLServerSocket server, final String[] protocols) {
		FutureTask<String> task = new FutureTask<>(new Callable<String>() {
			@Override
			public String call() throws Exception {
				try (SSLSocket socket = (SSLSocket)server.accept()) {
					socket.setSoTimeout(LIMIT_MS);
					socket.setSSLParameters(Tls.withProtocols(socket.getSSLParameters(), protocols));
					socket.startHandshake();
					String protocol = socket.getApplicationProtocol();
					socket.getOutputStream().write(socket.getInputStream().read() + 1);
					return protocol;
				}
			}
		});
		new Thread(task).start();
		return task;
	}

	private void assertConnection(String expected, String[] serverProtocols, String[] clientProtocols, String version) throws Exception {
		try (SSLServerSocket server = listen(Tls.server(assets(), "srv.pem", "ca.pem"))) {
			FutureTask<String> answer = answer(server, serverProtocols);
			SSLSocket socket = connect(Tls.client(assets()), server);
			socket.setEnabledProtocols(new String[] {version});
			socket.setSSLParameters(Tls.withProtocols(socket.getSSLParameters(), clientProtocols));
			assertNull(socket.getApplicationProtocol());
			socket.startHandshake();
			assertEquals(expected, socket.getApplicationProtocol());
			assertEquals(expected, socket.getHandshakeApplicationProtocol());
			assertEquals(version, socket.getSession().getProtocol());
			socket.getOutputStream().write(41);
			assertEquals(42, socket.getInputStream().read());
			assertEquals(expected, socket.getHandshakeApplicationProtocol());
			socket.close();
			assertEquals(expected, socket.getApplicationProtocol());
			assertEquals(expected, answer.get(LIMIT_MS, TimeUnit.MILLISECONDS));
		}
	}

	public void testServerSelectsTheProtocol() throws Exception {
		String[] http = {"http/1.1"};
		String[] h2 = {"h2"};
		String[] both = {"h2", "http/1.1"};
		assertConnection("http/1.1", http, both, "TLSv1.3");
		assertConnection("h2", both, h2, "TLSv1.3");
		assertConnection(null, http, h2, "TLSv1.3");
		assertConnection(null, NONE, http, "TLSv1.3");
		assertConnection(null, h2, NONE, "TLSv1.3");
		assertConnection(null, NONE, NONE, "TLSv1.3");
		assertConnection("http/1.1", http, both, "TLSv1.2");
		assertConnection(null, NONE, http, "TLSv1.2");
	}

	public void testReadGivesTheEndOfTheStream() throws Exception {
		try (SSLServerSocket server = listen(Tls.server(assets(), "srv.pem", "ca.pem"))) {
			FutureTask<String> answer = answer(server, NONE);
			try (SSLSocket socket = connect(Tls.client(assets()), server)) {
				socket.getOutputStream().write(41);
				assertEquals(42, socket.getInputStream().read());
				answer.get(LIMIT_MS, TimeUnit.MILLISECONDS);
				assertEquals(-1, socket.getInputStream().read());
				assertEquals(-1, socket.getInputStream().read(new byte[8]));
			}
		}
	}

	public void testCloseEndsAReadOfAnotherThread() throws Exception {
		SSLContext serverContext = Tls.server(assets(), "srv.pem", "ca.pem");
		SSLContext clientContext = Tls.client(assets());
		for (int i = 0; i < 40; i++) {
			try (SSLServerSocket server = listen(serverContext)) {
				answer(server, NONE);
				final SSLSocket socket = connect(clientContext, server);
				socket.setSoTimeout(0);
				socket.startHandshake();
				final CountDownLatch reads = new CountDownLatch(1);
				FutureTask<Integer> reader = new FutureTask<>(new Callable<Integer>() {
					@Override
					public Integer call() {
						reads.countDown();
						try {
							return socket.getInputStream().read(new byte[8]);
						} catch (IOException e) {
							return -1;
						}
					}
				});
				new Thread(reader).start();
				reads.await();
				Thread.sleep(i % 4 * 5);
				socket.close();
				assertEquals("read " + i, -1, (int)reader.get(LIMIT_MS, TimeUnit.MILLISECONDS));
			}
		}
	}

	private void assertRefused(SSLContext client, String... chain) throws Exception {
		try (SSLServerSocket server = listen(Tls.server(assets(), chain))) {
			answer(server, NONE);
			try (SSLSocket socket = connect(client, server)) {
				socket.startHandshake();
				fail(Arrays.toString(chain));
			} catch (SSLHandshakeException expected) {
			}
		}
	}

	public void testUntrustedCertificateFailsTheHandshake() throws Exception {
		assertRefused(SSLContext.getDefault(), "srv.pem", "ca.pem");
		assertRefused(Tls.client(assets()), "expired.pem", "ca.pem");
		assertRefused(Tls.client(assets()), "selfsigned.pem");
	}

	// The clock of the TV shows 1970 at the start, so each root is outside its validity period.
	public void testTrustAnchorOutsideItsValidityPeriodIsAccepted() throws Exception {
		try (SSLServerSocket server = listen(Tls.server(assets(), "past-root-leaf.pem"))) {
			FutureTask<String> answer = answer(server, NONE);
			try (SSLSocket socket = connect(Tls.client(assets(), "past-root.pem"), server)) {
				socket.getOutputStream().write(41);
				assertEquals(42, socket.getInputStream().read());
				answer.get(LIMIT_MS, TimeUnit.MILLISECONDS);
			}
		}
	}

	public void testExpiredIntermediateFailsTheHandshake() throws Exception {
		assertRefused(Tls.client(assets(), "chain-root.pem"), "past-intermediate-leaf.pem", "past-intermediate.pem");
	}

	public void testAndroidHelpersAcceptADefaultSocket() throws Exception {
		assertNotNull(SSLCertificateSocketFactory.getDefault(0, null));
		try (SSLSocket socket = unconnected()) {
			assertTrue(SSLSockets.isSupportedSocket(socket));
			SSLSockets.setUseSessionTickets(socket, true);
		}
	}

	public void testBaseClassHasNoProtocols() {
		SSLSocket socket = new BareSocket();
		for (int i = 0; i < 4; i++) {
			try {
				if (i == 0)
					socket.getApplicationProtocol();
				else if (i == 1)
					socket.getHandshakeApplicationProtocol();
				else if (i == 2)
					socket.setHandshakeApplicationProtocolSelector(null);
				else
					socket.getHandshakeApplicationProtocolSelector();
				fail("call " + i);
			} catch (UnsupportedOperationException expected) {
			}
		}
		socket.setSSLParameters(Tls.withProtocols(new SSLParameters(), "h2"));
		assertProtocols(socket);
	}

	private static class BareSocket extends SSLSocket {
		@Override
		public String[] getSupportedCipherSuites() {
			return NONE;
		}

		@Override
		public String[] getEnabledCipherSuites() {
			return NONE;
		}

		@Override
		public void setEnabledCipherSuites(String[] suites) {
		}

		@Override
		public String[] getSupportedProtocols() {
			return NONE;
		}

		@Override
		public String[] getEnabledProtocols() {
			return NONE;
		}

		@Override
		public void setEnabledProtocols(String[] protocols) {
		}

		@Override
		public SSLSession getSession() {
			return null;
		}

		@Override
		public void addHandshakeCompletedListener(HandshakeCompletedListener listener) {
		}

		@Override
		public void removeHandshakeCompletedListener(HandshakeCompletedListener listener) {
		}

		@Override
		public void startHandshake() {
		}

		@Override
		public void setUseClientMode(boolean mode) {
		}

		@Override
		public boolean getUseClientMode() {
			return true;
		}

		@Override
		public void setNeedClientAuth(boolean need) {
		}

		@Override
		public boolean getNeedClientAuth() {
			return false;
		}

		@Override
		public void setWantClientAuth(boolean want) {
		}

		@Override
		public boolean getWantClientAuth() {
			return false;
		}

		@Override
		public void setEnableSessionCreation(boolean flag) {
		}

		@Override
		public boolean getEnableSessionCreation() {
			return true;
		}
	}
}
