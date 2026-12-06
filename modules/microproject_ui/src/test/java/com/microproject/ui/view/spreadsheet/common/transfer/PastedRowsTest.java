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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.field.FieldParseException;
import com.microproject.node.Node;

class PastedRowsTest {

	private static Node node() {
		return (Node) java.lang.reflect.Proxy.newProxyInstance(Node.class.getClassLoader(), new Class<?>[] { Node.class }, (proxy, method, args) -> method.getName().equals("equals") ? proxy == args[0] : method.getName().equals("hashCode") ? System.identityHashCode(proxy) : null);
	}

	@Test
	void failedRowIsReportedByIndexAndTheOtherRowsStillParse() {
		Node first = node();
		Node third = node();
		List<List<String>> rows = List.of(List.of("a"), List.of("bad"), List.of("c"));
		PastedRows result = PastedRows.parse(rows, cells -> switch (cells.get(0)) {
			case "a" -> first;
			case "c" -> third;
			default -> throw new FieldParseException("bad row");
		});
		assertEquals(List.of(first, third), result.nodes());
		assertEquals(List.of(1), result.failedRows());
		assertEquals(1, result.failedCount());
		assertTrue(result.hasFailures());
	}

	@Test
	void blankRowIsSkippedWithoutCountingAsAFailure() {
		Node only = node();
		PastedRows result = PastedRows.parse(List.of(List.of(""), List.of("x")), cells -> cells.get(0).isEmpty() ? null : only);
		assertEquals(1, result.nodes().size());
		assertSame(only, result.nodes().get(0));
		assertFalse(result.hasFailures());
		assertEquals(0, result.failedCount());
	}

	@Test
	void everyRowFailingYieldsNoNodesAndAllIndices() {
		PastedRows result = PastedRows.parse(List.of(List.of("x"), List.of("y")), cells -> {
			throw new FieldParseException("no");
		});
		assertTrue(result.nodes().isEmpty());
		assertEquals(List.of(0, 1), result.failedRows());
	}
}
