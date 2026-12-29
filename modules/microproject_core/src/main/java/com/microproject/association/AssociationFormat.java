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
package com.microproject.association;

import java.util.Collection;

/**
 * Base class for a text formatter for predecessors or assignments. Used by AssociationListFormat
 */
public abstract class AssociationFormat extends java.text.Format{
	private static final long serialVersionUID = -8129104153516685078L;

	protected AssociationFormatParameters parameters;
	public AssociationFormat(AssociationFormatParameters parameters) {
		this.parameters = parameters;
	}
	
	/**
	 * @return Returns the parameters.
	 */
	public AssociationFormatParameters getParameters() {
		return parameters;
	}
	
	/** Optional batch admission hook, before any individual token may create a model object. */
	protected void prepareElements(String[] elements) throws java.text.ParseException { }

	/** Releases any per-list resolution plan, including after a rejected token. */
	protected void finishElements() { }

	protected abstract Collection<?> getContainer(boolean left);
	protected abstract Object createNewObject(boolean left);
}
