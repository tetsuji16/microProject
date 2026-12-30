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
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Currency;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.Money;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/** The custom report summary line formats work and cost like the sheet cells (issue #1851). */
@ResourceLock(Resources.LOCALE)
class CustomReportSummaryTextTest {
	private static final long HOUR = 60L * 60L * 1000L;

	@ParameterizedTest
	@ValueSource(strings = {"en-US", "ja-JP", "de-DE"})
	void eightHourTaskWorkIsShownInHoursNotMilliseconds(String language) throws Exception {
		try (var locale = LocaleOracleFixture.use(language)) {
			NormalTask task = assignedTask(DurationDefaults.PRODUCT_DEFAULTS, 8.0D);
			assertEquals(8L * HOUR, Duration.millis(task.getWork(null)));
			String text = CustomReportDialogBox.summaryText(1, 0.0D, task.getWork(null),
				task.getProject().getDurationDefaults());
			assertTrue(text.endsWith(locale.workLabel() + ": " + locale.eightHours()), text);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"en-US", "ja-JP", "de-DE"})
	void workFollowsTheProjectDayLengthAndWorkUnit(String language) throws Exception {
		try (var locale = LocaleOracleFixture.use(language)) {
			DurationDefaults sixHourDayInDays = new DurationDefaults(360.0D, 1800.0D, 20.0D, TimeUnit.HOURS, TimeUnit.DAYS);
			NormalTask task = assignedTask(sixHourDayInDays, 12.0D);
			String text = CustomReportDialogBox.summaryText(1, 0.0D, task.getWork(null),
				task.getProject().getDurationDefaults());
			assertTrue(text.endsWith(locale.workLabel() + ": " + locale.twoDays()), text);
		}
	}

	@Test
	void costUsesThePreferredCurrencyLikeTheSheetCells() {
		String original = Money.getPreferredCurrencyCode();
		Locale locale = Locale.getDefault();
		try {
			Locale.setDefault(Locale.US);
			Money.setPreferredCurrencyCode("USD");
			String text = CustomReportDialogBox.summaryText(2, 1234.5D, 0L, DurationDefaults.PRODUCT_DEFAULTS);
			String sheetCost = Money.formatCurrency(1234.5D, false);
			assertTrue(text.startsWith("2 tasks  |  Cost: " + sheetCost + "  |  Work: "), text);
			assertTrue(text.contains(Currency.getInstance("USD").getSymbol()), text);
		} finally {
			Money.setPreferredCurrencyCode(original);
			Locale.setDefault(locale);
		}
	}

	@Test
	void summaryLineFollowsTheDisplayLanguageAndNumber() {
		Locale locale = Locale.getDefault();
		try {
			Locale.setDefault(Locale.US);
			assertTrue(summaryLine(1).startsWith("1 task  |  Cost: "), summaryLine(1));
			assertTrue(summaryLine(2).startsWith("2 tasks  |  Cost: "), summaryLine(2));
			assertTrue(summaryLine(0).startsWith("0 tasks  |  Cost: "), summaryLine(0));
			Locale.setDefault(Locale.JAPAN);
			assertTrue(summaryLine(9).startsWith("タスク 9 件  |  コスト: "), summaryLine(9));
			assertTrue(summaryLine(9).contains("  |  作業時間: "), summaryLine(9));
		} finally {
			Locale.setDefault(locale);
		}
	}

	private static String summaryLine(int count) {
		return CustomReportDialogBox.summaryText(count, 0.0D, 0L, DurationDefaults.PRODUCT_DEFAULTS);
	}

	private static NormalTask assignedTask(DurationDefaults defaults, double hours) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("report-summary", undo), undo);
		project.setDurationDefaults(defaults);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Summary task");
		task.setDuration(Duration.getInstance(hours, TimeUnit.HOURS, defaults));
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName("Worker");
		AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, null);
		project.recalculate();
		return task;
	}
}
