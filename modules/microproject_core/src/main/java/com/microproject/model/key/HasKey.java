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
package com.microproject.model.key;

import java.util.Date;

import com.microproject.persistence.data.DataObject;

/**
 * Contract for named data objects with IDs and unique identifiers.
 * Implementations may use local identifiers when they belong to a local project.
 */
public interface HasKey extends HasName, HasId, DataObject {

	/** Returns this object's ID. */
	long getId();
	/** Sets this object's ID. */
	void setId(long id);
	/** Returns this object's unique identifier. */
	long getUniqueId();
	/** Sets this object's unique identifier. */
	void setUniqueId(long id);

	/** Returns the creation date recorded for this object. */
	Date getCreated();
	/** Sets the creation date recorded for this object. */
	void setCreated(Date created);

	/** Assigns a new unique identifier when the current identifier can be renumbered.
	 * @param localOnly whether only a local identifier may be changed
	 * @return whether a new unique identifier was assigned
	 */
	boolean renumber(boolean localOnly);

	/** Returns whether this object uses local identifiers. */
	boolean isLocal();
	/** Sets whether this object uses local identifiers. */
	void setLocal(boolean local);

}
