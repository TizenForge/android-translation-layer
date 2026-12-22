package test.junit;

import android.test.InstrumentationTestCase;
import android.text.Layout;
import android.text.PrecomputedText;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.widget.TextView;

public class TextMetricsParamsTest extends InstrumentationTestCase {
	private TextView view() {
		return new TextView(getInstrumentation().getTargetContext());
	}

	public void testParamsHaveTheValuesOfTheView() {
		TextView view = view();
		view.setTextSize(30);
		view.setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED);
		view.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_FULL);
		PrecomputedText.Params params = view.getTextMetricsParams();
		assertEquals(view.getTextSize(), params.getTextPaint().getTextSize());
		assertEquals(Layout.BREAK_STRATEGY_BALANCED, params.getBreakStrategy());
		assertEquals(Layout.HYPHENATION_FREQUENCY_FULL, params.getHyphenationFrequency());
		assertSame(TextDirectionHeuristics.FIRSTSTRONG_LTR, params.getTextDirection());
	}

	public void testParamsHaveACopyOfThePaint() {
		TextView view = view();
		assertNotSame(view.getPaint(), view.getTextMetricsParams().getTextPaint());
		assertEquals(view.getTextMetricsParams(), view.getTextMetricsParams());
	}

	public void testSetParamsChangesTheView() {
		TextPaint paint = new TextPaint();
		paint.setTextSize(47);
		PrecomputedText.Params params = new PrecomputedText.Params.Builder(paint)
				.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
				.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
				.setTextDirection(TextDirectionHeuristics.LTR)
				.build();
		TextView view = view();
		view.setTextMetricsParams(params);
		assertEquals(47f, view.getTextSize());
		assertEquals(Layout.BREAK_STRATEGY_SIMPLE, view.getBreakStrategy());
		assertEquals(Layout.HYPHENATION_FREQUENCY_NONE, view.getHyphenationFrequency());
	}

	public void testTextDirectionComesFromTheViewAndNotFromTheParams() {
		TextView view = view();
		view.setTextMetricsParams(new PrecomputedText.Params.Builder(new TextPaint())
				.setTextDirection(TextDirectionHeuristics.RTL)
				.build());
		assertSame(TextDirectionHeuristics.FIRSTSTRONG_LTR, view.getTextMetricsParams().getTextDirection());
	}

	public void testPrecomputedTextIsShown() {
		TextView view = view();
		view.setText(PrecomputedText.create("one two", view.getTextMetricsParams()));
		assertEquals("one two", view.getText().toString());
	}
}
