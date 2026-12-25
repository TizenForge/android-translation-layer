package test.probe;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.accounts.AccountManager;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.BatteryState;
import android.location.LocationManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaRecorder;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Display;
import android.view.InputDevice;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.CaptioningManager;
import java.io.File;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.crypto.KeyGenerator;

/**
 * Logs the values of the Android APIs that ATL takes from the TV, one line each:
 * "atlprobe: <name> = <value>", then "| expect <value>" when the value is known, and "| person" when the check needs a
 * person or a device. The second run checks the state that the first run stored.
 */
public class ProbeActivity extends Activity {
	private static final String KEY_ALIAS = "atlprobe";
	private static final String CHANNEL_ID = "atlprobe";

	private final CountDownLatch surfaceReady = new CountDownLatch(1);
	private volatile Surface surface;

	private static void line(String name, Object value, String expect) {
		System.out.println("atlprobe: " + name + " = " + value + (expect == null ? "" : " | " + expect));
	}

	private static void line(String name, Object value) {
		line(name, value, null);
	}

	private interface Check {
		void run() throws Exception;
	}

	private static void check(String name, Check check) {
		try {
			check.run();
		} catch (Throwable e) {
			line(name, "exception " + e);
		}
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		final Display display = getWindowManager().getDefaultDisplay();
		SurfaceView view = new SurfaceView(this);
		view.getHolder().addCallback(new SurfaceHolder.Callback() {
			@Override
			public void surfaceCreated(SurfaceHolder holder) {
				surface = holder.getSurface();
				surfaceReady.countDown();
			}
			@Override
			public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}
			@Override
			public void surfaceDestroyed(SurfaceHolder holder) {}
		});
		setContentView(view);
		new Thread("atlprobe") {
			@Override
			public void run() {
				probe(display);
				line("done", true);
				new Handler(Looper.getMainLooper()).post(new Runnable() {
					@Override
					public void run() {
						finish();
					}
				});
			}
		}.start();
	}

	private void probe(final Display display) {
		final Context context = getApplicationContext();
		check("build", new Check() {
			public void run() {
				line("build.manufacturer", Build.MANUFACTURER, "expect samsung");
				line("build.brand", Build.BRAND, "expect samsung");
				line("build.model", Build.MODEL, "expect the model name of the TV");
				line("build.device", Build.DEVICE, "expect the model name of the TV");
				line("build.hardware", Build.HARDWARE, "expect the processor of the TV");
				line("build.id", Build.ID, "expect the Tizen build id");
				line("build.display", Build.DISPLAY, "expect the Tizen build string");
				line("build.abi", Build.SUPPORTED_ABIS[0], "expect armeabi-v7a");
			}
		});
		check("features", new Check() {
			public void run() {
				PackageManager pm = context.getPackageManager();
				String[][] features = {
					{PackageManager.FEATURE_LEANBACK, "expect true"},
					{PackageManager.FEATURE_TELEVISION, "expect true"},
					{PackageManager.FEATURE_GAMEPAD, "expect true"},
					{PackageManager.FEATURE_TOUCHSCREEN, "expect false"},
					{PackageManager.FEATURE_WIFI, "expect true"},
					{"android.hardware.ethernet", "expect true when the TV has an Ethernet port"},
					{PackageManager.FEATURE_BLUETOOTH, "expect true"},
					{PackageManager.FEATURE_BLUETOOTH_LE, "expect true"},
					{PackageManager.FEATURE_MICROPHONE, "expect true when the TV has a microphone"},
					{PackageManager.FEATURE_USB_HOST, "expect false, because UsbManager gives no devices"},
					{PackageManager.FEATURE_CAMERA_ANY, "expect false without a camera"},
				};
				for (String[] feature : features)
					line("feature " + feature[0], pm.hasSystemFeature(feature[0]), feature[1]);
				ActivityManager am = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
				line("gles.version", am.getDeviceConfigurationInfo().getGlEsVersion(), "expect the newest opengles.version feature key of the TV, 3.2 on the S90C");
			}
		});
		check("settings", new Check() {
			public void run() {
				String id = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
				line("settings.android_id", id, "expect 16 hex digits, the same in each run");
				line("settings.device_name", Settings.Global.getString(context.getContentResolver(), Settings.Global.DEVICE_NAME), "expect the TV name of the menu");
				line("settings.time_12_24", Settings.System.getString(context.getContentResolver(), Settings.System.TIME_12_24), "expect 24 or 12, as in the menu");
				line("locale", Locale.getDefault(), "expect the language and the country of the menu");
			}
		});
		check("device", new Check() {
			public void run() {
				KeyguardManager keyguard = (KeyguardManager)context.getSystemService(Context.KEYGUARD_SERVICE);
				line("keyguard.secure", keyguard.isKeyguardSecure(), "expect false");
				line("keyguard.locked", keyguard.isDeviceLocked(), "expect false");
				Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
				line("battery.level", battery == null ? null : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), "expect 100");
				line("battery.plugged", battery == null ? null : battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1), "expect 1 (AC)");
			}
		});
		check("power", new Check() {
			public void run() {
				PowerManager power = (PowerManager)context.getSystemService(Context.POWER_SERVICE);
				line("power.interactive", power.isInteractive(), "expect true");
				@SuppressWarnings("deprecation")
				PowerManager.WakeLock lock = power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "atlprobe:screen");
				lock.acquire();
				line("power.wake_lock_held", lock.isHeld(), "expect true, and the host log shows the screen kept on");
				lock.release();
				line("power.wake_lock_released", !lock.isHeld(), "expect true");
			}
		});
		check("network", new Check() {
			public void run() {
				ConnectivityManager cm = (ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
				Network network = cm.getActiveNetwork();
				line("net.active", network != null, "expect true");
				NetworkCapabilities caps = network == null ? null : cm.getNetworkCapabilities(network);
				if (caps != null) {
					line("net.wifi", caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI), "expect true on Wi-Fi");
					line("net.ethernet", caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET), "expect true on Ethernet");
					line("net.internet", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET), "expect true");
					line("net.validated", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED), "expect true");
					line("net.not_metered", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED), "expect true");
				}
				LinkProperties link = network == null ? null : cm.getLinkProperties(network);
				if (link != null) {
					line("net.interface", link.getInterfaceName(), "expect the interface of the TV, for example wlan0 or eth0");
					line("net.dns", link.getDnsServers(), "expect the nameservers of /etc/resolv.conf of the TV");
					line("net.domains", link.getDomains(), "expect the search domain of /etc/resolv.conf, or null");
					line("net.link_proxy", link.getHttpProxy(), "expect the proxy of the TV network settings, or null");
				}
				line("net.default_proxy", cm.getDefaultProxy(), "expect the proxy of the TV network settings, or null");
				line("net.http.proxyHost", System.getProperty("http.proxyHost"), "expect the host of that proxy, or null");
				line("net.http.proxyPort", System.getProperty("http.proxyPort"), "expect the port of that proxy, or null");
				WifiManager wifi = (WifiManager)context.getSystemService(Context.WIFI_SERVICE);
				line("wifi.enabled", wifi.isWifiEnabled(), "expect true when the TV uses Wi-Fi");
				WifiInfo info = wifi.getConnectionInfo();
				line("wifi.rssi", info.getRssi(), "expect -100 to 0 on Wi-Fi");
				int ip = info.getIpAddress();
				line("wifi.ip", (ip & 0xff) + "." + (ip >> 8 & 0xff) + "." + (ip >> 16 & 0xff) + "." + (ip >>> 24), "expect the Wi-Fi address on Wi-Fi, 0.0.0.0 otherwise");
				line("wifi.ssid", info.getSSID(), "expect <unknown ssid>");
			}
		});
		check("net.addresses", new Check() {
			public void run() {
				ConnectivityManager cm = (ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
				Network network = cm.getActiveNetwork();
				line("net.addresses", network == null ? null : cm.getLinkProperties(network).getLinkAddresses(), "expect the addresses of the TV interface (needs ATL with LinkAddress)");
			}
		});
		check("display", new Check() {
			public void run() {
				Configuration config = context.getResources().getConfiguration();
				line("display.hdr", config.isScreenHdr(), "expect true on an HDR panel");
				line("display.wide_color_gamut", config.isScreenWideColorGamut(), "expect false, because the windows are sRGB");
				line("display.color_mode", "0x" + Integer.toHexString(config.colorMode), "expect 0x9 on an HDR panel");
				Display.HdrCapabilities hdr = display.getHdrCapabilities();
				StringBuilder types = new StringBuilder();
				if (hdr != null) {
					for (int type : hdr.getSupportedHdrTypes())
						types.append(type).append(' ');
				}
				line("display.hdr_types", types.toString().trim(), "expect 2 (HDR10) and 4 (HDR10+) when the panel has them");
				line("display.mode", display.getMode(), "expect the panel size and rate");
			}
		});
		check("codecs", new Check() {
			public void run() {
				String[] types = {"video/hevc", "video/x-vnd.on2.vp9", "video/av01"};
				for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
					for (String type : info.getSupportedTypes()) {
						boolean video = false;
						for (String t : types)
							video |= t.equalsIgnoreCase(type);
						if (!video)
							continue;
						StringBuilder profiles = new StringBuilder();
						for (MediaCodecInfo.CodecProfileLevel level : info.getCapabilitiesForType(type).profileLevels)
							profiles.append("0x").append(Integer.toHexString(level.profile)).append(' ');
						line("codec " + info.getName() + " " + type + (info.isEncoder() ? " encoder" : " decoder"), profiles.toString().trim(),
						     info.isEncoder() ? "expect no HDR profile" : "expect 0x1000 (HDR10) and 0x2000 (HDR10+, 0x4000 for VP9) when the panel has them");
					}
				}
			}
		});
		check("audio", new Check() {
			String firstOutput(AudioManager audio) {
				AudioDeviceInfo[] outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
				return outputs.length == 0 ? "none" : "type " + outputs[0].getType();
			}

			public void run() throws Exception {
				AudioManager audio = (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
				line("audio.sample_rate", audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE), "expect 44100 on the S90C");
				line("audio.frames_per_buffer", audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER), "expect the PCM output buffer, more than 0 and not the fallback 256");
				for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_ALL))
					line("audio.device " + device.getId(), "type " + device.getType() + (device.isSink() ? " output" : " input"), "expect the connected devices of the TV, for example 2 (speaker), 11 (USB), 10 (HDMI ARC), 8 (Bluetooth) and 15 (microphone)");
				line("audio.first_output_idle", firstOutput(audio), "expect the output of the Sound Output setting");
				line("audio.music_active_before", audio.isMusicActive(), "expect false");
				int rate = 44100;
				int size = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
				AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM);
				track.play();
				track.write(new byte[size], 0, size);
				line("audio.music_active_playing", audio.isMusicActive(), "expect true");
				line("audio.first_output_playing", firstOutput(audio), "expect the output of the Sound Output setting");
				line("audio.underruns", track.getUnderrunCount(), "expect 0");
				track.stop();
				track.release();
				line("audio.music_active_after", audio.isMusicActive(), "expect false");
				int stream = AudioManager.STREAM_MUSIC;
				int volume = audio.getStreamVolume(stream);
				line("audio.volume", volume + " of " + audio.getStreamMaxVolume(stream), "expect the app volume, independent of the TV volume");
				audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0);
				line("audio.muted", audio.isStreamMute(stream) + " volume " + audio.getStreamVolume(stream), "expect true volume 0, and the TV volume does not change");
				audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0);
				line("audio.unmuted", audio.isStreamMute(stream) + " volume " + audio.getStreamVolume(stream), "expect false volume " + volume);
				audio.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0);
				audio.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0);
				line("audio.lower_raise", audio.getStreamVolume(stream), "expect " + volume);
			}
		});
		check("media", new Check() {
			public void run() throws Exception {
				line("media.surface", surfaceReady.await(10, TimeUnit.SECONDS), "expect true");
				final MediaProbe media = new MediaProbe(context, surface);
				for (final String clip : new String[] {"aac", "aac51", "vp9-aac", "dts", "truehd", "flac", "alac", "vorbis", "opus", "ac3", "eac3", "hevc-aac", "hevc-eac3"}) {
					check("media.player " + clip, new Check() {
						public void run() throws Exception {
							line("media.player " + clip, media.player(clip + ".mkv", false), "expect 2 tracks, a seek at 1000 to 1100 ms, and the end after about 3000 ms, or 2000 ms for vp9-aac");
						}
					});
				}
				check("media.paused aac", new Check() {
					public void run() throws Exception {
						line("media.paused aac", media.player("aac.mkv", true), "expect the result of media.player aac");
					}
				});
				final String codecs = "expect as many outputs as packets for each codec, and the end";
				for (final String clip : new String[] {"aac51.mkv", "vp9-aac.mkv", "dts.mkv", "truehd.mkv", "hdr-vp9.webm", "hdr-av1.mkv"}) {
					check("media.codecs " + clip, new Check() {
						public void run() throws Exception {
							line("media.codecs " + clip, media.codecs(clip, false), codecs);
							if (clip.equals("dts.mkv") || clip.equals("truehd.mkv"))
								line("media.after " + clip, media.player("aac.mkv", false), "expect the result of media.player aac");
						}
					});
				}
				for (final String[] clips : new String[][] {{"ac3.mkv", "aac.mkv"}, {"hevc-aac.mkv", "eac3.mkv"}, {"aac.mkv", "flac.mkv"}, {"aac.mkv", "opus.mkv"}}) {
					final String name = "media.change " + clips[0] + " " + clips[1];
					check(name, new Check() {
						public void run() throws Exception {
							line(name, media.change(clips[0], clips[1]), "expect changed, all outputs, and about 4000 ms");
						}
					});
				}
				check("media.leave dts.mkv", new Check() {
					public void run() throws Exception {
						line("media.leave dts.mkv", media.leave("dts.mkv"), "expect more than 0 packets");
						line("media.after_leave dts.mkv", media.player("aac.mkv", false), "expect the result of media.player aac");
					}
				});
				check("media.codecs hdr10+", new Check() {
					public void run() throws Exception {
						line("media.codecs hdr10+", media.codecs("hdr-vp9.webm", true), codecs);
					}
				});
			}
		});
		check("display.pal", new Check() {
			void select(final int mode) throws Exception {
				final CountDownLatch done = new CountDownLatch(1);
				new Handler(Looper.getMainLooper()).post(new Runnable() {
					@Override
					public void run() {
						WindowManager.LayoutParams attributes = getWindow().getAttributes();
						attributes.preferredDisplayModeId = mode;
						getWindow().setAttributes(attributes);
						done.countDown();
					}
				});
				done.await(5, TimeUnit.SECONDS);
				Thread.sleep(1000);
			}

			public void run() throws Exception {
				int id = 0;
				for (Display.Mode mode : display.getSupportedModes()) {
					if (mode.getRefreshRate() == 50)
						id = mode.getModeId();
				}
				select(id);
				line("display.pal_mode", display.getMode().getRefreshRate(), "expect 50.0");
				line("display.pal_video", new MediaProbe(context, surface).codecs("pal.mkv", false), "expect 100 packets, 100 outputs and the end");
				select(0);
				line("display.default_mode", display.getMode().getRefreshRate(), "expect 60.0, and the panel has its first rate");
			}
		});
		final int routeSeconds = Integer.getInteger("atlprobe.route_seconds", 0);
		if (routeSeconds > 0)
			check("audio.route", new Check() {
				public void run() throws Exception {
					int rate = 44100;
					int size = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
					final AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM);
					final int[] changes = {0};
					track.addOnRoutingChangedListener(new AudioTrack.OnRoutingChangedListener() {
						@Override
						public void onRoutingChanged(AudioTrack routed) {
							AudioDeviceInfo device = routed.getRoutedDevice();
							synchronized (changes) {
								changes[0]++;
							}
							line("audio.route_changed", device == null ? "none" : "type " + device.getType(), "expect the output of the new Sound Output setting");
						}
					}, new Handler(Looper.getMainLooper()));
					track.play();
					line("audio.route_waiting", routeSeconds + " s", "change the Sound Output setting now");
					byte[] silence = new byte[size];
					long end = System.currentTimeMillis() + routeSeconds * 1000L;
					while (System.currentTimeMillis() < end)
						track.write(silence, 0, size);
					track.stop();
					track.release();
					synchronized (changes) {
						line("audio.route_changes", changes[0], "expect one change for each switch of the setting");
					}
				}
			});
		check("tts", new Check() {
			public void run() throws Exception {
				final CountDownLatch ready = new CountDownLatch(1);
				final int[] status = {-100};
				final TextToSpeech[] tts = new TextToSpeech[1];
				new Handler(Looper.getMainLooper()).post(new Runnable() {
					@Override
					public void run() {
						tts[0] = new TextToSpeech(context, new TextToSpeech.OnInitListener() {
							@Override
							public void onInit(int result) {
								status[0] = result;
								ready.countDown();
							}
						});
					}
				});
				line("tts.init", ready.await(15, TimeUnit.SECONDS) ? status[0] : "timeout", "expect 0 (SUCCESS)");
				if (status[0] != TextToSpeech.SUCCESS)
					return;
				line("tts.engine", tts[0].getDefaultEngine(), null);
				line("tts.voice", tts[0].getVoice(), "expect a voice of the menu language");
				line("tts.voices", tts[0].getVoices() == null ? null : tts[0].getVoices().size(), "expect more than 0");
				final CountDownLatch done = new CountDownLatch(1);
				final List<String> events = new ArrayList<String>();
				tts[0].setOnUtteranceProgressListener(new UtteranceProgressListener() {
					@Override
					public void onStart(String id) {
						events.add("start");
					}
					@Override
					public void onDone(String id) {
						events.add("done");
						done.countDown();
					}
					@Override
					public void onError(String id) {
						events.add("error");
						done.countDown();
					}
				});
				line("tts.speak", tts[0].speak("Android probe", TextToSpeech.QUEUE_FLUSH, null, "atlprobe"), "expect 0, and the TV says Android probe");
				done.await(15, TimeUnit.SECONDS);
				line("tts.events", events, "expect [start, done]");
				tts[0].shutdown();
			}
		});
		check("stt", new Check() {
			public void run() {
				line("stt.available", SpeechRecognizer.isRecognitionAvailable(context), "expect true on the TV");
				line("stt.recognition", "not run", "person: speak to the TV microphone in an app that uses SpeechRecognizer");
			}
		});
		check("microphone", new Check() {
			public void run() {
				int size = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
				line("microphone.min_buffer", size, "expect more than 0");
				// The probe opens the microphone but does not record.
				AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(size, 3200));
				line("microphone.state", record.getState(), "expect 1 (INITIALIZED)");
				record.release();
			}
		});
		check("accessibility", new Check() {
			public void run() {
				CaptioningManager captions = (CaptioningManager)context.getSystemService(Context.CAPTIONING_SERVICE);
				line("captions.enabled", captions.isEnabled(), "expect the caption switch of the menu");
				AccessibilityManager access = (AccessibilityManager)context.getSystemService(Context.ACCESSIBILITY_SERVICE);
				line("accessibility.enabled", access.isEnabled(), "expect the Voice Guide switch of the menu");
				line("accessibility.touch_exploration", access.isTouchExplorationEnabled(), "expect the Voice Guide switch of the menu");
				line("accessibility.spoken_services", access.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).size(), "expect 1 with Voice Guide, 0 without it");
			}
		});
		check("location", new Check() {
			public void run() {
				LocationManager location = (LocationManager)context.getSystemService(Context.LOCATION_SERVICE);
				line("location.providers", location.getAllProviders(), "expect [passive]");
				line("location.enabled_providers", location.getProviders(true), "expect []");
			}
		});
		check("input", new Check() {
			public void run() {
				for (int id : InputDevice.getDeviceIds()) {
					InputDevice device = InputDevice.getDevice(id);
					if (device == null)
						continue;
					BatteryState battery = device.getBatteryState();
					line("input " + id + " " + device.getName(), "battery present " + battery.isPresent() + " capacity " + battery.getCapacity() + " status " + battery.getStatus(),
					     "person: a paired DualSense must give present true, its level 0.0 to 1.0, and status 2 to 5");
				}
			}
		});
		check("storage", new Check() {
			public void run() {
				StorageManager storage = (StorageManager)context.getSystemService(Context.STORAGE_SERVICE);
				for (StorageVolume volume : storage.getStorageVolumes()) {
					line("storage " + volume.getDirectory(), "removable " + volume.isRemovable() + " state " + volume.getState() + " " + volume.getDescription(context),
					     volume.isRemovable() ? "person: a USB drive must be mounted" : "expect the app storage, not removable, mounted");
				}
				StringBuilder dirs = new StringBuilder();
				for (File dir : context.getExternalFilesDirs(null))
					dirs.append(dir).append(' ');
				line("storage.external_files_dirs", dirs.toString().trim(), "person: one folder for each USB drive after the first");
			}
		});
		check("stored state", new Check() {
			public void run() throws Exception {
				NotificationManager notifications = (NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
				line("state.channel_from_last_run", notifications.getNotificationChannel(CHANNEL_ID) != null, "expect false, because ATL keeps the channels only while the app runs");
				notifications.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "Probe", NotificationManager.IMPORTANCE_LOW));
				KeyStore store = KeyStore.getInstance("AndroidKeyStore");
				store.load(null);
				line("state.key_from_last_run", store.containsAlias(KEY_ALIAS), "expect true in the second run");
				if (!store.containsAlias(KEY_ALIAS)) {
					KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
					generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
							       .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
							       .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
							       .build());
					generator.generateKey();
				}
				line("state.accounts", AccountManager.get(context).getAccounts().length, "expect 0");
			}
		});
	}
}
