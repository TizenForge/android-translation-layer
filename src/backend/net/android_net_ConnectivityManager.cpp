#include <ifaddrs.h>
#include <net/if.h>

#include "backend.h"

EXPORT jboolean Java_android_net_ConnectivityManager_nativeGetNetworkAvailable(JNIEnv *, jobject)
{
	ifaddrs *list = nullptr;
	if (getifaddrs(&list) != 0)
		return JNI_FALSE;
	bool up = false;
	for (ifaddrs *a = list; a && !up; a = a->ifa_next)
		up = a->ifa_addr && (a->ifa_flags & IFF_UP) && (a->ifa_flags & IFF_RUNNING) && !(a->ifa_flags & IFF_LOOPBACK);
	freeifaddrs(list);
	return up;
}
