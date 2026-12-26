package test.junit;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.system.Os;
import android.os.Parcel;
import android.test.InstrumentationTestCase;
import android.util.Base64;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.security.MessageDigest;

public class PackageSignatureTest extends InstrumentationTestCase {
	private PackageInfo info(int flags) throws Exception {
		return getInstrumentation().getTargetContext().getPackageManager().getPackageInfo(getInstrumentation().getTargetContext().getPackageName(), flags);
	}

	public void testPackageHasNoSignaturesWithoutTheFlag() throws Exception {
		assertNull(info(0).signatures);
	}

	public void testPackageGivesTheCertificateOfTheApk() throws Exception {
		assertEquals(1, info(PackageManager.GET_SIGNATURES).signatures.length);
		assertTrue(info(PackageManager.GET_SIGNATURES).signatures[0].toByteArray().length > 100);
	}

	public void testEachRequestGivesAnEqualSignature() throws Exception {
		PackageInfo first = info(PackageManager.GET_SIGNATURES), second = info(PackageManager.GET_SIGNATURES);
		assertEquals(first.signatures[0], second.signatures[0]);
	}

	public void testSigningInfoGivesTheSignerOnRequest() throws Exception {
		assertNull(info(0).signingInfo);
		assertNull(info(PackageManager.GET_SIGNATURES).signingInfo);
		SigningInfo signing = info(PackageManager.GET_SIGNING_CERTIFICATES).signingInfo;
		assertFalse(signing.hasMultipleSigners());
		assertFalse(signing.hasPastSigningCertificates());
		Signature signer = info(PackageManager.GET_SIGNATURES).signatures[0];
		assertEquals(1, signing.getApkContentsSigners().length);
		assertEquals(signer, signing.getApkContentsSigners()[0]);
		assertEquals(1, signing.getSigningCertificateHistory().length);
		assertEquals(signer, signing.getSigningCertificateHistory()[0]);
	}

	public void testSigningInfoKeepsItsValuesInAParcel() throws Exception {
		Parcel parcel = Parcel.obtain();
		info(PackageManager.GET_SIGNING_CERTIFICATES).signingInfo.writeToParcel(parcel, 0);
		parcel.setDataPosition(0);
		SigningInfo copy = SigningInfo.CREATOR.createFromParcel(parcel);
		parcel.recycle();
		assertEquals(info(PackageManager.GET_SIGNATURES).signatures[0], copy.getApkContentsSigners()[0]);
		assertNull(new SigningInfo().getApkContentsSigners());
	}

	public void testPackageIsCheckedAgainstACertificate() throws Exception {
		PackageManager manager = getInstrumentation().getTargetContext().getPackageManager();
		String name = getInstrumentation().getTargetContext().getPackageName();
		byte[] signer = info(PackageManager.GET_SIGNATURES).signatures[0].toByteArray();
		byte[] digest = MessageDigest.getInstance("SHA-256").digest(signer);
		assertTrue(manager.hasSigningCertificate(name, signer, PackageManager.CERT_INPUT_RAW_X509));
		assertTrue(manager.hasSigningCertificate(name, digest, PackageManager.CERT_INPUT_SHA256));
		assertFalse(manager.hasSigningCertificate(name, signer, PackageManager.CERT_INPUT_SHA256));
		assertFalse(manager.hasSigningCertificate("test.junit.missing", signer, PackageManager.CERT_INPUT_RAW_X509));
	}

	/** ATL runs an APK without odex files through a link, and the signers of the installer are next to the APK. */
	public void testAnApkBehindALinkHasTheSignersOfItsInstaller() throws Exception {
		Class<?> loadedApp;
		try {
			loadedApp = Class.forName("android.atl.AtlLoadedApp");
		} catch (ClassNotFoundException e) {
			return;
		}
		File apps = new File(getInstrumentation().getTargetContext().getCacheDir(), "installed"), links = new File(apps, "links");
		assertTrue(links.mkdirs());
		File apk = new File(apps, "app.apk"), link = new File(links, "app.apk");
		Files.copy(new File(getInstrumentation().getContext().getPackageCodePath()).toPath(), apk.toPath());
		byte[] certificate = {1, 2, 3};
		String signers = "{\"signers\":{\"certificates\":[\"" + Base64.encodeToString(certificate, Base64.NO_WRAP) + "\"],\"lineage\":[]}}";
		Files.write(new File(apps, "apk.json").toPath(), signers.getBytes("UTF-8"));
		Os.symlink(apk.getPath(), link.getPath());
		Object app = loadedApp.getMethod("loadForeign", String.class).invoke(null, link.getPath());
		Object pkg = loadedApp.getField("pkg").get(app);
		Method getSigningDetails = pkg.getClass().getDeclaredMethod("getSigningDetails");
		getSigningDetails.setAccessible(true);
		Object details = getSigningDetails.invoke(pkg);
		Signature[] signatures = (Signature[])details.getClass().getField("signatures").get(details);
		assertEquals(1, signatures.length);
		assertEquals(new Signature(certificate), signatures[0]);
	}
}
