/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DependencySuggestionQueryTest {
	/** Task names in the document; a query matches when a name contains it, as the candidate list does. */
	private static final List<String> TASKS = List.of("Kickoff", "Process", "Staff", "Phase-2", "Phase+1", "3D model",
		"2nd review", "Design");
	private static final Predicate<String> MATCHES = query -> TASKS.stream()
		.anyMatch(name -> name.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)));

	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource(delimiter = '|', value = {
		// a task name whose end looks like a link type or lag stays whole while it matches a task
		"Kickoff|Kickoff",
		"Process|Process",
		"Staff|Staff",
		"Phase-2|Phase-2",
		"Phase+1|Phase+1",
		"3D model|3D model",
		"2nd review|2nd review",
		// an ID query ends where the ID ends
		"12|12",
		"12FS|12",
		"12ff+2d|12",
		"12 SS|12",
		"12-1d|12",
		"1.2.3|1.2.3",
		"１２|１２",
		// after a name, a type or lag that no task name continues with is the link's own suffix
		"DesignSS+1d|Design",
		"Kickoff FF|Kickoff",
		"Design -1d|Design",
	})
	void theQueryCoversTheTaskReferenceOnly(String text, String query) {
		DependencySuggestionSupport.Range range = DependencySuggestionSupport.queryAt(text, 1, MATCHES);
		assertEquals(query, range.text());
		assertEquals(0, range.start());
		assertEquals(query.length(), range.end());
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "12FS|4", "Kickoff FF|10", "Design -1d|10", "DesignSS+1d|8" })
	void theCaretOnALinkTypeOrLagOffersNoQuery(String text, int caret) {
		assertNull(DependencySuggestionSupport.queryAt(text, caret, MATCHES));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "3, Kickoff|5|Kickoff", "Kickoff, 7FF|1|Kickoff", "Kickoff, 7FF|10|7" })
	void eachListItemIsQueriedOnItsOwn(String text, int caret, String query) {
		assertEquals(query, DependencySuggestionSupport.queryAt(text, caret, MATCHES).text());
	}
}
