package android.accounts;

import android.app.Activity;
import android.content.Context;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/*
 * The accounts live in a file of the app data. The TV runs one app in a process, and no other app of the TV reads
 * Android accounts, so each app has its own accounts.
 */
public class AccountManager {

	/**
	 * Account is always visible to given application and only authenticator can revoke visibility.
	 */
	public static final int VISIBILITY_VISIBLE = 1;

	/**
	 * Account is visible to given application, but user can revoke visibility.
	 */
	public static final int VISIBILITY_USER_MANAGED_VISIBLE = 2;

	/**
	 * Account is not visible to given application and only authenticator can grant visibility.
	 */
	public static final int VISIBILITY_NOT_VISIBLE = 3;


	public static final int ERROR_CODE_REMOTE_EXCEPTION = 1;
	public static final int ERROR_CODE_NETWORK_ERROR = 3;
	public static final int ERROR_CODE_CANCELED = 4;
	public static final int ERROR_CODE_INVALID_RESPONSE = 5;
	public static final int ERROR_CODE_UNSUPPORTED_OPERATION = 6;
	public static final int ERROR_CODE_BAD_ARGUMENTS = 7;
	public static final int ERROR_CODE_BAD_REQUEST = 8;
	public static final int ERROR_CODE_BAD_AUTHENTICATION = 9;
	public static final int ERROR_CODE_USER_RESTRICTED = 100;
	public static final int ERROR_CODE_MANAGEMENT_DISABLED_FOR_ACCOUNT_TYPE = 101;
	public static final String KEY_ACCOUNT_NAME = "authAccount";
	public static final String KEY_ACCOUNT_TYPE = "accountType";
	public static final String KEY_ACCOUNT_ACCESS_ID = "accountAccessId";
	public static final String KEY_AUTHTOKEN = "authtoken";
	public static final String KEY_INTENT = "intent";
	public static final String KEY_PASSWORD = "password";
	public static final String KEY_ACCOUNTS = "accounts";
	public static final String KEY_ACCOUNT_AUTHENTICATOR_RESPONSE = "accountAuthenticatorResponse";
	public static final String KEY_ACCOUNT_MANAGER_RESPONSE = "accountManagerResponse";
	public static final String KEY_AUTHENTICATOR_TYPES = "authenticator_types";
	public static final String KEY_AUTH_FAILED_MESSAGE = "authFailedMessage";
	public static final String KEY_AUTH_TOKEN_LABEL = "authTokenLabelKey";
	public static final String KEY_BOOLEAN_RESULT = "booleanResult";
	public static final String KEY_ERROR_CODE = "errorCode";
	public static final String KEY_ERROR_MESSAGE = "errorMessage";
	public static final String KEY_USERDATA = "userdata";
	public static final String KEY_LAST_AUTHENTICATED_TIME = "lastAuthenticatedTime";
	public static final String KEY_CALLER_UID = "callerUid";
	public static final String KEY_CALLER_PID = "callerPid";
	public static final String KEY_ANDROID_PACKAGE_NAME = "androidPackageName";
	public static final String KEY_NOTIFY_ON_FAILURE = "notifyOnAuthFailure";
	public static final String KEY_ACCOUNT_SESSION_BUNDLE = "accountSessionBundle";
	public static final String KEY_ACCOUNT_STATUS_TOKEN = "accountStatusToken";

	private static final AccountManager instance = new AccountManager();

	public static AccountManager get(Context context) {
		return instance;
	}

	public Account[] getAccounts() {
		return getAccountsByType(null);
	}

	public Account[] getAccountsByType(String type) {
		ArrayList<Account> accounts = new ArrayList<>();
		String[] list = nativeListAccounts().split("\n");
		for (int i = 0; i + 1 < list.length; i += 2) {
			if (type == null || type.equals(list[i]))
				accounts.add(new Account(list[i + 1], list[i]));
		}
		return accounts.toArray(new Account[0]);
	}

	public Account[] getAccountsByTypeForPackage(String type, String packageName) {
		return getAccountsByType(type);
	}

	public int getAccountVisibility(Account account, String packageName) {
		return VISIBILITY_VISIBLE;
	}

