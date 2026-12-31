/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.datatype;

import java.text.FieldPosition;
import java.text.Format;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.Locale;

import com.microproject.i18n.Symbols;
import com.microproject.options.ScheduleOption;
import com.microproject.util.ClassUtils;

/**
 *
 */
public class RateFormat extends Format implements TimeUnit {
	private static final long serialVersionUID = 4352787358487177904L;

	// NumberFormat/DecimalFormat is not thread-safe; always use a fresh instance
	// per call instead of a shared static one (issue #184).
	private static NumberFormat moneyFormat() {
		return Money.getMoneyFormatInstance(); // creates a new instance per call
	}
	private static NumberFormat numberFormat() {
		return NumberFormat.getNumberInstance(Locale.getDefault());
	}
	private static NumberFormat percentFormat() {
		return NumberFormat.getPercentInstance();
	}

	private static final class Holder {
		static final RateFormat INSTANCE = new RateFormat(null,false,false,true);
		static final RateFormat MONEY_INSTANCE = new RateFormat(null,true,false,true);
		static final RateFormat PERCENT_INSTANCE = new RateFormat(null,false,true,true);
		static final RateFormat NON_TEMPORAL_INSTANCE = new RateFormat(null,false,false,false);
	}
	private String timeUnitLabel;
	private boolean money;
	public boolean percent;
	private boolean temporal;
	/** Selects precise fixed-amount money for material and cost resource editors. */
	public interface FixedCostContext {
		boolean isFixedCostRate();
	}

	private transient boolean fixedCost;

	public boolean isFixedCost() {
		return fixedCost;
	}

	public static RateFormat getInstance(Object object, boolean money, boolean percent, boolean temporal) {
		if (money && object instanceof FixedCostContext cost && cost.isFixedCostRate()) {
			RateFormat format = new RateFormat(null, true, false, false);
			format.fixedCost = true;
			return format;
		}
		String timeUnit = unitLabelOfObject(object);
		if (percent)
			return Holder.PERCENT_INSTANCE;
		if (timeUnit != null)
			return new RateFormat(timeUnit, money,false,temporal);
		if (money)
			return Holder.MONEY_INSTANCE;
		else if (temporal)
			return Holder.INSTANCE;
		else
			return Holder.NON_TEMPORAL_INSTANCE;
	}
	
	public static String unitLabelOfObject(Object object) {
		String result = null;
		if (object instanceof String label) {
			result = label;
		} else if (object instanceof CanSupplyRateUnit rateUnit) {
			result = rateUnit.getTimeUnitLabel();
			if (result == null)
				result = "";
		}
		return result;
	}
	/**
	 * 
	 */
	private RateFormat(String timeUnitLabel, boolean money, boolean percent, boolean temporal) {
		super();
		this.money = money;
		this.percent = percent;
		this.timeUnitLabel = timeUnitLabel;
		this.temporal = temporal;
	}
	private static double unitFactor(int type, DurationDefaults defaults) {
		return defaults == null ? Duration.timeUnitFactor(type) : Duration.timeUnitFactor(type, defaults);
	}

	/**
	 * Parse an entire percentage token, including a bare number interpreted as a
	 * percentage. The existing general-purpose parser accepts prefixes; a text
	 * field authoring an assignment must instead reject unconsumed characters.
	 */
	public static Rate parseCompletePercent(String text) {
		String token = com.microproject.util.FullWidthInput.normalize(text).strip();
		if (token.startsWith("+")) token = token.substring(1);
		ParsePosition pos = new ParsePosition(0);
		Double value = PercentFormat.parsePercent(token, pos);
		if (value == null || !Double.isFinite(value) || pos.getIndex() != token.length()) return null;
		return new Rate(value.doubleValue(), TimeUnit.PERCENT);
	}

	public Object parseObject(String rateString, ParsePosition pos) {
		return parseObject(rateString, pos, null);
	}

