/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.spreadsheet.ReplaceCellsCommand;

class CommonSpreadSheetReplaceTest {
	@Test
	void replacesEveryOccurrenceIgnoringCaseUnlessMatchCaseIsOn() {
		assertEquals("X b X", ReplaceCellsCommand.replaceText("a b A", "a", "X", false));
		assertEquals("X b A", ReplaceCellsCommand.replaceText("a b A", "a", "X", true));
	}

	@Test
	void treatsTheSearchAndTheReplacementAsPlainText() {
		assertEquals("c$1d", ReplaceCellsCommand.replaceText("c.*d", ".*", "$1", false));
		assertEquals("abc", ReplaceCellsCommand.replaceText("a(b)c", "(b)", "b", true));
	}
}