	public boolean addAccountExplicitly(Account account, String password, Bundle extras) {
		if (nativeGet(account.type, account.name, "account") != null)
			return false;
		if (!nativeSet(account.type, account.name, "account", ""))
			return false;
		setPassword(account, password);
		if (extras != null) {
			for (String key : extras.keySet())
				setUserData(account, key, extras.getString(key));
		}
		return true;
	}

	/**
	 * Removes an account from the AccountManager.  Does nothing if the account
	 * does not exist.  Does not delete the account from the server.
	 * The authenticator may have its own policies preventing account
	 * deletion, in which case the account will not be deleted.
	 *
	 * <p>This method requires the caller to have a signature match with the
	 * authenticator that manages the specified account.
	 *
	 * <p><b>NOTE:</b> If targeting your app to work on API level 22 and before,
	 * MANAGE_ACCOUNTS permission is needed for those platforms. See docs for
	 * this function in API level 22.
	 *
	 * @param account The {@link Account} to remove
	 * @param callback Callback to invoke when the request completes,
	 *     null for no callback
	 * @param handler {@link Handler} identifying the callback thread,
	 *     null for the main thread
	 * @return An {@link AccountManagerFuture} which resolves to a Boolean,
	 *     true if the account has been successfully removed
	 */
	public AccountManagerFuture<Boolean> removeAccount(Account account, AccountManagerCallback<Boolean> callback, Handler handler) {
		// no lambda here, dx can't handle invokedynamic for our min sdk version
		return runAsync(new Callable<Boolean>() {
			@Override
			public Boolean call() {
				return nativeRemove(account.type, account.name);
			}
		}, callback, handler);
	}

	public AccountManagerFuture<Bundle> removeAccount(Account account, Activity activity, AccountManagerCallback<Bundle> callback, Handler handler) {
		return runAsync(new Callable<Bundle>() {
			@Override
			public Bundle call() {
				Bundle result = new Bundle();
				result.putBoolean(KEY_BOOLEAN_RESULT, nativeRemove(account.type, account.name));
				return result;
			}
		}, callback, handler);
	}

	// ATL does not bind an authenticator, so the request ends as on Android for an account type without one.
	public AccountManagerFuture<Bundle> addAccount(String accountType, String authTokenType, String[] requiredFeatures, Bundle addAccountOptions,
	                                               Activity activity, AccountManagerCallback<Bundle> callback, Handler handler) {
		return runAsync(new Callable<Bundle>() {
			@Override
			public Bundle call() throws Exception {
				throw new AuthenticatorException("bind failure");
			}
		}, callback, handler);
	}

	/** @hide */
	public static Bundle sanitizeResult(Bundle result) {
		if (result == null || !result.containsKey(KEY_AUTHTOKEN) || TextUtils.isEmpty(result.getString(KEY_AUTHTOKEN)))
			return result;
		Bundle copy = new Bundle(result);
		copy.putString(KEY_AUTHTOKEN, "<omitted for logging purposes>");
		return copy;
	}

	/*
	 * Runs work off the calling thread like AOSP does, so native keyring calls don't block the UI.
	 * The callback is invoked on the handler's thread (main thread if null) once the work is done.
	 */
	private static <V> AccountManagerFuture<V> runAsync(Callable<V> work, final AccountManagerCallback<V> callback, final Handler handler) {
		class Future extends FutureTask<V> implements AccountManagerFuture<V> {
			Future() {
				super(work);
			}

			@Override
			protected void done() {
				if (callback == null)
					return;
				(handler != null ? handler : new Handler(Looper.getMainLooper())).post(new Runnable() {
					@Override
					public void run() {
						callback.run(Future.this);
					}
				});
			}

			public V getResult() throws OperationCanceledException, java.io.IOException, AuthenticatorException {
				try {
					return get();
				} catch (InterruptedException e) {
					throw new OperationCanceledException(e);
				} catch (ExecutionException e) {
					throw unwrap(e);
				}
			}

			public V getResult(long timeout, TimeUnit unit) throws OperationCanceledException, java.io.IOException, AuthenticatorException {
				try {
					return get(timeout, unit);
				} catch (InterruptedException | TimeoutException e) {
					throw new OperationCanceledException(e);
				} catch (ExecutionException e) {
					throw unwrap(e);
				}
			}
		}
		Future future = new Future();
		AsyncTask.THREAD_POOL_EXECUTOR.execute(future);
		return future;
	}

