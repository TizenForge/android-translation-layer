package android.speech.tts;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Speaks with the TTS engine of the TV through the host. The engine has no pitch, no earcons, no PCM output for
 * synthesizeToFile and no silent utterances, so these calls give ERROR or keep the value without an effect. The
 * events come on the main thread. The desktop build has no engine, and there onInit gets ERROR.
 */
public class TextToSpeech {
	private static final String TAG = "TextToSpeech";

	public static final int SUCCESS = 0;
	public static final int ERROR = -1;
	public static final int STOPPED = -2;
	public static final int ERROR_SYNTHESIS = -3;
	public static final int ERROR_SERVICE = -4;
	public static final int ERROR_OUTPUT = -5;
	public static final int ERROR_NETWORK = -6;
	public static final int ERROR_NETWORK_TIMEOUT = -7;
	public static final int ERROR_INVALID_REQUEST = -8;
	public static final int ERROR_NOT_INSTALLED_YET = -9;
	public static final int QUEUE_FLUSH = 0;
	public static final int QUEUE_ADD = 1;
	public static final int LANG_COUNTRY_VAR_AVAILABLE = 2;
	public static final int LANG_COUNTRY_AVAILABLE = 1;
	public static final int LANG_AVAILABLE = 0;
	public static final int LANG_MISSING_DATA = -1;
	public static final int LANG_NOT_SUPPORTED = -2;
	public static final String ACTION_TTS_QUEUE_PROCESSING_COMPLETED = "android.speech.tts.TTS_QUEUE_PROCESSING_COMPLETED";

	// The kinds of atltv_backend.speech_event in src/backend/host.h.
	private static final int EVENT_READY = 0;
	private static final int EVENT_START = 1;
	private static final int EVENT_DONE = 2;
	private static final int EVENT_ERROR = 3;

	private static final String ENGINE = "org.tizen.tts";
	private static final long INIT_TIMEOUT_MS = 10000;
	// The Tizen speeds go from 1 to 15 with 8 as the normal speed. 0 takes the speed of the TTS setting of the TV.
	private static final int TIZEN_NORMAL_SPEED = 8;
	private static final int TIZEN_MAX_SPEED = 15;

	public interface OnInitListener {
		void onInit(int status);
	}

	public interface OnUtteranceCompletedListener {
		void onUtteranceCompleted(String utteranceId);
	}

	public class Engine {
		public static final int DEFAULT_RATE = 100;
		public static final int DEFAULT_PITCH = 100;
		public static final float DEFAULT_VOLUME = 1.0f;
		public static final float DEFAULT_PAN = 0.0f;
		public static final int USE_DEFAULTS = 0; // false
		public static final String DEFAULT_ENGINE = "com.svox.pico";
		public static final int DEFAULT_STREAM = AudioManager.STREAM_MUSIC;
		public static final int CHECK_VOICE_DATA_PASS = 1;
		public static final int CHECK_VOICE_DATA_FAIL = 0;
		public static final int CHECK_VOICE_DATA_BAD_DATA = -1;
		public static final int CHECK_VOICE_DATA_MISSING_DATA = -2;
		public static final int CHECK_VOICE_DATA_MISSING_VOLUME = -3;
		public static final String INTENT_ACTION_TTS_SERVICE =
				"android.intent.action.TTS_SERVICE";
		public static final String SERVICE_META_DATA = "android.speech.tts";
		public static final String ACTION_INSTALL_TTS_DATA =
				"android.speech.tts.engine.INSTALL_TTS_DATA";
		public static final String ACTION_TTS_DATA_INSTALLED =
				"android.speech.tts.engine.TTS_DATA_INSTALLED";
		public static final String ACTION_CHECK_TTS_DATA =
				"android.speech.tts.engine.CHECK_TTS_DATA";
		public static final String ACTION_GET_SAMPLE_TEXT =
				"android.speech.tts.engine.GET_SAMPLE_TEXT";
		public static final String EXTRA_SAMPLE_TEXT = "sampleText";
		public static final String EXTRA_AVAILABLE_VOICES = "availableVoices";
		public static final String EXTRA_UNAVAILABLE_VOICES = "unavailableVoices";
		public static final String EXTRA_VOICE_DATA_ROOT_DIRECTORY = "dataRoot";
		public static final String EXTRA_VOICE_DATA_FILES = "dataFiles";
		public static final String EXTRA_VOICE_DATA_FILES_INFO = "dataFilesInfo";
		public static final String EXTRA_CHECK_VOICE_DATA_FOR = "checkVoiceDataFor";
		public static final String EXTRA_TTS_DATA_INSTALLED = "dataInstalled";
		public static final String KEY_PARAM_RATE = "rate";
		public static final String KEY_PARAM_VOICE_NAME = "voiceName";
		public static final String KEY_PARAM_LANGUAGE = "language";
		public static final String KEY_PARAM_COUNTRY = "country";
		public static final String KEY_PARAM_VARIANT = "variant";
		public static final String KEY_PARAM_ENGINE = "engine";
		public static final String KEY_PARAM_PITCH = "pitch";
		public static final String KEY_PARAM_STREAM = "streamType";
		public static final String KEY_PARAM_AUDIO_ATTRIBUTES = "audioAttributes";
		public static final String KEY_PARAM_UTTERANCE_ID = "utteranceId";
		public static final String KEY_PARAM_VOLUME = "volume";
		public static final String KEY_PARAM_PAN = "pan";
		public static final String KEY_FEATURE_NETWORK_SYNTHESIS = "networkTts";
		public static final String KEY_FEATURE_EMBEDDED_SYNTHESIS = "embeddedTts";
		public static final String KEY_PARAM_SESSION_ID = "sessionId";
		public static final String KEY_FEATURE_NOT_INSTALLED = "notInstalled";
		public static final String KEY_FEATURE_NETWORK_TIMEOUT_MS = "networkTimeoutMs";
		public static final String KEY_FEATURE_NETWORK_RETRIES_COUNT = "networkRetriesCount";
	}