	public Object parseObject(String rateString, ParsePosition pos, DurationDefaults defaults) {
		rateString = com.microproject.util.FullWidthInput.normalize(rateString);
		if (rateString.isEmpty() || pos.getIndex() < 0 || pos.getIndex() >= rateString.length())
			return null;
		
		int inputStart = pos.getIndex();
		if (rateString.charAt(pos.getIndex()) == '+') // if string begins with + sign, ignore it
			pos.setIndex(pos.getIndex()+1);
				
		Number numberResult = null;
		if (percent) {
			int start = pos.getIndex();
			numberResult = PercentFormat.parsePercent(rateString, pos);
			if (numberResult != null && !rateString.substring(pos.getIndex()).isBlank()) {
				// "50 junk" is not 50%
				pos.setErrorIndex(pos.getIndex());
				pos.setIndex(start);
				numberResult = null;
			}
			if (numberResult == null)
				return null;
			pos.setIndex(rateString.length());
			return new Rate(numberResult.doubleValue(),TimeUnit.PERCENT);
		}

		numberResult = NumberText.parse(money ? moneyFormat() : numberFormat(), rateString, pos);
		if (numberResult == null)
			return refuse(pos, inputStart);
		double rate = numberResult.doubleValue();
		String durationPart = rateString.substring(pos.getIndex());
		durationPart = durationPart.trim();
		
		// at this point, we have the number and are now focusing on the suffix
		int type = TimeUnit.NON_TEMPORAL;
		if (fixedCost && !durationPart.isEmpty()) return refuse(pos, inputStart);
		// A material amount is shown with its unit, which can itself contain a slash.
		String label = timeUnitLabel == null ? "" : com.microproject.util.FullWidthInput.normalize(timeUnitLabel).trim();
		if (durationPart.regionMatches(true, 0, label, 0, label.length()))
			durationPart = durationPart.substring(label.length()).trim();
		int slashIndex = durationPart.indexOf(Symbols.SLASH);
		String word = slashIndex < 0 ? durationPart : durationPart.substring(0, slashIndex);
		// The quantity of a material without a unit name may be typed with any unit, as in "Steel[2 kg]".
		boolean anyUnit = !money && !temporal && label.isEmpty() && !word.isEmpty() && !Character.isDigit(word.charAt(0));
		if (!word.isEmpty() && !anyUnit) return refuse(pos, inputStart); // "5 junk" is not 5
		if (slashIndex == -1) { // if no slash
			if (timeUnitLabel == null && temporal) // temporal types use default
				type = getDefaultType();
		} else {
			durationPart = "1" + durationPart.substring(slashIndex+1,durationPart.length());// replace the slash with a 1
			Duration duration = defaults == null
				? (Duration) DurationFormat.getInstance().parseObject(durationPart, new ParsePosition(0))
				: (Duration) DurationFormat.getProjectInstance().parseObject(durationPart, new ParsePosition(0), defaults);
			if (duration == null)
				return refuse(pos, inputStart);
			type = Duration.getEffectiveType(duration.getEncodedMillis());
		}
		rate /= unitFactor(type, defaults);
		pos.setIndex(rateString.length());
		return new Rate(rate,type);
	}

	private static Object refuse(ParsePosition pos, int start) {
		pos.setErrorIndex(Math.max(start, pos.getIndex()));
		pos.setIndex(start);
		return null;
	}

	public StringBuffer format(Object rateObject, StringBuffer toAppendTo, FieldPosition pos) {
		return format(rateObject, toAppendTo, pos, null);
	}

	public StringBuffer format(Object rateObject, StringBuffer toAppendTo, FieldPosition pos, DurationDefaults defaults) {

		if (rateObject == null)
			return toAppendTo;
		else if (rateObject == ClassUtils.defaultRate)
			return toAppendTo; // do nothing
		else if (rateObject == ClassUtils.defaultUnitlessRate)
			return toAppendTo;
		
		Rate rate = (Rate)rateObject;
		double rateValue = rate.getValue();
		int type = rate.getTimeUnit();
		if (type == TimeUnit.NONE && temporal) // if no unit, use default
			type = getDefaultType();

		if (percent) {
			percentFormat().format(Double.valueOf(rateValue),toAppendTo,pos);
		} else {
			rateValue *= unitFactor(type, defaults);
			if (money) {
				NumberFormat format = moneyFormat();
				if (fixedCost && Double.isFinite(rateValue)) {
					// Keep the entered precision when the table editor is populated again.
					format.setMaximumFractionDigits(340);
					format.format(java.math.BigDecimal.valueOf(rateValue), toAppendTo, pos);
				} else {
					format.format(Double.valueOf(rateValue),toAppendTo,pos);
				}
			} else {
				numberFormat().format(Double.valueOf(rateValue),toAppendTo,pos);
				if (timeUnitLabel != null && !timeUnitLabel.equals(""))
					toAppendTo.append(" " + timeUnitLabel);
			}
	
			if (type != TimeUnit.NON_TEMPORAL) { // if value is expressed in duration
				toAppendTo.append(Symbols.SLASH);
				String unit = DurationFormat.formatTypeUnit(type);
				toAppendTo.append(unit);
			} 
		}
		return toAppendTo;
	}

	public String format(Object rateObject, DurationDefaults defaults) {
		return format(rateObject, new StringBuffer(), new FieldPosition(0), defaults).toString();
	}
	
	private int getDefaultType() {
		return ScheduleOption.getInstance().getRateEnteredIn();
	}
}
