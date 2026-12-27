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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

import com.microproject.i18n.Messages;

import org.apache.commons.collections4.MapIterator;
import org.apache.commons.collections4.bidimap.DualHashBidiMap;
import org.apache.commons.lang3.ObjectUtils;

/**
 * This class manages a fixed list of values and their associated options, similar to an html select
 * It is used by Field class
 */
public class StaticSelect extends Select {
	DualHashBidiMap<Object, Object> stringMap = new DualHashBidiMap<>();
	DualHashBidiMap<Object, Object> objectMap = null;
	Object[] keyArray = null;
	ArrayList<Object> orderedValueList = new ArrayList<>();
	boolean integerValues = true;
	private final LinkedHashMap<String, Object> rawLabels = new LinkedHashMap<>();
	private Locale labelsLocale;
	private long labelsGeneration = -1L;
	
	public StaticSelect() {
	}
	
	public void add(String key, Object value) {
		put(key, value);
	}
	
	public void addOption(SelectOption option) {
		if (integerValues)
			option.value = Integer.valueOf(option.value.toString());
		String rawKey = option.getRawKey();
		putEntry(rawKey == null ? option.key : rawKey, option.value);
		Object staticObject = option.getStaticObject();
		if (staticObject != null) { // if object associated, use it
			if (objectMap == null)
				objectMap = new DualHashBidiMap<>();
			objectMap.put(option.value,staticObject);
		}
	}
	/**
	 * @param arg0
	 * @param arg1
	 * @return
	 */
	public Object put(Object arg0, Object arg1) {
		return putEntry(String.valueOf(arg0), arg1);
	}

	private Object putEntry(String rawKey, Object value) {
		synchronized (this) {
			refreshLocalizedLabels();
			keyArray = null;
			orderedValueList.add(value);
			rawLabels.put(rawKey, value);
			labelsLocale = Locale.getDefault();
			labelsGeneration = Messages.generation();
			return stringMap.put(Messages.getStringOrSelf(rawKey), value);
		}
	}

	/** Rebuilds the label-to-value map from raw keys when the display language changes. */
	private void refreshLocalizedLabels() {
		Locale current = Locale.getDefault();
		long generation = Messages.generation();
		if (current.equals(labelsLocale) && generation == labelsGeneration) return;
		stringMap.clear();
		for (var entry : rawLabels.entrySet())
			stringMap.put(Messages.getStringOrSelf(entry.getKey()), entry.getValue());
		keyArray = null;
		labelsLocale = current;
		labelsGeneration = generation;
	}
	
	public String toString() {
		MapIterator<Object, Object> i = stringMap.mapIterator();
		StringBuilder result = new StringBuilder();
		while (i.hasNext()) {
			i.next();
			result.append("[key]" + i.getKey() + " [value]" + i.getValue() + "\n");
		}
		return result.toString();
	}
	 
	public Object[] getKeyArrayWithoutNull() {
		synchronized(this) {
			refreshLocalizedLabels();
			if (keyArray == null) {
				keyArray = new Object[orderedValueList.size()];
				int index = 0;
				for (Object n : orderedValueList) {
					keyArray[index++] = stringMap.getKey(n);
				}
			}
		}
		return keyArray;
	}
	public List<Object> getValueListWithoutNull() {
		return orderedValueList;
	}

	public Object getValue(Object arg0) throws InvalidChoiceException {
		if (arg0 == EMPTY && isAllowNull())
			return null;
		synchronized (this) { refreshLocalizedLabels(); }
		Object result = stringMap.get(arg0);
		if (result == null)
			throw new InvalidChoiceException(ObjectUtils.toString(arg0));
		return result;
	}

	public Object getKey(Object arg0) {
		synchronized (this) { refreshLocalizedLabels(); }
		return stringMap.getKey(arg0);		
	}

	public boolean isStatic() {
		return true;
	}

	public final boolean isIntegerValues() {
		return integerValues;
	}

	public final void setIntegerValues(boolean integerValues) {
		this.integerValues = integerValues;
	}

	
}