	public String getPassword(Account account) {
		return nativeGet(account.type, account.name, "password");
	}

	public void setPassword(Account account, String password) {
		nativeSet(account.type, account.name, "password", password);
	}

	public String getUserData(Account account, String key) {
		return nativeGet(account.type, account.name, "userdata:" + key);
	}

	public void setUserData(Account account, String key, String value) {
		nativeSet(account.type, account.name, "userdata:" + key, value);
	}

	public String peekAuthToken(Account account, String authTokenType) {
		return nativeGet(account.type, account.name, "authtoken:" + authTokenType);
	}

	public void setAuthToken(Account account, String authTokenType, String authToken) {
		nativeSet(account.type, account.name, "authtoken:" + authTokenType, authToken);
	}

	public boolean setAccountVisibility(Account account, String packageName, int visibility) {
		return true;
	}

	public void addOnAccountsUpdatedListener(final OnAccountsUpdateListener listener,
	                                         Handler handler, boolean updateImmediately, String[] accountTypes) {
	}

	public void removeOnAccountsUpdatedListener(OnAccountsUpdateListener listener) {
	}

	public Map<Account, Integer> getAccountsAndVisibilityForPackage(String packageName,
	                                                                String accountType) {
		HashMap<Account, Integer> result = new HashMap<Account, Integer>();
		Account[] accounts = getAccounts();
		for (Account acc : accounts) {
			result.put(acc, VISIBILITY_VISIBLE);
		}
		return result;
	}

	public AccountManagerFuture<Boolean> hasFeatures(Account account, String[] features, AccountManagerCallback<Boolean> callback, Handler handler) {
		return runAsync(new Callable<Boolean>() {
			@Override
			public Boolean call() throws Exception {
				return false;
			}
		}, callback, handler);
	}

	private static AuthenticatorException unwrap(ExecutionException e) throws java.io.IOException {
		Throwable cause = e.getCause();
		if (cause instanceof AuthenticatorException)
			return (AuthenticatorException)cause;
		if (cause instanceof java.io.IOException)
			throw (java.io.IOException)cause;
		if (cause instanceof RuntimeException)
			throw (RuntimeException)cause;
		return new AuthenticatorException(cause);
	}

	private static java.util.Properties sStore;

	private static java.io.File storeFile() {
		return new java.io.File(android.atl.AtlLoadedApp.getPrimaryApplication().getApplication().getDataDir(), "atl_accounts.properties");
	}

