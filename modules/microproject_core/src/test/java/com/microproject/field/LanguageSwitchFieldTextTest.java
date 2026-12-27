/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.CircularDependencyException;
import com.microproject.configuration.Configuration;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.TimeDistributedConstants;
import com.microproject.model.assignment.contour.AbstractContourBucket;
import com.microproject.model.assignment.contour.PersonalContour;

/** Issue #3592: text that was read in one display language follows the next one. */
class LanguageSwitchFieldTextTest {
	private final Locale previous = Locale.getDefault();

	@AfterEach
	void restore() {
		speak(previous);
	}

	/** Issue #3592: a field name follows the display language; an alias is the user's own text and does not. */
	@ParameterizedTest
	@CsvSource({ "en, ja", "ja, en" })
	void fieldNamesFollowTheDisplayLanguage(String first, String second) {
		speak(Locale.forLanguageTag(first));
		Field name = Configuration.getFieldFromId("Field.name");
		Field custom = Configuration.getFieldFromId("Field.customCost1");
		String nameBefore = name.getName();
		String costBefore = custom.getName();
		assertEquals(Messages.getString("Field.name"), nameBefore);

		speak(Locale.forLanguageTag(second));
		assertEquals(Messages.getString("Field.name"), name.getName());
		assertNotEquals(nameBefore, name.getName());
		assertNotEquals(costBefore, custom.getName());
		assertTrue(custom.getName().endsWith("1"), custom.getName());

		String alias = "Client price";
		custom.setAlias(alias);
		try {
			speak(Locale.forLanguageTag(first));
			assertEquals(alias, custom.getName());
			assertEquals(costBefore, custom.getDefaultName());
		} finally {
			custom.setAlias(null);
		}
	}

	/** Cached dictionary membership stays stable but its displayed alphabetical order is recomputed. */
	@ParameterizedTest
	@CsvSource({ "en, ja", "ja, en" })
	void fieldDictionaryKeepsIdentitiesAndResortsAfterLanguageChange(String first, String second) {
		speak(Locale.forLanguageTag(first));
		var dictionary = Configuration.getInstance().getFieldDictionary();
		var prior = dictionary.getTaskFields();
		var oldIds = prior.stream().map(Field::getId).toList();
		speak(Locale.forLanguageTag(second));
		var current = dictionary.getTaskFields();
		assertEquals(new java.util.HashSet<>(prior), new java.util.HashSet<>(current));
		assertEquals(oldIds, prior.stream().map(Field::getId).toList(), "earlier callers keep their list order");
		assertNotEquals(oldIds, current.stream().map(Field::getId).toList(), "field names change ordering");
		Field cost2 = Configuration.getFieldFromId("Field.customCost2");
		Field cost10 = Configuration.getFieldFromId("Field.customCost10");
		assertTrue(current.indexOf(cost2) < current.indexOf(cost10), "numeric array positions");
		Field middle = Configuration.getFieldFromId("Field.name");
		String old2 = cost2.getAlias(), old10 = cost10.getAlias(), oldMiddle = middle.getAlias();
		try {
			cost2.setAlias("ZZZ custom");
			cost10.setAlias("AAA custom");
			middle.setAlias("MMM custom");
			var aliased = dictionary.getTaskFields();
			assertTrue(aliased.indexOf(cost10) < aliased.indexOf(cost2), "aliases sort by their own labels, not incompatible array indices");
			assertEquals(new java.util.HashSet<>(current), new java.util.HashSet<>(aliased));
			// In the former pair-dependent order, cost2 < cost10 < name < cost2.
			var filterFields = new ArrayList<>(List.of(cost2, middle, cost10));
			filterFields.sort(com.microproject.configuration.FieldDictionary.displayOrder());
			assertEquals(List.of(cost10, middle, cost2), filterFields);
			// Natural sorting also serves Find and Column pickers.
			var naturalFields = new ArrayList<>(List.of(cost2, middle, cost10));
			naturalFields.sort(null);
			assertEquals(filterFields, naturalFields);
			assertTrue(cost10.compareTo(middle) < 0);
			assertTrue(middle.compareTo(cost2) < 0);
			assertTrue(cost10.compareTo(cost2) < 0);
		} finally {
			cost2.setAlias(old2);
			cost10.setAlias(old10);
			middle.setAlias(oldMiddle);
		}
	}

	/** Issue #3592: the chart legend and the other texts that were read once are read at use. */
	@ParameterizedTest
	@CsvSource({ "en, ja", "ja, en" })
	void legendAndMessageTextsFollowTheDisplayLanguage(String first, String second) {
		speak(Locale.forLanguageTag(first));
		List<String> before = texts();
		Object marker = TimeDistributedConstants.OVERALLOCATED;

		speak(Locale.forLanguageTag(second));
		assertSame(marker, TimeDistributedConstants.OVERALLOCATED);
		List<String> after = texts();
		assertEquals(List.of(Messages.getString("Text.Overallocated"), Messages.getString("Text.Selected"),
			Messages.getString("Text.OtherProjects"), Messages.getString("Text.ThisProject"),
			Messages.getString("Field.percentAlloc"), Messages.getString("Field.remainingWork"),
			Messages.getString("Field.remainingCost"), Messages.getString("PersonalContour.personal"),
			Messages.getString("Message.importCircularLink")), after);
		for (int i = 0; i < before.size(); i++)
			assertNotEquals(before.get(i), after.get(i));
	}

	private static List<String> texts() {
		List<String> result = new ArrayList<>();
		for (Object constant : new Object[] { TimeDistributedConstants.OVERALLOCATED, TimeDistributedConstants.SELECTED,
				TimeDistributedConstants.OTHER_PROJECTS, TimeDistributedConstants.THIS_PROJECT,
				TimeDistributedConstants.PERCENT_ALLOC, TimeDistributedConstants.REMAINING_WORK,
				TimeDistributedConstants.REMAINING_COST })
			result.add(TimeDistributedConstants.label(constant));
		result.add(PersonalContour.getInstance(new AbstractContourBucket[0]).getName());
		result.add(CircularDependencyException.runtimeExceptionText());
		return result;
	}

	private static void speak(Locale language) {
		Locale.setDefault(language);
		Messages.reset();
	}
}
