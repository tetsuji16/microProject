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
package com.microproject.field;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.util.Arrays;
import java.util.Objects;

import com.microproject.transaction.ProjectMutationState;


/**
 * Custom fields and their bounds.  The bounds are set from config file by corresponding fields
 */
public class CustomFieldsImpl implements CustomFields, Serializable, Cloneable {
	private static final long serialVersionUID = 5261977799072199015L;

	public static int NUM_COST = 10;
	public static int NUM_DATE = 10;
	public static int NUM_DURATION = 10;
	public static int NUM_FINISH = 10;
	public static int NUM_FLAG = 20;
	public static int NUM_NUMBER = 20;
	public static int NUM_START = 10;	
	public static int NUM_TEXT = 30;
	
	
	protected double cost[];
	protected long date[];
	protected long duration[];
	protected long finish[];
	protected boolean flag[];
	protected double number[];
	protected long start[];
	protected String text[];

	private transient long scalarRevision;

	/** Detached scalar values. Missing slots read as zero or null without resizing a legacy array. */
	public static final class ScalarSnapshot {
		private final long revision;
		private final long[] durations;
		private final double[] numbers;
		private final double[] costs;
		private final boolean[] flags;
		private final String[] texts;
		private final long[] dates;
		private final long[] finishes;
		private final long[] starts;

		private ScalarSnapshot(CustomFieldsImpl source) {
			revision = source.scalarRevision;
			costs = source.cost == null ? null : Arrays.copyOf(source.cost, Math.min(NUM_COST, source.cost.length));
			flags = source.flag == null ? null : Arrays.copyOf(source.flag, Math.min(NUM_FLAG, source.flag.length));
			durations = source.duration == null ? null
				: Arrays.copyOf(source.duration, Math.min(NUM_DURATION, source.duration.length));
			numbers = source.number == null ? null
				: Arrays.copyOf(source.number, Math.min(NUM_NUMBER, source.number.length));
			texts = source.text == null ? null
				: Arrays.copyOf(source.text, Math.min(NUM_TEXT, source.text.length));
			dates = source.date == null ? null : Arrays.copyOf(source.date, Math.min(NUM_DATE, source.date.length));
			finishes = source.finish == null ? null
				: Arrays.copyOf(source.finish, Math.min(NUM_FINISH, source.finish.length));
			starts = source.start == null ? null : Arrays.copyOf(source.start, Math.min(NUM_START, source.start.length));
		}

		/** Only the capture bracket needs the revision, to detect changes during serialization. */
		public boolean matches(CustomFieldsImpl live, boolean duringCapture) {
			if (duringCapture && revision != live.scalarRevision) return false;
			if (!sameDoubles(costs, live.cost, NUM_COST) || !sameDoubles(numbers, live.number, NUM_NUMBER))
				return false;
			if (flags != null || live.flag != null)
				for (int i = 0; i < NUM_FLAG; i++)
					if (flagAt(flags, i) != flagAt(live.flag, i)) return false;
			if (durations != null || live.duration != null)
				for (int i = 0; i < NUM_DURATION; i++)
					if (durationAt(durations, i) != durationAt(live.duration, i)) return false;
			if (texts != null || live.text != null)
				for (int i = 0; i < NUM_TEXT; i++)
					if (!Objects.equals(textAt(texts, i), textAt(live.text, i))) return false;
			return sameLongs(dates, live.date, NUM_DATE) && sameLongs(finishes, live.finish, NUM_FINISH)
				&& sameLongs(starts, live.start, NUM_START);
		}

		private static boolean sameDoubles(double[] captured, double[] live, int count) {
			if (captured == null && live == null) return true;
			for (int i = 0; i < count; i++)
				if (bits(captured, i) != bits(live, i)) return false;
			return true;
		}

		private static boolean sameLongs(long[] captured, long[] live, int count) {
			if (captured == null && live == null) return true;
			for (int i = 0; i < count; i++)
				if (durationAt(captured, i) != durationAt(live, i)) return false;
			return true;
		}
	}