	public static class EngineInfo {
		public String name;
		public String label;
		public int icon;
		public boolean system;
		public int priority;

		@Override
		public String toString() {
			return "EngineInfo{name=" + name + "}";
		}
	}

	private final Handler handler = new Handler(Looper.getMainLooper());
	private OnInitListener initListener;
	private long tts;
	private boolean ready;
	// The utterance IDs of the app by the number of the engine, in the order of the queue.
	private final Map<Integer, String> queued = new LinkedHashMap<>();
	private final Set<Integer> started = new HashSet<>();
	private UtteranceProgressListener progressListener;
	private OnUtteranceCompletedListener completedListener;
	private Voice voice;
	private Voice defaultVoice;
	private List<Voice> voices;
	private float speechRate = 1.0f;

	public TextToSpeech(Context context, OnInitListener listener) {
		this(context, listener, null);
	}

	public TextToSpeech(Context context, OnInitListener listener, String engine) {
		initListener = listener;
		tts = native_create();
		if (tts == 0) {
			handler.post(() -> finishInit(ERROR));
			return;
		}
		handler.postDelayed(() -> {
			if (initListener != null)
				Log.w(TAG, "the TTS engine is not ready after " + INIT_TIMEOUT_MS + " ms");
			finishInit(ERROR);
		}, INIT_TIMEOUT_MS);
	}

	private synchronized void finishInit(int status) {
		OnInitListener listener = initListener;
		initListener = null;
		if (listener != null)
			listener.onInit(status);
	}

	// Called by the backend on the main thread.
	private void internalEvent(int kind, int utterance, int code, String text) {
		String id;
		boolean known;
		synchronized (this) {
			if (kind == EVENT_READY) {
				ready = true;
				loadVoices();
			} else if (kind == EVENT_ERROR && !ready) {
				Log.w(TAG, "the TTS engine failed with " + code + " before it was ready");
			}
			known = queued.containsKey(utterance);
			id = queued.get(utterance);
			if (kind == EVENT_START && known)
				started.add(utterance);
			if ((kind == EVENT_DONE || kind == EVENT_ERROR) && known) {
				queued.remove(utterance);
				started.remove(utterance);
			}
		}
		if (kind == EVENT_READY) {
			finishInit(SUCCESS);
			return;
		}
		if (kind == EVENT_ERROR && !ready) {
			finishInit(ERROR);
			return;
		}
		if (!known)
			return;
		UtteranceProgressListener progress = progressListener;
		if (kind == EVENT_START && progress != null)
			progress.onStart(id);
		if (kind == EVENT_DONE) {
			if (progress != null)
				progress.onDone(id);
			OnUtteranceCompletedListener completed = completedListener;
			if (completed != null)
				completed.onUtteranceCompleted(id);
		}
		if (kind == EVENT_ERROR && progress != null)
			progress.onError(id, ERROR_SYNTHESIS);
	}

	private static Locale locale(String tizen) {
		String[] parts = tizen.split("_", 2);
		return parts.length == 2 ? new Locale(parts[0], parts[1]) : new Locale(parts[0]);
	}

