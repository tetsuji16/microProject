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
