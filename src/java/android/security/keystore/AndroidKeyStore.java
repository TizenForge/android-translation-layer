package android.security.keystore;

import android.atl.AtlLoadedApp;
import android.util.Slog;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.Key;
import java.security.KeyStoreException;
import java.security.KeyStoreSpi;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.Security;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import javax.crypto.spec.SecretKeySpec;

public class AndroidKeyStore extends KeyStoreSpi {

	private final static String TAG = "AndroidKeyStore";

	/** Makes {@link java.security.KeyStore} and {@link javax.crypto.KeyGenerator} find this store. */
	public static void install() {
		Provider provider = new Provider(TAG, 1.0, "Android KeyStore security provider") {};
		provider.put("KeyStore.AndroidKeyStore", AndroidKeyStore.class.getName());
		provider.put("KeyGenerator.AES", KeyGenerator.AES.class.getName());
		provider.put("KeyGenerator.HmacSHA256", KeyGenerator.HmacSHA256.class.getName());
		provider.put("KeyGenerator.HmacSHA512", KeyGenerator.HmacSHA512.class.getName());
		Security.addProvider(provider);
	}

	/* The TV has no keystore that apps can use, so the keys stay in a folder of the app data, where only the app can
	   read them. Each file holds the length of the algorithm name, the name and the encoded key. */
	private static File folder() {
		File folder = new File(AtlLoadedApp.getPrimaryApplication().getApplication().getDataDir(), "atl_keystore");
		folder.mkdirs();
		return folder;
	}

	private static File file(String alias) {
		StringBuilder name = new StringBuilder();
		for (byte b : alias.getBytes(StandardCharsets.UTF_8))
			name.append(String.format("%02x", b));
		return new File(folder(), name.toString());
	}

	private static String alias(String name) {
		byte[] bytes = new byte[name.length() / 2];
		for (int i = 0; i < bytes.length; i++)
			bytes[i] = (byte)Integer.parseInt(name.substring(2 * i, 2 * i + 2), 16);
		return new String(bytes, StandardCharsets.UTF_8);
	}

	private static synchronized void setKey(String alias, byte[] encoded) {
		File target = file(alias);
		File temporary = new File(target.getPath() + ".new");
		try (FileOutputStream out = new FileOutputStream(temporary)) {
			out.write(encoded);
			out.getFD().sync();
		} catch (IOException e) {
			throw new IllegalStateException("Cannot store the key " + alias, e);
		}
		if (!temporary.renameTo(target))
			throw new IllegalStateException("Cannot store the key " + alias);
	}

	private static synchronized byte[] getKey(String alias) {
		File source = file(alias);
		if (!source.isFile())
			return null;
		try {
			return Files.readAllBytes(source.toPath());
		} catch (IOException e) {
			Slog.w(TAG, "Cannot read the key " + alias, e);
			return null;
		}
	}

	@Override
	public Key engineGetKey(String alias, char[] password) throws NoSuchAlgorithmException, UnrecoverableKeyException {
		Slog.i(TAG, "engineGetKey alias=" + alias);

		byte[] data = getKey(alias);
		if (data == null)
			return null;
		ByteBuffer buffer = ByteBuffer.wrap(data);
		byte[] algorithmBytes = new byte[buffer.getInt()];
		buffer.get(algorithmBytes);
		byte[] keyBytes = new byte[buffer.remaining()];
		buffer.get(keyBytes);
		return new SecretKeySpec(keyBytes, new String(algorithmBytes, StandardCharsets.UTF_8));
	}

	@Override
	public Certificate[] engineGetCertificateChain(String alias) {
		Slog.i(TAG, "engineGetCertificateChain(" + alias + ") called");
		return new Certificate[0];
	}

	@Override
	public Certificate engineGetCertificate(String alias) {
		Slog.i(TAG, "engineGetCertificate(" + alias + ") called");
		return null;
	}

	@Override
	public Date engineGetCreationDate(String alias) {
		File source = file(alias);
		return source.isFile() ? new Date(source.lastModified()) : null;
	}

	@Override
	public void engineSetKeyEntry(String alias, Key key, char[] password, Certificate[] chain) {
		byte[] algorithm = key.getAlgorithm().getBytes(StandardCharsets.UTF_8);
		byte[] encoded = key.getEncoded();
		ByteBuffer buffer = ByteBuffer.allocate(4 + algorithm.length + encoded.length);
		buffer.putInt(algorithm.length);
		buffer.put(algorithm);
		buffer.put(encoded);
		setKey(alias, buffer.array());
	}

	@Override
	public void engineSetKeyEntry(String alias, byte[] key, Certificate[] chain) throws KeyStoreException {
		// TODO Auto-generated method stub
		throw new UnsupportedOperationException("Unimplemented method 'engineSetKeyEntry'");
	}

	@Override
	public void engineSetCertificateEntry(String alias, Certificate cert) throws KeyStoreException {
		// TODO Auto-generated method stub
		throw new UnsupportedOperationException("Unimplemented method 'engineSetCertificateEntry'");
	}

	@Override
	public void engineDeleteEntry(String alias) throws KeyStoreException {
		synchronized (AndroidKeyStore.class) {
			File target = file(alias);
			if (target.exists() && !target.delete())
				throw new KeyStoreException("Cannot delete the key " + alias);
		}
	}

	@Override
	public Enumeration<String> engineAliases() {
		ArrayList<String> aliases = new ArrayList<>();
		String[] names = folder().list();
		for (String name : names == null ? new String[0] : names) {
			if (!name.endsWith(".new"))
				aliases.add(alias(name));
		}
		return Collections.enumeration(aliases);
	}

	@Override
	public boolean engineContainsAlias(String alias) {
		Slog.i(TAG, "engineContainsAlias(" + alias + ") called");
		return engineIsKeyEntry(alias);
	}

	@Override
	public int engineSize() {
		return Collections.list(engineAliases()).size();
	}

	@Override
	public boolean engineIsKeyEntry(String alias) {
		return file(alias).isFile();
	}

	@Override
	public boolean engineIsCertificateEntry(String alias) {
		return false;
	}

	@Override
	public String engineGetCertificateAlias(Certificate cert) {
		// TODO Auto-generated method stub
		throw new UnsupportedOperationException("Unimplemented method 'engineGetCertificateAlias'");
	}

	@Override
	public void engineStore(OutputStream stream, char[] password)
	    throws IOException, NoSuchAlgorithmException, CertificateException {
		// TODO Auto-generated method stub
		throw new UnsupportedOperationException("Unimplemented method 'engineStore'");
	}

	@Override
	public void engineLoad(InputStream stream, char[] password)
	    throws IOException, NoSuchAlgorithmException, CertificateException {
	}
}
