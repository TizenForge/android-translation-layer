package android.net.nsd;

import android.util.Base64;
import android.util.Log;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/* DNS-SD with the mDNS daemon of the TV. Each operation has a thread, which calls the listener, as the callback thread
   of Android. */
public class NsdManager {
	private static final String TAG = "NsdManager";

	public static final String ACTION_NSD_STATE_CHANGED = "android.net.nsd.STATE_CHANGED";
	public static final String EXTRA_NSD_STATE = "nsd_state";
	public static final int NSD_STATE_DISABLED = 1;
	public static final int NSD_STATE_ENABLED = 2;
	public static final int PROTOCOL_DNS_SD = 1;
	public static final int FAILURE_INTERNAL_ERROR = 0;
	public static final int FAILURE_ALREADY_ACTIVE = 3;
	public static final int FAILURE_MAX_LIMIT = 4;

	private static final int POLL_MS = 250;
	private static final long RESOLVE_LIMIT_MS = 15000;

	public interface DiscoveryListener {
		void onStartDiscoveryFailed(String serviceType, int errorCode);
		void onStopDiscoveryFailed(String serviceType, int errorCode);
		void onDiscoveryStarted(String serviceType);
		void onDiscoveryStopped(String serviceType);
		void onServiceFound(NsdServiceInfo serviceInfo);
		void onServiceLost(NsdServiceInfo serviceInfo);
	}

