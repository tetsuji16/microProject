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

import java.util.ArrayList;

import com.microproject.configuration.Dictionary;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.i18n.Messages;

final class SpreadsheetViewSupport {
	private SpreadsheetViewSupport() {
	}

	static SpreadSheetFieldArray getProjectFields() {
		return (SpreadSheetFieldArray) Dictionary.get(SpreadSheetCategories.projectSpreadsheetCategory,
				Messages.getString("Spreadsheet.Project.default")); //$NON-NLS-1$
	}

	static SpreadSheetFieldArray getResourceFields() {
		return (SpreadSheetFieldArray) Dictionary.get(SpreadSheetCategories.resourceSpreadsheetCategory,
				Messages.getString("Spreadsheet.Resource.entryWorkResources")); //$NON-NLS-1$
	}

	static SpreadSheetFieldArray getTaskFields() {
		return getTaskFields("Spreadsheet.Task.entry"); //$NON-NLS-1$
	}

	static SpreadSheetFieldArray getTaskFields(String messageKey) {
		return (SpreadSheetFieldArray) Dictionary.get(SpreadSheetCategories.taskSpreadsheetCategory,
				Messages.getString(messageKey));
	}

	static SpreadSheetFieldArray resolveTaskFields(SpreadSheetFieldArray projectFields) {
		if (projectFields != null)
			return projectFields;
		SpreadSheetFieldArray defaults = getTaskFields();
		SpreadSheetFieldArray fields = defaults != null ? defaults.clone() : new SpreadSheetFieldArray();
		ArrayList<Boolean> headerWraps = new ArrayList<>(fields.size());
		for (int index = 0; index < fields.size(); index++)
			headerWraps.add(Boolean.FALSE);
		fields.setHeaderWraps(headerWraps);
		return fields;
	}

	static void cleanup(SpreadSheet spreadSheet) {
		if (spreadSheet != null) {
			spreadSheet.cleanUp();
		}
	}
}
