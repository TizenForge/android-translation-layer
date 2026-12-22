package com.android.server.inputmethod;

import android.graphics.Matrix;
import android.graphics.RectF;
import android.inputmethodservice.InputMethodService;
import android.os.ResultReceiver;
import android.text.InputType;
import android.util.Log;
import android.view.KeyEvent;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import com.android.server.wm.AtlWindowManagerService;
import java.nio.charset.StandardCharsets;

// The input method for the on-screen keyboard of the host. It shows no window: the host draws the keyboard.
public final class AtlHostKeyboard extends InputMethodService {
	private static final String TAG = "AtlHostKeyboard";

	// The content purposes and hints of Wayland text-input v1.
	private static final int PURPOSE_NORMAL = 0;
	private static final int PURPOSE_DIGITS = 2;
	private static final int PURPOSE_NUMBER = 3;
	private static final int PURPOSE_PHONE = 4;
	private static final int PURPOSE_URL = 5;
	private static final int PURPOSE_EMAIL = 6;
	private static final int PURPOSE_NAME = 7;
	private static final int PURPOSE_PASSWORD = 8;
	private static final int PURPOSE_DATE = 9;
	private static final int PURPOSE_TIME = 10;
	private static final int PURPOSE_DATETIME = 11;
	private static final int HINT_AUTO_COMPLETION = 1;
	private static final int HINT_AUTO_CORRECTION = 2;
	private static final int HINT_AUTO_CAPITALIZATION = 4;
	private static final int HINT_UPPERCASE = 16;
	private static final int HINT_HIDDEN_TEXT = 64;
	private static final int HINT_SENSITIVE_DATA = 128;
	private static final int HINT_MULTILINE = 512;

	// The values of Ecore_IMF_Input_Panel_Return_Key_Type.
	private static final int RETURN_DEFAULT = 0;
	private static final int RETURN_DONE = 1;
	private static final int RETURN_GO = 2;
	private static final int RETURN_NEXT = 5;
	private static final int RETURN_SEARCH = 6;
	private static final int RETURN_SEND = 7;
	// The text on each side of the cursor that the keyboard gets for its prediction.
	private static final int SURROUNDING_CHARS = 256;

	private static final int EVENT_COMMIT = 0;
	private static final int EVENT_PREEDIT = 1;
	private static final int EVENT_DELETE = 2;
	private static final int EVENT_KEY = 3;
	private static final int EVENT_PANEL = 4;

	private static AtlHostKeyboard instance;
	private boolean panelRequested;
	private boolean composing;

	static native boolean nativeAvailable();
	private static native void nativeShow(int purpose, int hints);
	private static native void nativeHide();
	private static native void nativeCursor(int x, int y, int width, int height);
	private static native void nativeReset();
	private static native void nativeReturnKey(int type);
	private static native void nativeSurrounding(byte[] text, int cursor);

	static boolean available() {
		try {
			return nativeAvailable();
		} catch (UnsatisfiedLinkError e) {
			return false;
		}
	}

	@Override
	public void onCreate() {
		super.onCreate();
		instance = this;
	}

	@Override
	public void onDestroy() {
		hidePanel();
		instance = null;
		super.onDestroy();
	}

	@Override
	public AbstractInputMethodImpl onCreateInputMethodInterface() {
		return new InputMethodImpl() {
			@Override
			public void hideSoftInput(int flags, ResultReceiver receiver) {
				super.hideSoftInput(flags, receiver);
				hidePanel();
			}
		};
	}

	@Override
	public boolean onEvaluateFullscreenMode() {
		return false;
	}

	// The host shows its keyboard in place of the window of this input method.
	@Override
	public boolean onShowInputRequested(int flags, boolean configChange) {
		showPanel();
		return false;
	}

	@Override
	public void onStartInput(EditorInfo editor, boolean restarting) {
		super.onStartInput(editor, restarting);
		composing = false;
		if (panelRequested)
			showPanel();
	}

	@Override
	public void onFinishInput() {
		super.onFinishInput();
		hidePanel();
	}

