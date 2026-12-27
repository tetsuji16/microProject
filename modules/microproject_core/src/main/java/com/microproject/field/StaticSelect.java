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
import java.util.List;

import com.microproject.i18n.Messages;

import org.apache.commons.collections4.MapIterator;
import org.apache.commons.collections4.bidimap.DualHashBidiMap;
import org.apache.commons.lang3.ObjectUtils;

/**
 * This class manages a fixed list of values and their associated options, similar to an html select
 * It is used by Field class
 */
public class StaticSelect extends Select {
	/** One choice as it was added; {@code messageKey} is null for a label that is not translated. */
	private record Choice(Object label, String messageKey, Object value) {}

	/** The labels of one display language. Never changed after it is published, so readers need no lock. */
	private record Labels(long generation, DualHashBidiMap<Object, Object> valueByLabel) {}

	private final List<Choice> choices = new ArrayList<>();
	private volatile Labels labels; // null until the choices are read
	DualHashBidiMap<Object, Object> objectMap = null;
	ArrayList<Object> orderedValueList = new ArrayList<>();
	boolean integerValues = true;
	
	public StaticSelect() {
	}
	
	public void add(String key, Object value) {
		put(key, value);
	}
	
	public void addOption(SelectOption option) {
		if (integerValues)
			option.value = Integer.valueOf(option.value.toString());
		addChoice(new Choice(option.key, option.getMessageKey(), option.value));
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
		Object previous = valueByLabel().get(arg0);
		addChoice(new Choice(arg0, null, arg1));
		return previous;
	}

	private synchronized void addChoice(Choice choice) {
		choices.add(choice);
		orderedValueList.add(choice.value());
		labels = null;
	}

	/** The choices by their labels in the display language; the labels are read again once the language changed. */
	private DualHashBidiMap<Object, Object> valueByLabel() {
		Labels current = labels;
		if (current == null || current.generation() != Messages.generation()) {
			synchronized (this) {
				current = readLabels();
				labels = current;
			}
		}
		return current.valueByLabel();
	}

	private Labels readLabels() {
		long generation = Messages.generation();
		DualHashBidiMap<Object, Object> valueByLabel = new DualHashBidiMap<>();
		for (Choice choice : choices)
			valueByLabel.put(choice.messageKey() == null ? choice.label() : Messages.getStringOrSelf(choice.messageKey()),
				choice.value());
		return new Labels(generation, valueByLabel);
	}
	
	public String toString() {
		MapIterator<Object, Object> i = valueByLabel().mapIterator();
		StringBuilder result = new StringBuilder();
		while (i.hasNext()) {
			i.next();
			result.append("[key]" + i.getKey() + " [value]" + i.getValue() + "\n");
		}
		return result.toString();
	}
	 
	public Object[] getKeyArrayWithoutNull() {
		DualHashBidiMap<Object, Object> current = valueByLabel();
		return orderedValueList.stream().map(current::getKey).toArray();
	}
	public List<Object> getValueListWithoutNull() {
		return orderedValueList;
	}

	public Object getValue(Object arg0) throws InvalidChoiceException {
		if (arg0 == EMPTY && isAllowNull())
			return null;
		Object result = valueByLabel().get(arg0);
		if (result == null)
			throw new InvalidChoiceException(ObjectUtils.toString(arg0));
		return result;
	}

	public Object getKey(Object arg0) {
		return valueByLabel().getKey(arg0);		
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
