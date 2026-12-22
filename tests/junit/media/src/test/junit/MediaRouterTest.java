package test.junit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.media.MediaRoute2Info;
import android.media.MediaRouter;
import android.media.MediaRouter2;
import android.media.RouteDiscoveryPreference;
import android.os.Handler;
import android.os.Looper;
import android.test.InstrumentationTestCase;
import java.util.Collections;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

public class MediaRouterTest extends InstrumentationTestCase {
	private static final String VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION";

	private Context context;
	private AudioManager audio;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		context = getInstrumentation().getTargetContext();
		audio = (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
	}

	public void testVolumeChangeSendsABroadcast() throws Exception {
		final BlockingQueue<int[]> changes = new ArrayBlockingQueue<int[]>(16);
		BroadcastReceiver receiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				if (intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) == AudioManager.STREAM_MUSIC)
					changes.offer(new int[] {intent.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1),
					                         intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1)});
			}
		};
		int before = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
		audio.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0);
		context.registerReceiver(receiver, new IntentFilter(VOLUME_CHANGED));
		try {
			audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0);
			int[] change;
			do {
				change = changes.poll(5, TimeUnit.SECONDS);
				assertNotNull("no broadcast", change);
			} while (change[1] != 5);
			assertEquals(3, change[0]);
		} finally {
			context.unregisterReceiver(receiver);
			audio.setStreamVolume(AudioManager.STREAM_MUSIC, before, 0);
		}
	}

	private interface RouterCheck {
		void run(MediaRouter router);
	}

	private void onMainThread(final RouterCheck check) {
		final Throwable[] failure = new Throwable[1];
		getInstrumentation().runOnMainSync(new Runnable() {
			@Override
			public void run() {
				try {
					check.run((MediaRouter)context.getSystemService(Context.MEDIA_ROUTER_SERVICE));
				} catch (Throwable t) {
					failure[0] = t;
				}
			}
		});
		if (failure[0] != null)
			throw new AssertionError(failure[0]);
	}

	public void testDefaultRouteIsSelected() {
		onMainThread(new RouterCheck() {
			@Override
			public void run(MediaRouter router) {
				MediaRouter.RouteInfo route = router.getDefaultRoute();
				assertSame(route, router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO));
				assertSame(route, router.getRouteAt(0));
				assertTrue((route.getSupportedTypes() & MediaRouter.ROUTE_TYPE_LIVE_AUDIO) != 0);
				assertEquals(MediaRouter.RouteInfo.PLAYBACK_TYPE_LOCAL, route.getPlaybackType());
				assertEquals(AudioManager.STREAM_MUSIC, route.getPlaybackStream());
				assertEquals(audio.getStreamVolume(AudioManager.STREAM_MUSIC), route.getVolume());
				assertEquals(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), route.getVolumeMax());
				assertTrue(route.isEnabled());
				assertTrue(route.getName().length() > 0);
			}
		});
	}

	public void testUserRouteReportsToTheCallback() {
		onMainThread(new RouterCheck() {
			@Override
			public void run(MediaRouter router) {
				final StringBuilder calls = new StringBuilder();
				MediaRouter.SimpleCallback callback = new MediaRouter.SimpleCallback() {
					@Override
					public void onRouteAdded(MediaRouter router, MediaRouter.RouteInfo info) {
						calls.append("added ").append(info.getName()).append(' ');
					}

					@Override
					public void onRouteSelected(MediaRouter router, int type, MediaRouter.RouteInfo info) {
						if (info.getSupportedTypes() == MediaRouter.ROUTE_TYPE_USER)
							calls.append("selected ");
					}

					@Override
					public void onRouteUnselected(MediaRouter router, int type, MediaRouter.RouteInfo info) {
						if (info.getSupportedTypes() == MediaRouter.ROUTE_TYPE_USER)
							calls.append("unselected ");
					}

					@Override
					public void onRouteRemoved(MediaRouter router, MediaRouter.RouteInfo info) {
						calls.append("removed");
					}
				};
				MediaRouter.RouteCategory category = router.createRouteCategory("devices", false);
				MediaRouter.UserRouteInfo route = router.createUserRoute(category);
				route.setName("lamp");
				router.addCallback(MediaRouter.ROUTE_TYPE_USER, callback, MediaRouter.CALLBACK_FLAG_UNFILTERED_EVENTS);
				router.addUserRoute(route);
				router.selectRoute(MediaRouter.ROUTE_TYPE_USER, route);
				assertSame(route, router.getSelectedRoute(MediaRouter.ROUTE_TYPE_USER));
				router.removeUserRoute(route);
				router.removeCallback(callback);
				assertEquals("added lamp selected unselected removed", calls.toString());
			}
		});
	}

	public void testRouter2HasASystemRoute() throws Exception {
		MediaRouter2 router = MediaRouter2.getInstance(context);
		assertSame(router, MediaRouter2.getInstance(context));
		final Handler handler = new Handler(Looper.getMainLooper());
		Executor executor = new Executor() {
			@Override
			public void execute(Runnable command) {
				handler.post(command);
			}
		};
		MediaRouter2.RouteCallback callback = new MediaRouter2.RouteCallback() {};
		router.registerRouteCallback(executor, callback,
		                             new RouteDiscoveryPreference.Builder(Collections.singletonList(MediaRoute2Info.FEATURE_LIVE_AUDIO), false).build());
		try {
			assertEquals(1, router.getRoutes().size());
			MediaRoute2Info route = router.getRoutes().get(0);
			assertTrue(route.isSystemRoute());
			assertTrue(route.getFeatures().contains(MediaRoute2Info.FEATURE_LIVE_AUDIO));
			assertEquals(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), route.getVolumeMax());
			MediaRouter2.RoutingController system = router.getSystemController();
			assertEquals(1, router.getControllers().size());
			assertEquals(route.getId(), system.getSelectedRoutes().get(0).getId());
			assertFalse(system.isReleased());
		} finally {
			router.unregisterRouteCallback(callback);
		}
	}
}
