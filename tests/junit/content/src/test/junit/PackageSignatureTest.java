package test.junit;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Parcel;
import android.test.InstrumentationTestCase;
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
}
