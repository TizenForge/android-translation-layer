package test.junit;

import android.content.res.AssetManager;
import java.io.DataInputStream;
import java.io.InputStream;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;

final class Tls {
	private Tls() {
	}

	static X509Certificate certificate(AssetManager assets, String name) throws Exception {
		try (InputStream in = assets.open(name)) {
			return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(in);
		}
	}

	static SSLContext server(AssetManager assets, String... chain) throws Exception {
		Certificate[] certificates = new Certificate[chain.length];
		for (int i = 0; i < chain.length; i++)
			certificates[i] = certificate(assets, chain[i]);
		byte[] key;
		try (InputStream in = assets.open("srv.pk8")) {
			key = new byte[in.available()];
			new DataInputStream(in).readFully(key);
		}
		KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
		store.load(null, null);
		char[] password = "test".toCharArray();
		store.setKeyEntry("server", KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(key)), password, certificates);
		KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		factory.init(store, password);
		SSLContext context = SSLContext.getInstance("TLS");
		context.init(factory.getKeyManagers(), null, null);
		return context;
	}

	static SSLContext client(AssetManager assets) throws Exception {
		return client(assets, "ca.pem");
	}

	static SSLContext client(AssetManager assets, String anchor) throws Exception {
		KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
		store.load(null, null);
		store.setCertificateEntry("ca", certificate(assets, anchor));
		TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		factory.init(store);
		SSLContext context = SSLContext.getInstance("TLS");
		context.init(null, factory.getTrustManagers(), null);
		return context;
	}

	static SSLParameters withProtocols(SSLParameters parameters, String... protocols) {
		parameters.setApplicationProtocols(protocols);
		return parameters;
	}
}
