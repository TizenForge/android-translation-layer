package test.junit;

import android.content.res.AssetManager;
import android.test.InstrumentationTestCase;
import java.nio.ByteBuffer;
import java.util.Arrays;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

public class SSLEngineTest extends InstrumentationTestCase {
	private static final String[] NONE = {};
	private static final String[] HTTP = {"http/1.1"};

	private static void assertProtocols(SSLEngine engine, String... expected) {
		assertEquals(Arrays.toString(expected), Arrays.toString(engine.getSSLParameters().getApplicationProtocols()));
	}

	public void testNewEngineHasNoProtocol() throws Exception {
		SSLEngine engine = SSLContext.getDefault().createSSLEngine("localhost", 443);
		engine.setUseClientMode(true);
		assertNull(engine.getApplicationProtocol());
		assertNull(engine.getHandshakeApplicationProtocol());
		assertProtocols(engine);
		engine.setSSLParameters(Tls.withProtocols(engine.getSSLParameters(), "h2", "http/1.1"));
		assertProtocols(engine, "h2", "http/1.1");
		engine.setSSLParameters(Tls.withProtocols(engine.getSSLParameters()));
		assertProtocols(engine);
	}

	private static boolean isDone(SSLEngine engine) {
		SSLEngineResult.HandshakeStatus status = engine.getHandshakeStatus();
		return status == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING || status == SSLEngineResult.HandshakeStatus.FINISHED;
	}

	private static void runTasks(SSLEngine engine) {
		Runnable task;
		while ((task = engine.getDelegatedTask()) != null)
			task.run();
	}

	private static void send(SSLEngine from, SSLEngine to, byte[] data, ByteBuffer wire, ByteBuffer received) throws SSLException {
		from.wrap(ByteBuffer.wrap(data), wire);
		runTasks(from);
		wire.flip();
		to.unwrap(wire, received);
		runTasks(to);
		wire.compact();
	}

	private void assertConnection(String expected, String[] serverProtocols, String[] clientProtocols, String version) throws Exception {
		AssetManager assets = getInstrumentation().getTargetContext().getAssets();
		SSLEngine server = Tls.server(assets, "srv.pem", "ca.pem").createSSLEngine();
		server.setUseClientMode(false);
		server.setSSLParameters(Tls.withProtocols(server.getSSLParameters(), serverProtocols));
		SSLEngine client = Tls.client(assets).createSSLEngine("localhost", 443);
		client.setUseClientMode(true);
		client.setEnabledProtocols(new String[] {version});
		client.setSSLParameters(Tls.withProtocols(client.getSSLParameters(), clientProtocols));
		ByteBuffer toServer = ByteBuffer.allocate(1 << 17);
		ByteBuffer toClient = ByteBuffer.allocate(1 << 17);
		ByteBuffer atServer = ByteBuffer.allocate(1 << 17);
		ByteBuffer atClient = ByteBuffer.allocate(1 << 17);
		client.beginHandshake();
		server.beginHandshake();
		for (int i = 0; i < 200 && !(isDone(client) && isDone(server)); i++) {
			send(client, server, new byte[0], toServer, atServer);
			send(server, client, new byte[0], toClient, atClient);
		}
		assertTrue(isDone(client) && isDone(server));
		// TLS 1.3 sends session tickets before the data, so one record is not enough.
		for (int i = 0; i < 4; i++) {
			send(client, server, new byte[] {41}, toServer, atServer);
			send(server, client, new byte[] {42}, toClient, atClient);
		}
		assertEquals(4, atServer.position());
		assertTrue(atClient.position() > 0);
		assertEquals(41, atServer.get(0));
		assertEquals(42, atClient.get(0));
		assertEquals(expected, client.getApplicationProtocol());
		assertEquals(expected, client.getHandshakeApplicationProtocol());
		assertEquals(expected, server.getApplicationProtocol());
		assertEquals(version, client.getSession().getProtocol());
	}

	public void testServerSelectsTheProtocol() throws Exception {
		assertConnection("http/1.1", HTTP, new String[] {"h2", "http/1.1"}, "TLSv1.3");
		assertConnection(null, NONE, HTTP, "TLSv1.3");
		assertConnection(null, HTTP, new String[] {"h2"}, "TLSv1.3");
		assertConnection("http/1.1", HTTP, new String[] {"h2", "http/1.1"}, "TLSv1.2");
	}

	public void testBaseClassHasNoProtocols() {
		SSLEngine engine = new BareEngine();
		for (int i = 0; i < 4; i++) {
			try {
				if (i == 0)
					engine.getApplicationProtocol();
				else if (i == 1)
					engine.getHandshakeApplicationProtocol();
				else if (i == 2)
					engine.setHandshakeApplicationProtocolSelector(null);
				else
					engine.getHandshakeApplicationProtocolSelector();
				fail("call " + i);
			} catch (UnsupportedOperationException expected) {
			}
		}
		engine.setSSLParameters(Tls.withProtocols(new SSLParameters(), "h2"));
		assertProtocols(engine);
	}

	private static class BareEngine extends SSLEngine {
		@Override
		public SSLEngineResult wrap(ByteBuffer[] sources, int offset, int length, ByteBuffer target) {
			return null;
		}

		@Override
		public SSLEngineResult unwrap(ByteBuffer source, ByteBuffer[] targets, int offset, int length) {
			return null;
		}

		@Override
		public Runnable getDelegatedTask() {
			return null;
		}

		@Override
		public void closeInbound() {
		}

		@Override
		public boolean isInboundDone() {
			return false;
		}

		@Override
		public void closeOutbound() {
		}

		@Override
		public boolean isOutboundDone() {
			return false;
		}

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
		public void beginHandshake() {
		}

		@Override
		public SSLEngineResult.HandshakeStatus getHandshakeStatus() {
			return SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING;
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
