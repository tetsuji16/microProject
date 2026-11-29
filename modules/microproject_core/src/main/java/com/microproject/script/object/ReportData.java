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
import java.util.ArrayList;
import java.util.List;

/**
 * Script-visible table of report rows.
 *
 * <p>{@code field} is an {@link ArrayList} of rows, each row a {@link List} of cell
 * values in column order; {@link #add(List)} appends one row. The declared type
 * {@code ArrayList<List<Object>>} is part of the serialized shape and must not be
 * widened or narrowed. This is a different contract from {@link Row#getValues()}, which
 * stays a raw list.
 *
 * <p>Serialized inside script data: the class name, {@code serialVersionUID}, and the
 * field name {@code field} with its erased type are persisted contract.
 */
public class ReportData implements Serializable {
	private static final long serialVersionUID = 7661171774472765421L;
	ArrayList<List<Object>> field = new ArrayList<List<Object>>();

	


	public ArrayList<List<Object>> getField() {
		return field;
	}
	
	public void add(List<Object> row) {
		field.add(row);
	}
}