	public interface RegistrationListener {
		void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode);
		void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode);
		void onServiceRegistered(NsdServiceInfo serviceInfo);
		void onServiceUnregistered(NsdServiceInfo serviceInfo);
	}

	public interface ResolveListener {
		void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode);
		void onServiceResolved(NsdServiceInfo serviceInfo);
	}

	private static native long native_browse(String type);
	private static native long native_resolve(String name, String type);
	private static native long native_register(String name, String type, int port, byte[] txt);
	private static native byte[] native_next(long operation, int timeoutMs);
	private static native void native_close(long operation);

	private final Map<Object, Operation> operations = new HashMap<>();

	private abstract class Operation extends Thread {
		final Object owner;
		volatile boolean stopped;

		Operation(Object listener) {
			super("NsdManager");
			setDaemon(true);
			this.owner = listener;
		}

		abstract long open();
		abstract void started();
		abstract void failed();
		// Gives false at the end of the operation.
		abstract boolean event(String[] fields, byte[] data);
		abstract void ended();

		boolean expired() {
			return false;
		}

		@Override
		public void run() {
			long operation = open();
			if (operation == 0) {
				remove(this);
				failed();
				return;
			}
			started();
			boolean failed = false;
			try {
				while (!stopped && !expired()) {
					byte[] data = native_next(operation, POLL_MS);
					if (data == null) {
						failed = true;
						break;
					}
					if (data.length == 0)
						continue;
					String[] fields = fields(data);
					if (fields[0].equals("error")) {
						Log.w(TAG, "DNS-SD error " + fields[1]);
						failed = true;
						break;
					}
					if (!event(fields, data))
						break;
				}
			} finally {
				native_close(operation);
				remove(this);
			}
			if (failed && !stopped)
				failed();
			else
				ended();
		}
	}

	// The fields before the first 3 NULs. A resolve keeps the TXT record after them.
	private static String[] fields(byte[] data) {
		String[] fields = {"", "", "", ""};
		int start = 0;
		for (int i = 0; i < fields.length && start < data.length; i++) {
			int end = start;
			while (end < data.length && data[end] != 0)
				end++;
			fields[i] = new String(data, start, end - start, StandardCharsets.UTF_8);
			start = end + 1;
			if (i == 2) {
				fields[3] = String.valueOf(start);
				break;
			}
		}
		return fields;
	}

	private void add(Object listener, Operation operation) {
		if (listener == null)
			throw new IllegalArgumentException("listener cannot be null");
		synchronized (operations) {
			if (operations.containsKey(listener))
				throw new IllegalArgumentException("listener already in use");
			operations.put(listener, operation);
		}
		operation.start();
	}

	private void remove(Operation operation) {
		synchronized (operations) {
			if (operations.get(operation.owner) == operation)
				operations.remove(operation.owner);
		}
	}

	private Operation stop(Object listener) {
		if (listener == null)
			throw new IllegalArgumentException("listener cannot be null");
		synchronized (operations) {
			Operation operation = operations.get(listener);
			if (operation == null)
				throw new IllegalArgumentException("listener not registered");
			operation.stopped = true;
			return operation;
		}
	}

	private static void checkProtocol(int protocolType) {
		if (protocolType != PROTOCOL_DNS_SD)
			throw new IllegalArgumentException("Unsupported protocol");
	}

	public void discoverServices(String serviceType, int protocolType, DiscoveryListener listener) {
		if (serviceType == null || serviceType.isEmpty())
			throw new IllegalArgumentException("Service type cannot be empty");
		checkProtocol(protocolType);
		add(listener, new Operation(listener) {
			@Override
			long open() {
				return native_browse(serviceType);
			}

			@Override
			void started() {
				listener.onDiscoveryStarted(serviceType);
			}

			@Override
			void failed() {
				listener.onStartDiscoveryFailed(serviceType, FAILURE_INTERNAL_ERROR);
			}

			@Override
			boolean event(String[] fields, byte[] data) {
				NsdServiceInfo info = new NsdServiceInfo(fields[1], fields[2]);
				if (fields[0].equals("found"))
					listener.onServiceFound(info);
				else if (fields[0].equals("lost"))
					listener.onServiceLost(info);
				return true;
			}

			@Override
			void ended() {
				listener.onDiscoveryStopped(serviceType);
			}
		});
	}

	public void stopServiceDiscovery(DiscoveryListener listener) {
		stop(listener);
	}

	public void registerService(NsdServiceInfo serviceInfo, int protocolType, RegistrationListener listener) {
		if (serviceInfo == null || serviceInfo.getServiceName() == null || serviceInfo.getServiceType() == null)
			throw new IllegalArgumentException("Service name or type cannot be empty");
		if (serviceInfo.getPort() <= 0 || serviceInfo.getPort() > 0xffff)
			throw new IllegalArgumentException("Invalid port number");
		checkProtocol(protocolType);
		byte[] txt = serviceInfo.getTxtRecord();
		add(listener, new Operation(listener) {
			@Override
			long open() {
				return native_register(serviceInfo.getServiceName(), serviceInfo.getServiceType(), serviceInfo.getPort(), txt);
			}

			@Override
			void started() {}

			@Override
			void failed() {
				listener.onRegistrationFailed(serviceInfo, FAILURE_INTERNAL_ERROR);
			}

			@Override
			boolean event(String[] fields, byte[] data) {
				if (fields[0].equals("registered")) {
					serviceInfo.setServiceName(fields[1]);
					listener.onServiceRegistered(serviceInfo);
				}
				return true;
			}

			@Override
			void ended() {
				listener.onServiceUnregistered(serviceInfo);
			}
		});
	}

	public void unregisterService(RegistrationListener listener) {
		stop(listener);
	}

	public void resolveService(NsdServiceInfo serviceInfo, ResolveListener listener) {
		if (serviceInfo == null || serviceInfo.getServiceName() == null || serviceInfo.getServiceType() == null)
			throw new IllegalArgumentException("Service name or type cannot be empty");
		if (listener == null)
			throw new IllegalArgumentException("listener cannot be null");
		long end = System.currentTimeMillis() + RESOLVE_LIMIT_MS;
		Operation resolve = new Operation(listener) {
			private boolean resolved;

			@Override
			long open() {
				return native_resolve(serviceInfo.getServiceName(), serviceInfo.getServiceType());
			}

			@Override
			boolean expired() {
				return System.currentTimeMillis() > end;
			}

			@Override
			void started() {}

			@Override
			void failed() {
				listener.onResolveFailed(serviceInfo, FAILURE_INTERNAL_ERROR);
			}

			@Override
			boolean event(String[] fields, byte[] data) {
				if (!fields[0].equals("resolved"))
					return true;
				try {
					serviceInfo.setHost(InetAddress.getByName(fields[1]));
					serviceInfo.setPort(Integer.parseInt(fields[2]));
					byte[] txt = Arrays.copyOfRange(data, Integer.parseInt(fields[3]), data.length);
					if (txt.length > 0)
						serviceInfo.setTxtRecords(Base64.encodeToString(txt, Base64.DEFAULT));
					resolved = true;
				} catch (Exception e) {
					Log.w(TAG, "resolve: " + e);
				}
				return false;
			}

			@Override
			void ended() {
				if (resolved)
					listener.onServiceResolved(serviceInfo);
				else
					listener.onResolveFailed(serviceInfo, FAILURE_INTERNAL_ERROR);
			}
		};
		synchronized (operations) {
			if (operations.containsKey(listener)) {
				listener.onResolveFailed(serviceInfo, FAILURE_ALREADY_ACTIVE);
				return;
			}
			operations.put(listener, resolve);
		}
		resolve.start();
	}
}