	private static String tizenLanguage(Locale locale) {
		return locale.getCountry().isEmpty() ? locale.getLanguage() : locale.getLanguage() + "_" + locale.getCountry();
	}

	private static Voice voice(String line) {
		String[] parts = line.trim().split(" ");
		int type = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
		String[] types = {"auto", "male", "female", "child"};
		Locale locale = locale(parts[0]);
		String name = locale.toLanguageTag().toLowerCase(Locale.ROOT) + "-tizen-" + types[type < 0 || type > 3 ? 0 : type];
		return new Voice(name, locale, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, false, Collections.singleton(Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS));
	}

	private static int voiceType(Voice voice) {
		String name = voice.getName();
		return name.endsWith("-male") ? 1 : name.endsWith("-female") ? 2 : name.endsWith("-child") ? 3 : 0;
	}

	private void loadVoices() {
		List<Voice> list = new ArrayList<>();
		String lines = native_voices(tts);
		if (lines != null)
			for (String line : lines.split("\n"))
				if (!line.isEmpty())
					list.add(voice(line));
		voices = list;
		String line = native_default_voice(tts);
		defaultVoice = line != null && !line.isEmpty() ? voice(line) : null;
	}

	private int tizenSpeed() {
		if (speechRate == 1.0f)
			return 0;
		return Math.max(1, Math.min(TIZEN_MAX_SPEED, Math.round(TIZEN_NORMAL_SPEED * speechRate)));
	}

	public synchronized void shutdown() {
		if (tts == 0)
			return;
		stop();
		native_destroy(tts);
		tts = 0;
		ready = false;
	}

	public int addSpeech(String text, String packagename, int resourceId) {
		return ERROR;
	}

	public int addSpeech(CharSequence text, String packagename, int resourceId) {
		return ERROR;
	}

	public int addSpeech(String text, String filename) {
		return ERROR;
	}

	public int addSpeech(CharSequence text, File file) {
		return ERROR;
	}

	public int addSpeech(CharSequence text, Uri uri) {
		return ERROR;
	}

	public int addEarcon(String earcon, String packagename, int resourceId) {
		return ERROR;
	}

	public int addEarcon(String earcon, String filename) {
		return ERROR;
	}

	public int addEarcon(String earcon, File file) {
		return ERROR;
	}

	public int addEarcon(String earcon, Uri uri) {
		return ERROR;
	}

	public int speak(CharSequence text, int queueMode, Bundle params, String utteranceId) {
		if (text == null || text.length() > getMaxSpeechInputLength())
			return ERROR;
		synchronized (this) {
			if (!ready)
				return ERROR;
			if (queueMode == QUEUE_FLUSH)
				stop();
			Voice current = voice != null ? voice : defaultVoice;
			String language = voice != null ? tizenLanguage(voice.getLocale()) : null;
			int utterance = native_speak(tts, text.toString(), language, current != null ? voiceType(current) : 0, tizenSpeed());
			if (utterance < 0)
				return ERROR;
			queued.put(utterance, utteranceId);
			return SUCCESS;
		}
	}

	public int speak(String text, int queueMode, HashMap<String, String> params) {
		return speak(text, queueMode, null, params != null ? params.get(Engine.KEY_PARAM_UTTERANCE_ID) : null);
	}

	public int playEarcon(String earcon, int queueMode, Bundle params, String utteranceId) {
		return ERROR;
	}

	public int playEarcon(String earcon, int queueMode, HashMap<String, String> params) {
		return ERROR;
	}

	public int playSilentUtterance(long durationInMs, int queueMode, String utteranceId) {
		return ERROR;
	}

	public int playSilence(long durationInMs, int queueMode, HashMap<String, String> params) {
		return ERROR;
	}

	public Set<String> getFeatures(Locale locale) {
		return isLanguageAvailable(locale) >= LANG_AVAILABLE ? Collections.singleton(Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS) : null;
	}

	public synchronized boolean isSpeaking() {
		return !queued.isEmpty();
	}

	public int stop() {
		Map<Integer, String> stopped;
		Set<Integer> wasStarted;
		synchronized (this) {
			if (!ready)
				return ERROR;
			if (!native_stop(tts))
				return ERROR;
			stopped = new LinkedHashMap<>(queued);
			wasStarted = new HashSet<>(started);
			queued.clear();
			started.clear();
		}
		UtteranceProgressListener progress = progressListener;
		if (progress != null)
			for (Map.Entry<Integer, String> entry : stopped.entrySet())
				progress.onStop(entry.getValue(), wasStarted.contains(entry.getKey()));
		return SUCCESS;
	}

