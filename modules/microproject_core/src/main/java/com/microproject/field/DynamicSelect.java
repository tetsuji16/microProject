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

import java.lang.reflect.Method;


import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.Collection;
import java.util.List;

import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;

import com.microproject.util.ClassUtils;

/**
 * This class represents a set of choices where the list of choices and the finder are specified via reflection.
 * It is used by Fields. Both methods take the edited object, or null when there is none, because the same text can
 * stand for another choice in another document: {@code list} is {@code (Object target) -> Collection} and
 * {@code finder} is {@code (Object target, String text) -> Collection} with every choice that the text can mean.
 */
public class DynamicSelect extends Select {
	private static final Logger logger = Logger.getLogger(DynamicSelect.class.getName());
	/**
	 * 
	 */
	public DynamicSelect() {
		super();
	}
	
	public Object[] getKeyArrayWithoutNull() {
		return getKeyArrayWithoutNull(null);
	}

	@Override
	protected Object[] getKeyArrayWithoutNull(Object target) {
		try {
			return ((Collection<?>) listMethod.invoke(null, target)).toArray();
		} catch (Exception e) {
			logger.severe("error calling keyArrayFromMethod for:" + listMethod);
			return null;
		}
	}
	
	public List<Object> getValueListWithoutNull(){
		throw new RuntimeException ("Not implemented");
	}
	
	private Method listMethod = null;
	private Method finderMethod = null;
	public void setList(String methodName) {
		listMethod = ClassUtils.staticMethodFromFullName(methodName, new Class<?>[] {Object.class});
		if (listMethod == null)
			logger.severe("invalid method in select:" + methodName);
	}
	public void setFinder(String finderName) {
		finderMethod = ClassUtils.staticMethodFromFullName(finderName, new Class<?>[] {Object.class, String.class});
		if (finderMethod == null)
			logger.severe("invalid method in select:" + finderName);
	}

	public Object getValue(Object arg0) throws InvalidChoiceException  {
		return getValue(arg0, null);
	}

	@Override
	public Object getValue(Object arg0, Object target) throws InvalidChoiceException  {
		if (arg0 == null)
			return null;
		String name = arg0.toString();
		if (StringUtils.isEmpty(name))
			return null;
		Collection<?> found = find(target, name);
		if (found.size() > 1)
			throw new AmbiguousChoiceException(name);
		if (!found.isEmpty())
			return found.iterator().next();
		if (!isAllowNull() || name != EMPTY)
			throw new InvalidChoiceException(name);
		return null;
	}
	public Object getKey(Object arg0) {
		return ObjectUtils.toString(arg0);
	}

	private Collection<?> find(Object target, String name) {
		try {
			return (Collection<?>) finderMethod.invoke(null, target, name);
		} catch (Exception e) {
			logger.log(Level.SEVERE, "error calling finder:" + finderMethod, e);
			return List.of();
		}
	}
	public boolean isStatic() {
		return false;
	}

}