	private static java.util.Properties store() {
		if (sStore == null) {
			sStore = new java.util.Properties();
			java.io.File file = storeFile();
			if (file.isFile()) {
				try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
					sStore.load(in);
				} catch (java.io.IOException e) {
					android.util.Slog.w("AccountManager", "Cannot read the accounts", e);
				}
			}
		}
		return sStore;
	}

	private static boolean save() {
		java.io.File file = storeFile();
		java.io.File temporary = new java.io.File(file.getPath() + ".new");
		try (java.io.FileOutputStream out = new java.io.FileOutputStream(temporary)) {
			store().store(out, null);
			out.getFD().sync();
		} catch (java.io.IOException e) {
			android.util.Slog.w("AccountManager", "Cannot write the accounts", e);
			return false;
		}
		return temporary.renameTo(file);
	}

	private static String entry(String type, String name, String key) {
		return type + "\u0000" + name + "\u0000" + key;
	}

	private static synchronized String nativeGet(String type, String name, String key) {
		return store().getProperty(entry(type, name, key));
	}

	// value == null removes the entry, returns false when the file cannot be written
	private static synchronized boolean nativeSet(String type, String name, String key, String value) {
		if (value == null)
			store().remove(entry(type, name, key));
		else
			store().setProperty(entry(type, name, key), value);
		return save();
	}

	// returns false if the account does not exist or the file cannot be written
	private static synchronized boolean nativeRemove(String type, String name) {
		if (store().getProperty(entry(type, name, "account")) == null)
			return false;
		String prefix = type + "\u0000" + name + "\u0000";
		for (java.util.Iterator<Object> keys = store().keySet().iterator(); keys.hasNext();) {
			if (((String)keys.next()).startsWith(prefix))
				keys.remove();
		}
		return save();
	}

	// returns "type\nname\n" for every account
	private static synchronized String nativeListAccounts() {
		StringBuilder list = new StringBuilder();
		for (String key : store().stringPropertyNames()) {
			String[] parts = key.split("\u0000", -1);
			if (parts.length == 3 && parts[2].equals("account"))
				list.append(parts[0]).append('\n').append(parts[1]).append('\n');
		}
		return list.toString();
	}

	public AccountManagerFuture<Account[]> getAccountsByTypeAndFeatures(final String type, final String[] features, AccountManagerCallback<Account[]> callback, Handler handler) {
		return runAsync(new Callable<Account[]>() {
			@Override
			public Account[] call() {
				// no authenticator reports features, as in hasFeatures
				return features == null || features.length == 0 ? getAccountsByType(type) : new Account[0];
			}
		}, callback, handler);
	}

	/*
	 * No authenticator runs here, so only a token that the app has set with setAuthToken resolves. Android
	 * reports a missing authenticator with an AuthenticatorException from getResult.
	 */
	private AccountManagerFuture<Bundle> authToken(final Account account, final String authTokenType, AccountManagerCallback<Bundle> callback, Handler handler) {
		return runAsync(new Callable<Bundle>() {
			@Override
			public Bundle call() throws AuthenticatorException {
				String token = peekAuthToken(account, authTokenType);
				if (token == null)
					throw new AuthenticatorException("no authenticator for " + account.type);
				Bundle result = new Bundle();
				result.putString(KEY_ACCOUNT_NAME, account.name);
				result.putString(KEY_ACCOUNT_TYPE, account.type);
				result.putString(KEY_AUTHTOKEN, token);
				return result;
			}
		}, callback, handler);
	}

	public AccountManagerFuture<Bundle> getAuthToken(Account account, String authTokenType, Bundle options, boolean notifyAuthFailure, AccountManagerCallback<Bundle> callback, Handler handler) {
		return authToken(account, authTokenType, callback, handler);
	}

	public AccountManagerFuture<Bundle> getAuthToken(Account account, String authTokenType, boolean notifyAuthFailure, AccountManagerCallback<Bundle> callback, Handler handler) {
		return authToken(account, authTokenType, callback, handler);
	}

	public AccountManagerFuture<Bundle> getAuthToken(Account account, String authTokenType, Bundle options, android.app.Activity activity, AccountManagerCallback<Bundle> callback, Handler handler) {
		return authToken(account, authTokenType, callback, handler);
	}

	public AccountManagerFuture<Bundle> getAuthTokenByFeatures(final String accountType, final String authTokenType, final String[] features, android.app.Activity activity, Bundle addAccountOptions, Bundle getAuthTokenOptions, AccountManagerCallback<Bundle> callback, Handler handler) {
		Account[] accounts = features == null || features.length == 0 ? getAccountsByType(accountType) : new Account[0];
		if (accounts.length == 1)
			return authToken(accounts[0], authTokenType, callback, handler);
		return runAsync(new Callable<Bundle>() {
			@Override
			public Bundle call() throws AuthenticatorException {
				throw new AuthenticatorException("no authenticator for " + accountType);
			}
		}, callback, handler);
	}

	public String blockingGetAuthToken(Account account, String authTokenType, boolean notifyAuthFailure) throws OperationCanceledException, java.io.IOException, AuthenticatorException {
		String token = peekAuthToken(account, authTokenType);
		if (token == null)
			throw new AuthenticatorException("no authenticator for " + account.type);
		return token;
	}

	public void invalidateAuthToken(String accountType, String authToken) {
		if (authToken == null)
			return;
		for (Account account : getAccountsByType(accountType)) {
			String prefix = accountType + "\u0000" + account.name + "\u0000authtoken:";
			synchronized (AccountManager.class) {
				for (String key : store().stringPropertyNames()) {
					if (key.startsWith(prefix) && authToken.equals(store().getProperty(key)))
						nativeSet(accountType, account.name, key.substring(prefix.length() - "authtoken:".length()), null);
				}
			}
		}
	}

}