	/** Call within the document mutation coordinator, together with the other task fields. */
	public ScalarSnapshot scalarSnapshot() {
		return new ScalarSnapshot(this);
	}

	private static long bits(double[] values, int i) {
		return values == null || i >= values.length ? 0L : Double.doubleToRawLongBits(values[i]);
	}

	private static boolean flagAt(boolean[] values, int i) {
		return values != null && i < values.length && values[i];
	}

	private static long durationAt(long[] values, int i) {
		return values == null || i >= values.length ? 0L : values[i];
	}

	private static String textAt(String[] values, int i) {
		return values == null || i >= values.length ? null : values[i];
	}

	public void serialize(ObjectOutputStream s) throws IOException {
	    s.writeObject(cost);
	    s.writeObject(date);
	    s.writeObject(duration);
	    s.writeObject(finish);
	    s.writeObject(flag);
	    s.writeObject(number);
	    s.writeObject(start);
	    s.writeObject(text);
	}
	
	//call init to complete initialization
	public static CustomFieldsImpl deserialize(ObjectInputStream s) throws IOException, ClassNotFoundException  {
		CustomFieldsImpl c=new CustomFieldsImpl();
	    c.cost=(double[])s.readObject();
	    c.date=(long[])s.readObject();
	    c.duration=(long[])s.readObject();
	    c.finish=(long[])s.readObject();
	    c.flag=(boolean[])s.readObject();
	    c.number=(double[])s.readObject();
	    c.start=(long[])s.readObject();
	    c.text=(String[])s.readObject();
	    return c;
	}
	
	public Object clone(){
		CustomFieldsImpl cf=new CustomFieldsImpl();
		
		if (cost==null) cf.cost=null;
		else{
			cf.cost=new double[cost.length];
			System.arraycopy(cost,0,cf.cost,0,cost.length);
		}
		if (date==null) cf.date=null;
		else{
			cf.date=new long[date.length];
			System.arraycopy(date,0,cf.date,0,date.length);
		}	
		if (duration==null) cf.duration=null;
		else{
			cf.duration=new long[duration.length];
			System.arraycopy(duration,0,cf.duration,0,duration.length);
		}
		if (finish==null) cf.finish=null;
		else{
			cf.finish=new long[finish.length];
			System.arraycopy(finish,0,cf.finish,0,finish.length);
		}		
		if (flag==null) cf.flag=null;
		else{
			cf.flag=new boolean[flag.length];
			System.arraycopy(flag,0,cf.flag,0,flag.length);
		}
		if (number==null) cf.number=null;
		else{
			cf.number=new double[number.length];
			System.arraycopy(number,0,cf.number,0,number.length);
		}
		if (start==null) cf.start=null;
		else{
			cf.start=new long[start.length];
			System.arraycopy(start,0,cf.start,0,start.length);
		}
		if (text==null) cf.text=null;
		else{
			cf.text = text.clone();
		}
		return cf;
	}
	
	public CustomFieldsImpl() {
	}
	
	public double getCustomCost(int i) {
		if (cost == null) return 0.0D;
		Objects.checkIndex(i, NUM_COST);
		return i < cost.length ? cost[i] : 0.0D;
	}
	public void setCustomCost(int i, double cost) {
		ProjectMutationState.coordinated(() -> {
			Objects.checkIndex(i, NUM_COST);
			if (this.cost == null) this.cost = new double[NUM_COST];
			else if (this.cost.length != NUM_COST) this.cost = Arrays.copyOf(this.cost, NUM_COST);
			if (bits(this.cost, i) != Double.doubleToRawLongBits(cost)) scalarRevision++;
			this.cost[i] = cost;
		});
	}
	public long getCustomDate(int i) {
		if (date == null) return 0;
		Objects.checkIndex(i, NUM_DATE);
		return durationAt(date, i);
	}
	public void setCustomDate(int i, long date) {
		ProjectMutationState.coordinated(() -> {
			Objects.checkIndex(i, NUM_DATE);
			if (this.date == null) this.date = new long[NUM_DATE];
			else if (this.date.length != NUM_DATE) this.date = Arrays.copyOf(this.date, NUM_DATE);
			if (this.date[i] != date) scalarRevision++;
			this.date[i] = date;
		});
	}
	public long getCustomDuration(int i) {
		if (duration == null) return 0;
		Objects.checkIndex(i, NUM_DURATION);
		return durationAt(duration, i);
	}

