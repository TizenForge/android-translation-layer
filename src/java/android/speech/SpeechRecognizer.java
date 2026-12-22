package android.speech;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Recognizes speech with the STT engine of the TV through the host. The engine sends the audio to the servers of
 * Samsung, so it is not an on-device recognizer and needs the network. The events come on the main thread. The
 * desktop build has no engine, and there isRecognitionAvailable gives false.
 */
public class SpeechRecognizer {
	private static final String TAG = "SpeechRecognizer";

	public static final String RESULTS_RECOGNITION = "results_recognition";
	public static final String CONFIDENCE_SCORES = "confidence_scores";
	public static final int ERROR_NETWORK_TIMEOUT = 1;
	public static final int ERROR_NETWORK = 2;
	public static final int ERROR_AUDIO = 3;
	public static final int ERROR_SERVER = 4;
	public static final int ERROR_CLIENT = 5;
	public static final int ERROR_SPEECH_TIMEOUT = 6;
	public static final int ERROR_NO_MATCH = 7;
	public static final int ERROR_RECOGNIZER_BUSY = 8;
	public static final int ERROR_INSUFFICIENT_PERMISSIONS = 9;
	public static final int ERROR_TOO_MANY_REQUESTS = 10;
	public static final int ERROR_SERVER_DISCONNECTED = 11;
	public static final int ERROR_LANGUAGE_NOT_SUPPORTED = 12;
	public static final int ERROR_LANGUAGE_UNAVAILABLE = 13;

	// The kinds of atltv_backend.speech_event in src/backend/host.h.
	private static final int EVENT_READY = 10;
	private static final int EVENT_RECORDING = 11;
	private static final int EVENT_PROCESSING = 12;
	private static final int EVENT_RESULT = 13;
	private static final int EVENT_PARTIAL = 14;
	private static final int EVENT_ERROR = 15;

	private final Handler handler = new Handler(Looper.getMainLooper());
	private final boolean onDevice;
	private RecognitionListener listener;
	private long stt;
	private boolean ready;
	private boolean listening;
	private Intent pending;

	private SpeechRecognizer(boolean onDevice) {
		this.onDevice = onDevice;
	}

	public static boolean isRecognitionAvailable(Context context) {
		return native_available();
	}

	public static boolean isOnDeviceRecognitionAvailable(Context context) {
		return false;
	}

	public static SpeechRecognizer createSpeechRecognizer(Context context) {
		return new SpeechRecognizer(false);
	}

	public static SpeechRecognizer createSpeechRecognizer(Context context, ComponentName serviceComponent) {
		return new SpeechRecognizer(false);
	}

	public static SpeechRecognizer createOnDeviceSpeechRecognizer(Context context) {
		return new SpeechRecognizer(true);
	}

	public void setRecognitionListener(RecognitionListener listener) {
		this.listener = listener;
	}

	private void error(int code) {
		RecognitionListener l = listener;
		if (l != null)
			l.onError(code);
	}

	public void startListening(Intent recognizerIntent) {
		if (recognizerIntent == null)
			throw new IllegalArgumentException("intent must not be null");
		if (onDevice) {
			handler.post(() -> error(ERROR_CLIENT));
			return;
		}
		if (listening || pending != null) {
			handler.post(() -> error(ERROR_RECOGNIZER_BUSY));
			return;
		}
		if (stt == 0)
			stt = native_create();
		if (stt == 0) {
			handler.post(() -> error(ERROR_CLIENT));
			return;
		}
		if (ready)
			start(recognizerIntent);
		else
			pending = recognizerIntent;
	}

	private void start(Intent intent) {
		String language = intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE);
		boolean partial = intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
		int status = native_start(stt, language != null ? language.replace('-', '_') : null, partial);
		if (status != 0) {
			handler.post(() -> error(status));
			return;
		}
		listening = true;
	}

	// Called by the backend on the main thread.
	private void internalEvent(int kind, int number, int code, String text) {
		RecognitionListener l = listener;
		switch (kind) {
		case EVENT_READY:
			ready = true;
			if (pending != null) {
				Intent intent = pending;
				pending = null;
				start(intent);
			}
			return;
		case EVENT_RECORDING:
			if (l != null) {
				l.onReadyForSpeech(new Bundle());
				// The engine reports no start of the speech.
				l.onBeginningOfSpeech();
			}
			return;
		case EVENT_PROCESSING:
			if (l != null)
				l.onEndOfSpeech();
			return;
		case EVENT_PARTIAL:
			if (l != null)
				l.onPartialResults(results(text));
			return;
		case EVENT_RESULT:
			listening = false;
			if (l != null)
				l.onResults(results(text));
			return;
		case EVENT_ERROR:
			Log.w(TAG, "recognition error " + code);
			listening = false;
			pending = null;
			error(code);
			return;
		}
	}

	private static Bundle results(String text) {
		ArrayList<String> candidates = new ArrayList<>();
		if (text != null && !text.isEmpty())
			candidates.addAll(Arrays.asList(text.split("\n")));
		Bundle bundle = new Bundle();
		bundle.putStringArrayList(RESULTS_RECOGNITION, candidates);
		return bundle;
	}

	public void stopListening() {
		if (listening)
			native_stop(stt, false);
	}

	public void cancel() {
		pending = null;
		if (listening)
			native_stop(stt, true);
		listening = false;
	}

	public void destroy() {
		cancel();
		if (stt != 0)
			native_destroy(stt);
		stt = 0;
		ready = false;
	}

	private static native boolean native_available();
	private native long native_create();
	private static native void native_destroy(long stt);
	private static native int native_start(long stt, String language, boolean partial);
	private static native boolean native_stop(long stt, boolean cancel);
}
