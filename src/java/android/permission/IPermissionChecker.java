package android.permission;

import android.content.AttributionSourceState;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

public interface IPermissionChecker extends IInterface {
	int PERMISSION_GRANTED = 0;
	int PERMISSION_SOFT_DENIED = 1;
	int PERMISSION_HARD_DENIED = 2;

	int checkPermission(String permission, AttributionSourceState attributionSource, String message, boolean forDataDelivery, boolean startDataDelivery, boolean fromDatasource, int attributedOp) throws RemoteException;
	void finishDataDelivery(int op, AttributionSourceState attributionSource, boolean fromDatasource) throws RemoteException;
	int checkOp(int op, AttributionSourceState attributionSource, String message, boolean forDataDelivery, boolean startDataDelivery) throws RemoteException;

	abstract class Stub {
		public static final String DESCRIPTOR = "android.permission.IPermissionChecker";

		public static IPermissionChecker asInterface(IBinder binder) {
			return binder == null ? null : (IPermissionChecker)binder.queryLocalInterface(DESCRIPTOR);
		}
	}
}
