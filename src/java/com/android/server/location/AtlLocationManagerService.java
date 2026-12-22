package com.android.server.location;

import android.location.Criteria;
import android.location.GeocoderParams;
import android.location.GnssCapabilities;
import android.location.IGeocodeListener;
import android.location.ILocationCallback;
import android.location.ILocationListener;
import android.location.ILocationManager;
import android.location.LocationManager;
import android.location.LocationRequest;
import android.location.provider.ProviderProperties;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.ICancellationSignal;
import android.os.PackageTagsList;
import android.os.RemoteException;
import java.util.Collections;
import java.util.List;

// The device has no position source. It has only the passive provider, as a TV with Android.
public final class AtlLocationManagerService extends ILocationManager.Default {
	private static final ProviderProperties PASSIVE = new ProviderProperties.Builder()
		.setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
		.setAccuracy(ProviderProperties.ACCURACY_COARSE)
		.build();

	private final Binder binder = new Binder();

	public AtlLocationManagerService() {
		binder.attachInterface(this, ILocationManager.Stub.DESCRIPTOR);
	}

	@Override
	public IBinder asBinder() {
		return binder;
	}

	@Override
	public ICancellationSignal getCurrentLocation(String provider, LocationRequest request, ILocationCallback callback, String packageName, String attributionTag, String listenerId) throws RemoteException {
		callback.onLocation(null);
		return CancellationSignal.createTransport();
	}

	@Override
	public void requestListenerFlush(String provider, ILocationListener listener, int requestCode) throws RemoteException {
		listener.onFlushComplete(requestCode);
	}

	@Override
	public void getFromLocation(double latitude, double longitude, int maxResults, GeocoderParams params, IGeocodeListener listener) throws RemoteException {
		listener.onResults(null, Collections.emptyList());
	}

	@Override
	public void getFromLocationName(String locationName, double lowerLeftLatitude, double lowerLeftLongitude, double upperRightLatitude, double upperRightLongitude, int maxResults, GeocoderParams params, IGeocodeListener listener) throws RemoteException {
		listener.onResults(null, Collections.emptyList());
	}

	@Override
	public GnssCapabilities getGnssCapabilities() {
		return new GnssCapabilities.Builder().build();
	}

	@Override
	public boolean hasProvider(String provider) {
		return LocationManager.PASSIVE_PROVIDER.equals(provider);
	}

	@Override
	public List<String> getAllProviders() {
		return Collections.singletonList(LocationManager.PASSIVE_PROVIDER);
	}

	// As in Android 12, the passive provider is in the list only without criteria.
	@Override
	public List<String> getProviders(Criteria criteria, boolean enabledOnly) {
		return criteria == null && !enabledOnly ? getAllProviders() : Collections.<String>emptyList();
	}

	@Override
	public ProviderProperties getProviderProperties(String provider) {
		return hasProvider(provider) ? PASSIVE : null;
	}

	@Override
	public List<String> getProviderPackages(String provider) {
		return Collections.emptyList();
	}

	@Override
	public String[] getBackgroundThrottlingWhitelist() {
		return new String[0];
	}

	@Override
	public PackageTagsList getIgnoreSettingsAllowlist() {
		return new PackageTagsList.Builder().build();
	}
}
