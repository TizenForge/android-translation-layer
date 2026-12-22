package test.junit;

import android.accounts.AbstractAccountAuthenticator;
import android.accounts.Account;
import android.accounts.AccountAuthenticatorResponse;
import android.accounts.AccountManager;
import android.accounts.AuthenticatorException;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.test.InstrumentationTestCase;

public class AccountManagerTest extends InstrumentationTestCase {
	private static final Account ACCOUNT = new Account("user", "test.junit.account");

	// Android adds an account only for the app of its authenticator. ATL does not bind it.
	public static class AuthenticatorService extends Service {
		@Override
		public IBinder onBind(Intent intent) {
			return new Authenticator(this).getIBinder();
		}
	}

	static class Authenticator extends AbstractAccountAuthenticator {
		Authenticator(Context context) {
			super(context);
		}

		private static Bundle unsupported() {
			Bundle result = new Bundle();
			result.putInt(AccountManager.KEY_ERROR_CODE, AccountManager.ERROR_CODE_BAD_REQUEST);
			result.putString(AccountManager.KEY_ERROR_MESSAGE, "no token");
			return result;
		}

		@Override
		public Bundle editProperties(AccountAuthenticatorResponse response, String accountType) {
			return unsupported();
		}

		@Override
		public Bundle addAccount(AccountAuthenticatorResponse response, String accountType, String authTokenType, String[] features, Bundle options) {
			return unsupported();
		}

		@Override
		public Bundle confirmCredentials(AccountAuthenticatorResponse response, Account account, Bundle options) {
			return unsupported();
		}

		@Override
		public Bundle getAuthToken(AccountAuthenticatorResponse response, Account account, String authTokenType, Bundle options) {
			return unsupported();
		}

		@Override
		public String getAuthTokenLabel(String authTokenType) {
			return null;
		}

		@Override
		public Bundle updateCredentials(AccountAuthenticatorResponse response, Account account, String authTokenType, Bundle options) {
			return unsupported();
		}

		@Override
		public Bundle hasFeatures(AccountAuthenticatorResponse response, Account account, String[] features) {
			Bundle result = new Bundle();
			result.putBoolean(AccountManager.KEY_BOOLEAN_RESULT, features.length == 0);
			return result;
		}
	}

	private AccountManager accounts() {
		return AccountManager.get(getInstrumentation().getTargetContext());
	}

	@Override
	protected void tearDown() throws Exception {
		accounts().removeAccount(ACCOUNT, null, null).getResult();
		super.tearDown();
	}

	public void testAuthTokenComesFromTheStore() throws Exception {
		assertTrue(accounts().addAccountExplicitly(ACCOUNT, "secret", null));
		try {
			accounts().getAuthToken(ACCOUNT, "scope", null, false, null, null).getResult();
			fail("a missing token must throw");
		} catch (AuthenticatorException expected) {
		}
		accounts().setAuthToken(ACCOUNT, "scope", "token");
		Bundle result = accounts().getAuthToken(ACCOUNT, "scope", null, false, null, null).getResult();
		assertEquals("token", result.getString(AccountManager.KEY_AUTHTOKEN));
		assertEquals(ACCOUNT.name, result.getString(AccountManager.KEY_ACCOUNT_NAME));
		assertEquals(ACCOUNT.type, result.getString(AccountManager.KEY_ACCOUNT_TYPE));
		assertEquals("token", accounts().blockingGetAuthToken(ACCOUNT, "scope", false));
		accounts().invalidateAuthToken(ACCOUNT.type, "token");
		assertNull(accounts().peekAuthToken(ACCOUNT, "scope"));
	}

	public void testAccountsWithoutFeaturesAreListed() throws Exception {
		assertTrue(accounts().addAccountExplicitly(ACCOUNT, null, null));
		assertEquals(1, accounts().getAccountsByTypeAndFeatures(ACCOUNT.type, null, null, null).getResult().length);
		assertEquals(0, accounts().getAccountsByTypeAndFeatures(ACCOUNT.type, new String[] {"x"}, null, null).getResult().length);
	}
}
