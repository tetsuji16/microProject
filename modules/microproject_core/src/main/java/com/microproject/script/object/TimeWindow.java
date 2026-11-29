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
package com.microproject.script.object;

import java.io.Serializable;

import com.microproject.timescale.CalendarUtil;

/**
 * Time interval used by script timelines.
 *
 * <p>{@code s} and {@code e} are GMT-read milliseconds as defined by
 * {@code docs/architecture/ADR-0003-date-time-api.md}. The field defaults describe an
 * empty window ({@code s} at {@link Long#MAX_VALUE}, {@code e} at {@code 0}).
 * {@link #contains(long)} treats both bounds as inside the window and returns
 * {@code -1} before the start, {@code 1} after the end, and {@code 0} inside, so an
 * untouched window contains nothing.
 *
 * <p>{@link #clone()} returns an independent copy with the same id and bounds, and
 * {@link #calculateCenter()} returns the midpoint of the stored bounds.
 *
 * <p>Serialized inside script data: the class name, {@code serialVersionUID}, and the
 * field names {@code id}, {@code s}, {@code e} are persisted contract.
 */
public class TimeWindow implements Serializable,Cloneable{
	static final long serialVersionUID = 188292819192063L;
	protected int id;
	protected long s=Long.MAX_VALUE,e=0;

	public long getE() {
		return e;
	}

	public void setE(long e) {
		this.e = e;
	}

	public int getId() {
		return id;
	}

	public void setId(int id) {
		this.id = id;
	}

	public long getS() {
		return s;
	}

	public void setS(long s) {
		this.s = s;
	}

	public String toString(){
		return "{id: "+id+", s: "+CalendarUtil.toString(s)+", e: "+CalendarUtil.toString(e)+"}";
	}

	//not get as it's not part of the bean
	public long calculateCenter(){
		return (s+e)/2;
	}
	public int contains(long t){
		if (t<s) return -1;
		else if (t>e) return 1;
		else return 0;
	}

	public Object clone(){
		try {
			return super.clone();
		} catch (CloneNotSupportedException e) {
			throw new InternalError();
		}

	}


}
