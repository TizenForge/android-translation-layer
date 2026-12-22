package android.atl;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The bar near the lower edge for a question or a message of the system. It has the look of the crate tizenforge-dialog. */
final class AtlBar {
	static final int PAGE = 0xff14171d;
	static final int SOFT = 0xffc3c8d1;
	private static final int INK = 0xff0b0d11;
	private static final int ACCENT = 0xffff753a;
	private static final int FACE = 0xff2b2e35;
	private static final Typeface REGULAR = font("LexendDeca-Regular.ttf", Typeface.DEFAULT);
	private static final Typeface STRONG = font("LexendDeca-SemiBold.ttf", Typeface.DEFAULT_BOLD);

	private final Activity activity;
	private final ImageView sign;
	private final TextView title;
	private final TextView detail;
	private final LinearLayout answers;
	private final View progress;

	private static Typeface font(String name, Typeface other) {
		try {
			return Typeface.createFromFile(System.getProperty("atl.font.dir") + "/" + name);
		} catch (RuntimeException e) {
			return other;
		}
	}

	/** Gives the title or a text of a page the font of the bar. */
	static void style(TextView view, boolean strong, int color) {
		view.setTypeface(strong ? STRONG : REGULAR);
		view.setTextColor(color);
	}

	/** The measurements are for a screen that is 1920 pixels wide. */
	private int px(float value) {
		return Math.round(value * activity.getResources().getDisplayMetrics().widthPixels / 1920);
	}

	private static GradientDrawable shape(int color, float radius) {
		GradientDrawable shape = new GradientDrawable();
		shape.setColor(color);
		shape.setCornerRadius(radius);
		return shape;
	}

	private TextView text(float size, boolean strong, int color) {
		TextView view = new TextView(activity);
		style(view, strong, color);
		view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
		view.setIncludeFontPadding(false);
		view.setSingleLine(true);
		view.setEllipsize(TextUtils.TruncateAt.END);
		return view;
	}

	/** Replaces the content of the activity. Its theme must be translucent, so that the app stays visible. */
	AtlBar(Activity activity) {
		this.activity = activity;
		FrameLayout root = new FrameLayout(activity);
		View shade = new View(activity);
		shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0, 0xc0000000}));
		root.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(560), Gravity.BOTTOM));

		FrameLayout bar = new FrameLayout(activity);
		GradientDrawable face = shape(PAGE, px(44));
		face.setStroke(Math.max(1, px(1)), 0x1fffffff);
		bar.setBackground(face);
		bar.setClipToOutline(true);
		FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(px(1400), px(188), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
		place.bottomMargin = px(72);
		root.addView(bar, place);

		LinearLayout row = new LinearLayout(activity);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(px(36), 0, px(40), 0);
		bar.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

		sign = new ImageView(activity);
		sign.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
		sign.setBackground(shape(FACE, px(27)));
		sign.setClipToOutline(true);
		LinearLayout.LayoutParams signPlace = new LinearLayout.LayoutParams(px(112), px(112));
		signPlace.rightMargin = px(28);
		row.addView(sign, signPlace);

		LinearLayout words = new LinearLayout(activity);
		words.setOrientation(LinearLayout.VERTICAL);
		title = text(40, true, Color.WHITE);
		words.addView(title);
		detail = text(24, false, SOFT);
		LinearLayout.LayoutParams detailPlace = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		detailPlace.topMargin = px(10);
		words.addView(detail, detailPlace);
		row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

		answers = new LinearLayout(activity);
		row.addView(answers);

		progress = new Progress(activity);
		progress.setVisibility(View.GONE);
		bar.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(6), Gravity.BOTTOM));

		activity.setContentView(root);
		bar.setTranslationY(px(40));
		root.setAlpha(0);
		root.animate().alpha(1).setDuration(240);
		bar.animate().translationY(0).setDuration(240);
	}

	/** An app without an icon has no sign. */
	void setIcon(Drawable icon) {
		sign.setImageDrawable(icon);
		sign.setVisibility(icon == null ? View.GONE : View.VISIBLE);
	}

	void setText(String text, String line) {
		title.setText(text);
		detail.setText(line);
		detail.setVisibility(TextUtils.isEmpty(line) ? View.GONE : View.VISIBLE);
	}

	void setProgress(boolean shown) {
		progress.setVisibility(shown ? View.VISIBLE : View.GONE);
	}

	/** The first answer gets the focus. */
	void addAnswer(String label, Runnable action) {
		TextView answer = text(28, true, Color.WHITE);
		answer.setText(label);
		answer.setTextColor(new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}}, new int[] {INK, Color.WHITE}));
		StateListDrawable face = new StateListDrawable();
		face.setExitFadeDuration(160);
		face.addState(new int[] {android.R.attr.state_focused}, shape(Color.WHITE, px(42)));
		face.addState(new int[0], shape(0x1affffff, px(42)));
		answer.setBackground(face);
		answer.setGravity(Gravity.CENTER);
		answer.setMinWidth(px(190));
		answer.setPadding(px(46), 0, px(46), 0);
		answer.setFocusable(true);
		answer.setFocusableInTouchMode(true);
		answer.setOnClickListener(view -> action.run());
		LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(84));
		place.leftMargin = px(answers.getChildCount() == 0 ? 28 : 16);
		answers.addView(answer, place);
		if (answers.getChildCount() == 1)
			answer.requestFocus();
	}

	/** A line that moves from left to right, because the amount of work is unknown. */
	private static final class Progress extends View {
		private static final long PERIOD = 1600;
		private final Paint paint = new Paint();

		Progress(Context context) {
			super(context);
			paint.setColor(ACCENT);
		}

		@Override
		protected void onDraw(Canvas canvas) {
			float length = getWidth() * 0.3f;
			float start = (getWidth() + length) * (SystemClock.uptimeMillis() % PERIOD) / PERIOD - length;
			canvas.drawRect(start, 0, start + length, getHeight(), paint);
			postInvalidateOnAnimation();
		}
	}
}
