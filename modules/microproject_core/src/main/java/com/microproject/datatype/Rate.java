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

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;

import com.microproject.options.ScheduleOption;

/**
 * 
 */
public final class Rate implements Comparable<Object>, Serializable, Cloneable {
	/**
	 * 
	 */
	private static final long serialVersionUID = -1748666535067764189L;
	double value = 0.0D;
	int timeUnit = ScheduleOption.getInstance().getRateEnteredIn(); // used for formatting
	
	public final double getValue() {
		return value;
	}
	public final void setValue(double rate) {
		this.value = rate;
	}
	public final int getTimeUnit() {
		return timeUnit;
	}
	public final void setTimeUnit(int timeUnit) {
		this.timeUnit = timeUnit;
	}
	public boolean isNonTemporal() {
		return timeUnit == TimeUnit.NON_TEMPORAL;
	}
	
	public Rate() {
	}

	public Rate(double value) {
		this.value = value;
	}
	public Rate(double value, int timeUnit) {
		this.value = value;
		this.timeUnit = timeUnit;
	}
	public int compareTo(Object arg0) {
		if (!(arg0 instanceof Rate rate))
			throw new IllegalArgumentException();
		int result = Double.compare(value, rate.value);
		if (result != 0)
			return result;
		return Integer.compare(timeUnit, rate.timeUnit);
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj)
			return true;
		if (!(obj instanceof Rate rate))
			return false;
		return compareTo(rate) == 0;
	}

	@Override
	public int hashCode() {
		return 31 * Double.hashCode(value) + timeUnit;
	}
	
	public String toString() {
		return RateFormat.getInstance(null, false,false,true).format(this);
	}
	
	/**
	 * Working milliseconds in the unit a cost rate is quoted in. A year of pay is 52 working weeks,
	 * the length project files use when they store a yearly rate per hour (#3027); the other units are
	 * those of {@link Duration#timeUnitFactor(int, DurationDefaults)}.
	 */
	public static double costUnitFactor(int unit, DurationDefaults defaults) {
		if (defaults == null)
			defaults = DurationDefaults.from(com.microproject.options.CalendarOption.getInstance());
		return unit == TimeUnit.YEARS ? 52D * Duration.timeUnitFactor(TimeUnit.WEEKS, defaults)
			: Duration.timeUnitFactor(unit, defaults);
	}

	public void makeUnitless() {
		value *= Duration.timeUnitFactor(timeUnit);
		timeUnit = TimeUnit.NON_TEMPORAL;
	}
	
	
	public void serialize(ObjectOutputStream s) throws IOException {
	    s.writeDouble(value);
	    s.writeInt(timeUnit);
	}
	
	public static Rate deserialize(ObjectInputStream s) throws IOException, ClassNotFoundException  {
	    return new Rate(s.readDouble(),s.readInt());
	}

	public Object clone() {
		try {
			return super.clone();
		} catch (CloneNotSupportedException e) {
			throw new InternalError();
		}
	}

	
}