	public int setSpeechRate(float speechRate) {
		if (speechRate <= 0.0f)
			return ERROR;
		this.speechRate = speechRate;
		return SUCCESS;
	}

	// The engine of the TV has no pitch.
	public int setPitch(float pitch) {
		return pitch > 0.0f ? SUCCESS : ERROR;
	}

	public int setAudioAttributes(AudioAttributes audioAttributes) {
		return audioAttributes != null ? SUCCESS : ERROR;
	}

	public String getCurrentEngine() {
		return ENGINE;
	}

	public synchronized Locale getDefaultLanguage() {
		return defaultVoice != null ? defaultVoice.getLocale() : Locale.getDefault();
	}

	public synchronized int setLanguage(Locale loc) {
		if (!ready || loc == null)
			return LANG_NOT_SUPPORTED;
		Voice match = bestVoice(loc);
		if (match == null)
			return LANG_NOT_SUPPORTED;
		voice = match;
		return availability(loc, match);
	}

	public synchronized Locale getLanguage() {
		Voice current = voice != null ? voice : defaultVoice;
		return current != null ? current.getLocale() : null;
	}

	public synchronized Set<Locale> getAvailableLanguages() {
		if (!ready)
			return null;
		Set<Locale> languages = new HashSet<>();
		for (Voice v : voices)
			languages.add(v.getLocale());
		return languages;
	}

	public synchronized Set<Voice> getVoices() {
		return ready ? new HashSet<>(voices) : null;
	}

	public synchronized int setVoice(Voice voice) {
		if (!ready || voice == null)
			return ERROR;
		for (Voice v : voices)
			if (v.getName().equals(voice.getName())) {
				this.voice = v;
				return SUCCESS;
			}
		return ERROR;
	}

	public synchronized Voice getVoice() {
		return voice != null ? voice : defaultVoice;
	}

	public synchronized Voice getDefaultVoice() {
		return defaultVoice;
	}

	// A voice of the language and country, else a voice of the language. The default voice comes first.
	private Voice bestVoice(Locale loc) {
		Voice languageOnly = null;
		List<Voice> candidates = new ArrayList<>();
		if (defaultVoice != null)
			candidates.add(defaultVoice);
		candidates.addAll(voices);
		for (Voice v : candidates) {
			Locale l = v.getLocale();
			if (!l.getLanguage().equals(loc.getLanguage()))
				continue;
			if (loc.getCountry().isEmpty() || l.getCountry().equals(loc.getCountry()))
				return v;
			if (languageOnly == null)
				languageOnly = v;
		}
		return languageOnly;
	}

	private static int availability(Locale loc, Voice match) {
		if (!loc.getCountry().isEmpty() && match.getLocale().getCountry().equals(loc.getCountry()))
			return LANG_COUNTRY_AVAILABLE;
		return LANG_AVAILABLE;
	}

	public synchronized int isLanguageAvailable(Locale loc) {
		if (!ready || loc == null)
			return LANG_NOT_SUPPORTED;
		Voice match = bestVoice(loc);
		return match != null ? availability(loc, match) : LANG_NOT_SUPPORTED;
	}

	public int synthesizeToFile(CharSequence text, Bundle params, android.os.ParcelFileDescriptor fileDescriptor, String utteranceId) {
		return ERROR;
	}

	public int synthesizeToFile(CharSequence text, Bundle params, File file, String utteranceId) {
		return ERROR;
	}

	public int synthesizeToFile(String text, HashMap<String, String> params, String filename) {
		return ERROR;
	}

	public int setOnUtteranceCompletedListener(OnUtteranceCompletedListener listener) {
		completedListener = listener;
		return SUCCESS;
	}

	public int setOnUtteranceProgressListener(UtteranceProgressListener listener) {
		progressListener = listener;
		return SUCCESS;
	}

	public int setEngineByPackageName(String enginePackageName) {
		return ENGINE.equals(enginePackageName) ? SUCCESS : ERROR;
	}

	public String getDefaultEngine() {
		return ENGINE;
	}

	public boolean areDefaultsEnforced() {
		return false;
	}

	public List<EngineInfo> getEngines() {
		EngineInfo info = new EngineInfo();
		info.name = ENGINE;
		info.label = "Tizen TTS";
		info.system = true;
		return Collections.singletonList(info);
	}

	public static int getMaxSpeechInputLength() {
		return 4000;
	}

	private native long native_create();
	private static native void native_destroy(long tts);
	private static native int native_speak(long tts, String text, String language, int voice, int speed);
	private static native boolean native_stop(long tts);
	private static native String native_voices(long tts);
	private static native String native_default_voice(long tts);
}