	public void setCustomDuration(int i, long duration) {
		ProjectMutationState.coordinated(() -> {
			if (this.duration == null) this.duration = new long[NUM_DURATION];
			else if (this.duration.length != NUM_DURATION) this.duration = Arrays.copyOf(this.duration, NUM_DURATION);
			if (this.duration[i] != duration) scalarRevision++;
			this.duration[i] = duration;
		});
	}
	public long getCustomFinish(int i) {
		if (finish == null) return 0;
		Objects.checkIndex(i, NUM_FINISH);
		return durationAt(finish, i);
	}
	public void setCustomFinish(int i, long finish) {
		ProjectMutationState.coordinated(() -> {
			Objects.checkIndex(i, NUM_FINISH);
			if (this.finish == null) this.finish = new long[NUM_FINISH];
			else if (this.finish.length != NUM_FINISH) this.finish = Arrays.copyOf(this.finish, NUM_FINISH);
			if (this.finish[i] != finish) scalarRevision++;
			this.finish[i] = finish;
		});
	}
	public boolean getCustomFlag(int i) {
		if (flag == null) return false;
		Objects.checkIndex(i, NUM_FLAG);
		return flagAt(flag, i);
	}
	public void setCustomFlag(int i, boolean flag) {
		ProjectMutationState.coordinated(() -> {
			Objects.checkIndex(i, NUM_FLAG);
			if (this.flag == null) this.flag = new boolean[NUM_FLAG];
			else if (this.flag.length != NUM_FLAG) this.flag = Arrays.copyOf(this.flag, NUM_FLAG);
			if (this.flag[i] != flag) scalarRevision++;
			this.flag[i] = flag;
		});
	}
	public double getCustomNumber(int i) {
		if (number == null) return 0.0D;
		Objects.checkIndex(i, NUM_NUMBER);
		return i < number.length ? number[i] : 0.0D;
	}

	public void setCustomNumber(int i, double number) {
		ProjectMutationState.coordinated(() -> {
			if (this.number == null) this.number = new double[NUM_NUMBER];
			else if (this.number.length != NUM_NUMBER) this.number = Arrays.copyOf(this.number, NUM_NUMBER);
			if (bits(this.number, i) != Double.doubleToRawLongBits(number)) scalarRevision++;
			this.number[i] = number;
		});
	}
	public long getCustomStart(int i) {
		if (start == null) return 0;
		Objects.checkIndex(i, NUM_START);
		return durationAt(start, i);
	}
	public void setCustomStart(int i, long start) {
		ProjectMutationState.coordinated(() -> {
			Objects.checkIndex(i, NUM_START);
			if (this.start == null) this.start = new long[NUM_START];
			else if (this.start.length != NUM_START) this.start = Arrays.copyOf(this.start, NUM_START);
			if (this.start[i] != start) scalarRevision++;
			this.start[i] = start;
		});
	}
	public String getCustomText(int i) {
		if (text == null) return null;
		Objects.checkIndex(i, NUM_TEXT);
		return textAt(text, i);
	}

	public void setCustomText(int i, String text) {
		ProjectMutationState.coordinated(() -> {
			Objects.checkIndex(i, NUM_TEXT);
			if (Objects.equals(textAt(this.text, i), text)) return;
			if (this.text == null) this.text = new String[NUM_TEXT];
			else if (this.text.length < NUM_TEXT) this.text = Arrays.copyOf(this.text, NUM_TEXT);
			this.text[i] = text;
			scalarRevision++;
		});
	}
}