	@Override
	public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd, int candidatesStart, int candidatesEnd) {
		if (composing && candidatesStart < 0) {
			composing = false;
			nativeReset();
		}
		sendSurrounding();
	}

	@Override
	public void onUpdateCursorAnchorInfo(CursorAnchorInfo info) {
		float x = info.getInsertionMarkerHorizontal();
		if (Float.isNaN(x))
			return;
		RectF rect = new RectF(x, info.getInsertionMarkerTop(), x + 1, info.getInsertionMarkerBottom());
		Matrix matrix = info.getMatrix();
		if (matrix != null)
			matrix.mapRect(rect);
		nativeCursor(Math.round(rect.left), Math.round(rect.top), Math.max(1, Math.round(rect.width())), Math.max(1, Math.round(rect.height())));
	}

	private void showPanel() {
		EditorInfo editor = getCurrentInputEditorInfo();
		if (editor == null || editor.inputType == InputType.TYPE_NULL)
			return;
		panelRequested = true;
		int[] type = contentType(editor.inputType);
		nativeReturnKey(returnKey(editor));
		sendSurrounding();
		nativeShow(type[0], type[1]);
		InputConnection ic = getCurrentInputConnection();
		if (ic != null)
			ic.requestCursorUpdates(InputConnection.CURSOR_UPDATE_IMMEDIATE | InputConnection.CURSOR_UPDATE_MONITOR);
	}

	private void hidePanel() {
		if (!panelRequested)
			return;
		panelRequested = false;
		InputConnection ic = getCurrentInputConnection();
		if (composing && ic != null)
			ic.finishComposingText();
		composing = false;
		nativeHide();
		AtlWindowManagerService.getInstance().setHostPanelTop(0);
	}

	static int returnKey(EditorInfo editor) {
		if ((editor.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0)
			return RETURN_DEFAULT;
		switch (editor.imeOptions & EditorInfo.IME_MASK_ACTION) {
			case EditorInfo.IME_ACTION_GO:
				return RETURN_GO;
			case EditorInfo.IME_ACTION_SEARCH:
				return RETURN_SEARCH;
			case EditorInfo.IME_ACTION_SEND:
				return RETURN_SEND;
			case EditorInfo.IME_ACTION_NEXT:
				return RETURN_NEXT;
			case EditorInfo.IME_ACTION_DONE:
				return RETURN_DONE;
			default:
				return RETURN_DEFAULT;
		}
	}

	// The keyboard of the host reads this text for its prediction. A password field gives it no text.
	private void sendSurrounding() {
		EditorInfo editor = getCurrentInputEditorInfo();
		InputConnection ic = getCurrentInputConnection();
		if (!panelRequested || editor == null || ic == null)
			return;
		if ((contentType(editor.inputType)[1] & HINT_SENSITIVE_DATA) != 0) {
			nativeSurrounding(new byte[0], 0);
			return;
		}
		String before = text(ic.getTextBeforeCursor(SURROUNDING_CHARS, 0));
		String after = text(ic.getTextAfterCursor(SURROUNDING_CHARS, 0));
		nativeSurrounding((before + after).getBytes(StandardCharsets.UTF_8), before.getBytes(StandardCharsets.UTF_8).length);
	}

	static int[] contentType(int inputType) {
		int variation = inputType & InputType.TYPE_MASK_VARIATION;
		int flags = inputType & InputType.TYPE_MASK_FLAGS;
		switch (inputType & InputType.TYPE_MASK_CLASS) {
			case InputType.TYPE_CLASS_NUMBER: {
				if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
					return new int[] {PURPOSE_DIGITS, HINT_HIDDEN_TEXT | HINT_SENSITIVE_DATA};
				boolean plain = (flags & (InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED)) == 0;
				return new int[] {plain ? PURPOSE_DIGITS : PURPOSE_NUMBER, 0};
			}
			case InputType.TYPE_CLASS_PHONE:
				return new int[] {PURPOSE_PHONE, 0};
			case InputType.TYPE_CLASS_DATETIME:
				return new int[] {variation == InputType.TYPE_DATETIME_VARIATION_DATE ? PURPOSE_DATE : variation == InputType.TYPE_DATETIME_VARIATION_TIME ? PURPOSE_TIME : PURPOSE_DATETIME, 0};
			case InputType.TYPE_CLASS_TEXT:
				break;
			default:
				return new int[] {PURPOSE_NORMAL, 0};
		}
		int hints = 0;
		if ((flags & InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0)
			hints |= HINT_UPPERCASE;
		else if ((flags & (InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)) != 0)
			hints |= HINT_AUTO_CAPITALIZATION;
		if ((flags & InputType.TYPE_TEXT_FLAG_AUTO_CORRECT) != 0)
			hints |= HINT_AUTO_CORRECTION;
		if ((flags & InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE) != 0)
			hints |= HINT_AUTO_COMPLETION;
		if ((flags & (InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE)) != 0)
			hints |= HINT_MULTILINE;
		switch (variation) {
			case InputType.TYPE_TEXT_VARIATION_PASSWORD:
			case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
				return new int[] {PURPOSE_PASSWORD, HINT_HIDDEN_TEXT | HINT_SENSITIVE_DATA};
			case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
				return new int[] {PURPOSE_PASSWORD, HINT_SENSITIVE_DATA};
			case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
			case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
				return new int[] {PURPOSE_EMAIL, hints & ~HINT_AUTO_CAPITALIZATION};
			case InputType.TYPE_TEXT_VARIATION_URI:
				return new int[] {PURPOSE_URL, hints & ~HINT_AUTO_CAPITALIZATION};
			case InputType.TYPE_TEXT_VARIATION_PERSON_NAME:
				return new int[] {PURPOSE_NAME, hints};
			default:
				return new int[] {PURPOSE_NORMAL, hints};
		}
	}

	// Called by the backend on the main thread, inside the dispatch of the host.
	static void onHostEvent(int kind, String text, int a, int b) {
		AtlHostKeyboard keyboard = instance;
		if (keyboard != null)
			keyboard.handle(kind, text, a, b);
	}

	private void handle(int kind, String text, int a, int b) {
		if (kind == EVENT_PANEL) {
			AtlWindowManagerService.getInstance().setHostPanelTop(a != 0 ? b : 0);
			if (a == 0 && panelRequested) {
				panelRequested = false;
				InputConnection ic = getCurrentInputConnection();
				if (composing && ic != null)
					ic.finishComposingText();
				composing = false;
				requestHideSelf(0);
			}
			return;
		}
		InputConnection ic = getCurrentInputConnection();
		if (ic == null)
			return;
		switch (kind) {
			case EVENT_COMMIT:
				composing = false;
				ic.commitText(text, 1);
				break;
			case EVENT_PREEDIT:
				composing = !text.isEmpty();
				ic.setComposingText(text, 1);
				break;
			case EVENT_DELETE:
				deleteSurrounding(ic, a, b & 0xffffffffL);
				break;
			case EVENT_KEY:
				if (b != 0)
					key(ic, a);
				break;
		}
	}

	// The host counts in bytes of UTF-8 from the cursor, and the InputConnection counts in chars.
	private static void deleteSurrounding(InputConnection ic, int index, long length) {
		long end = index + length;
		String before = index < 0 ? text(ic.getTextBeforeCursor((int)Math.min(-(long)index, Integer.MAX_VALUE), 0)) : "";
		String after = end > 0 ? text(ic.getTextAfterCursor((int)Math.min(end, Integer.MAX_VALUE), 0)) : "";
		if (index <= 0 && end >= 0) {
			ic.deleteSurroundingText(chars(before, -(long)index, true), chars(after, end, false));
			return;
		}
		ExtractedText extracted = ic.getExtractedText(new ExtractedTextRequest(), 0);
		if (extracted == null || extracted.selectionStart < 0) {
			Log.w(TAG, "no delete away from the cursor without the selection");
			return;
		}
		int selStart = extracted.startOffset + Math.min(extracted.selectionStart, extracted.selectionEnd);
		int selEnd = extracted.startOffset + Math.max(extracted.selectionStart, extracted.selectionEnd);
		ic.beginBatchEdit();
		if (index > 0) {
			int skip = chars(after, index, false);
			int count = chars(after, end, false) - skip;
			ic.setSelection(selEnd + skip, selEnd + skip);
			ic.deleteSurroundingText(0, count);
			ic.setSelection(selStart, selEnd);
		} else {
			int gap = chars(before, -end, true);
			int count = chars(before, -(long)index, true) - gap;
			ic.setSelection(selStart - gap, selStart - gap);
			ic.deleteSurroundingText(count, 0);
			ic.setSelection(selStart - count, selEnd - count);
		}
		ic.endBatchEdit();
	}

	private static String text(CharSequence text) {
		return text == null ? "" : text.toString();
	}

	// The number of chars at the end (or the start) of text that make the given number of UTF-8 bytes.
	private static int chars(String text, long bytes, boolean fromEnd) {
		int count = 0;
		long seen = 0;
		while (seen < bytes && count < text.length()) {
			int at = fromEnd ? text.length() - 1 - count : count;
			char c = text.charAt(at);
			int size;
			if (Character.isSurrogate(c) && count + 1 < text.length()) {
				size = 4;
				count += 2;
			} else {
				size = new String(new char[] {c}).getBytes(StandardCharsets.UTF_8).length;
				count++;
			}
			seen += size;
		}
		return count;
	}

	private void key(InputConnection ic, int sym) {
		switch (sym) {
			case 0xff0d:
			case 0xff8d:
			// The keyboard of the TV gives Select for its action key, for example Go.
			case 0xff60:
				if (!sendDefaultEditorAction(true))
					sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
				return;
			case 0xff08:
				sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
				return;
			case 0xffff:
				sendDownUpKeyEvents(KeyEvent.KEYCODE_FORWARD_DEL);
				return;
			case 0xff09:
				sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB);
				return;
			case 0xff51:
				sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT);
				return;
			case 0xff52:
				sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP);
				return;
			case 0xff53:
				sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT);
				return;
			case 0xff54:
				sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN);
				return;
		}
		int code = sym >= 0x20 && sym <= 0xff ? sym : (sym & 0xff000000) == 0x01000000 ? sym & 0xffffff : -1;
		if (code >= 0x20 && Character.isValidCodePoint(code))
			ic.commitText(new String(Character.toChars(code)), 1);
		else
			Log.i(TAG, "keysym 0x" + Integer.toHexString(sym) + " has no action");
	}
}
