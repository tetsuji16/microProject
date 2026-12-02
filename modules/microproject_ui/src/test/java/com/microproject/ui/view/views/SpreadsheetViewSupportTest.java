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
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;

import com.microproject.view.configuration.SpreadSheetFieldArray;

class SpreadsheetViewSupportTest {
	@Test
	void defaultTaskFieldsAlwaysResolveToDefinition() {
		assertNotNull(SpreadsheetViewSupport.resolveTaskFields(null));
	}

	@Test
	void projectTaskFieldsTakePrecedenceOverDictionaryDefaults() {
		SpreadSheetFieldArray projectFields = new SpreadSheetFieldArray();

		assertSame(projectFields, SpreadsheetViewSupport.resolveTaskFields(projectFields));
	}

	@Test
	void savedTaskLayoutKeepsItsWrapAndManualWidthChoices() {
		SpreadSheetFieldArray projectFields = SpreadsheetViewSupport.getTaskFields().clone();
		ArrayList<Boolean> wraps = new ArrayList<>();
		ArrayList<Integer> widths = new ArrayList<>();
		ArrayList<Boolean> manualWidths = new ArrayList<>();
		for (int index = 0; index < projectFields.size(); index++) {
			wraps.add(index == 0 ? Boolean.FALSE : Boolean.TRUE);
			widths.add(index == 0 ? 222 : -1);
			manualWidths.add(index == 0);
		}
		projectFields.setHeaderWraps(wraps);
		projectFields.setWidths(widths);
		projectFields.setManualWidths(manualWidths);

		SpreadSheetFieldArray resolved = SpreadsheetViewSupport.resolveTaskFields(projectFields);

		assertSame(projectFields, resolved);
		assertFalse(resolved.isHeaderWrap(0));
		assertTrue(resolved.isHeaderWrap(1));
		assertTrue(resolved.isManualWidth(0));
		assertEquals(222, resolved.getWidth(0));
	}

	@Test
	void defaultTaskFieldsStartWithSingleLineHeadersWithoutChangingDictionaryDefinition() {
		SpreadSheetFieldArray defaults = SpreadsheetViewSupport.getTaskFields();
		SpreadSheetFieldArray fields = SpreadsheetViewSupport.resolveTaskFields(null);

		assertNotNull(defaults);
		assertNotNull(fields);
		assertFalse(fields == defaults);
		for (int index = 0; index < fields.size(); index++)
			assertFalse(fields.isHeaderWrap(index), fields.get(index).getId());
		for (int index = 0; index < defaults.size(); index++)
			assertTrue(defaults.isHeaderWrap(index), defaults.get(index).getId());
	}
}
