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
package com.microproject.ui.view.spreadsheet.common.transfer;

import java.util.ArrayList;
import java.util.List;

import com.microproject.field.FieldParseException;
import com.microproject.node.Node;

/**
 * The outcome of parsing clipboard rows into nodes: the nodes that parsed, and the zero-based indices of the rows
 * that did not, so a caller can see a failed row instead of having it dropped silently. Blank rows are skipped and
 * count as neither.
 */
public record PastedRows(List<Node> nodes, List<Integer> failedRows) {

	/** Turns one clipboard row into a node; returns null for a blank row, throws for a row that cannot be parsed. */
	@FunctionalInterface
	public interface RowParser {
		Node parse(List<String> cells) throws FieldParseException;
	}

	public PastedRows {
		nodes = List.copyOf(nodes);
		failedRows = List.copyOf(failedRows);
	}

	public static PastedRows parse(List<List<String>> rows, RowParser parser) {
		List<Node> nodes = new ArrayList<>(rows.size());
		List<Integer> failed = new ArrayList<>();
		for (int i = 0; i < rows.size(); i++) {
			try {
				Node node = parser.parse(rows.get(i));
				if (node != null)
					nodes.add(node);
			} catch (FieldParseException e) {
				failed.add(i);
			}
		}
		return new PastedRows(nodes, failed);
	}

	public int failedCount() {
		return failedRows.size();
	}

	public boolean hasFailures() {
		return !failedRows.isEmpty();
	}
}
