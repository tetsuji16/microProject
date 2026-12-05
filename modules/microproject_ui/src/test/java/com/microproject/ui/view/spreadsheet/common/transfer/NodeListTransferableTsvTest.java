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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class NodeListTransferableTsvTest {

	@Test
	void specialCharactersSurviveRoundTrip() {
		List<List<String>> rows = List.of(
				List.of("tab\there", "line1\nline2", "say \"hi\"", ""),
				List.of(" padded ", "a\r\nb", "", "plain"),
				List.of("", "", "", ""));
		String text = NodeListTransferable.formatRows(rows);
		assertEquals(rows, NodeListTransferable.parseRows(text));
	}

	@Test
	void plainCellsStayUnquotedAndTabSeparated() {
		String text = NodeListTransferable.formatRows(List.of(List.of("a", "b"), List.of("c", "d")));
		assertEquals("a\tb\nc\td\n", text);
	}

	@Test
	void parsesSpreadsheetClipboardWithCrLfAndQuotedCells() {
		List<List<String>> rows = NodeListTransferable.parseRows("x\t\"multi\r\nline\"\r\n\"q\"\"t\"\ty\r\n");
		assertEquals(List.of(List.of("x", "multi\r\nline"), List.of("q\"t", "y")), rows);
	}

	@Test
	void malformedQuotingYieldsNoRows() {
		assertTrue(NodeListTransferable.parseRows("\"unterminated\tcell").isEmpty());
	}
}
