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
package com.microproject.ui.dialog.options;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.datatype.DurationDefaults;

class CalendarDialogBoxTest {
	@Test
	void applyFormToDefaultCopiesTheEditedCalendarSettings() {
		CalendarOption defaultOption = CalendarOption.getDefaultInstance();
		double originalHoursPerDay = defaultOption.getHoursPerDay();
		double originalHoursPerWeek = defaultOption.getHoursPerWeek();
		double originalDaysPerMonth = defaultOption.getDaysPerMonth();
		boolean originalShowTimeInDates = defaultOption.isShowTimeInDates();
		int originalDefaultStartHour = defaultOption.getDefaultStartHour();
		int originalDefaultEndHour = defaultOption.getDefaultEndHour();

		try {
			CalendarOption sourceOption = CalendarOption.getNewInstance();
			sourceOption.setHoursPerDay(6.5);
			sourceOption.setHoursPerWeek(32.0);
			sourceOption.setDaysPerMonth(18.0);
			sourceOption.setShowTimeInDates(true);
			sourceOption.setDefaultStartHour(9);
			sourceOption.setDefaultEndHour(16);

			CalendarDialogBox.Form form = new CalendarDialogBox.Form(sourceOption);
			CalendarDialogBox.applyFormToDefault(form);

			assertEquals(6.5, defaultOption.getHoursPerDay());
			assertEquals(32.0, defaultOption.getHoursPerWeek());
			assertEquals(18.0, defaultOption.getDaysPerMonth());
			assertTrue(defaultOption.isShowTimeInDates());
			assertEquals(9, defaultOption.getDefaultStartHour());
			assertEquals(16, defaultOption.getDefaultEndHour());
		} finally {
			defaultOption.setHoursPerDay(originalHoursPerDay);
			defaultOption.setHoursPerWeek(originalHoursPerWeek);
			defaultOption.setDaysPerMonth(originalDaysPerMonth);
			defaultOption.setShowTimeInDates(originalShowTimeInDates);
			defaultOption.setDefaultStartHour(originalDefaultStartHour);
			defaultOption.setDefaultEndHour(originalDefaultEndHour);
		}
	}

	/** DurationDefaults throws for a zero conversion value, so the spinner must not offer 0 (issue #984 d). */
	@Test
	void durationConversionSpinnersRejectZeroAndAcceptTheDurationDefaultsContract() {
		javax.swing.SpinnerNumberModel model = CalendarDialogBox.positiveSpinnerModel(0.0, 24.0, 0.5);
		assertEquals(CalendarDialogBox.MIN_POSITIVE, ((Number) model.getValue()).doubleValue(), "stored 0 is lifted");
		assertEquals(CalendarDialogBox.MIN_POSITIVE, ((Number) model.getMinimum()).doubleValue());
		double minimum = ((Number) model.getMinimum()).doubleValue();
		org.junit.jupiter.api.Assertions.assertDoesNotThrow(() ->
			new com.microproject.datatype.DurationDefaults(minimum * 60.0D, minimum * 60.0D, minimum));
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
			() -> new com.microproject.datatype.DurationDefaults(0.0D, 60.0D, 1.0D));
		assertEquals(24.0, ((Number) CalendarDialogBox.positiveSpinnerModel(99.0, 24.0, 0.5).getValue()).doubleValue());
	}

	/**
	 * Simulates the Calendar Options dialog OK flow (issue #2145):
	 * - Project has its own calendar option
	 * - Dialog edits the option
	 * - On OK, a new option is created and set on both global instance and project
	 * - Project's durationDefaults and default start/end times are updated from the new option
	 */
	@Test
	void calendarOptionsDialogUpdatesProjectCalendarOptionAndDerivedValues() {
		CalendarOption originalGlobalInstance = CalendarOption.getInstance();
		try {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			ResourcePool pool = ResourcePool.createRourcePool("calendar options test", undo);
			Project project = Project.createProject(pool, undo);

			// Give the project its own calendar option (different from global default)
			CalendarOption projectOption = CalendarOption.getNewInstance();
			projectOption.setHoursPerDay(7.0);
			projectOption.setHoursPerWeek(35.0);
			projectOption.setDaysPerMonth(21.0);
			projectOption.setDefaultStartHour(9);
			projectOption.setDefaultEndHour(17);
			project.setCalendarOption(projectOption);

			// Verify initial state
			DurationDefaults originalDefaults = project.getDurationDefaults();
			assertEquals(7.0 * 60.0, originalDefaults.minutesPerDay(), 0.1);
			assertEquals(35.0 * 60.0, originalDefaults.minutesPerWeek(), 0.1);
			assertEquals(21.0, originalDefaults.daysPerMonth(), 0.001);
			assertEquals(9, project.getDefaultStartTime().getHour());
			assertEquals(17, project.getDefaultFinishTime().getHour());

			// Simulate the dialog OK flow: create form with edited values, copy to new option,
			// set global instance, and call project.setCalendarOption()
			CalendarOption editedOption = CalendarOption.getNewInstance();
			editedOption.setHoursPerDay(6.0);
			editedOption.setHoursPerWeek(30.0);
			editedOption.setDaysPerMonth(20.0);
			editedOption.setDefaultStartHour(8);
			editedOption.setDefaultEndHour(16);
			editedOption.setShowTimeInDates(true);

			CalendarDialogBox.Form form = new CalendarDialogBox.Form(editedOption);
			CalendarOption newOption = CalendarOption.getNewInstance();
			form.copyToOption(newOption);
			CalendarOption.setInstance(newOption);
			project.setCalendarOption(newOption);

			// Verify project's calendar option is the new option
			assertSame(newOption, project.getCalendarOption(), "project should reference the new option");

			// Verify durationDefaults is updated from the new option
			DurationDefaults updatedDefaults = project.getDurationDefaults();
			assertEquals(6.0 * 60.0, updatedDefaults.minutesPerDay(), 0.1, "minutesPerDay should be updated");
			assertEquals(30.0 * 60.0, updatedDefaults.minutesPerWeek(), 0.1, "minutesPerWeek should be updated");
			assertEquals(20.0, updatedDefaults.daysPerMonth(), 0.001, "daysPerMonth should be updated");

			// Verify default start/end times are updated from the new option
			assertEquals(8, project.getDefaultStartTime().getHour(), "default start hour should be updated");
			assertEquals(16, project.getDefaultFinishTime().getHour(), "default finish hour should be updated");

			// Verify global instance is the new option
			assertSame(newOption, CalendarOption.getInstance(), "global instance should be updated");

			// Verify the new option is distinct from the original project option
			assertNotSame(projectOption, newOption, "new option should be a different instance");
		} finally {
			CalendarOption.setInstance(originalGlobalInstance);
		}
	}

	/**
	 * Verifies that editing a project that shares the default instance creates a project-specific
	 * option and does not modify the default instance (issue #2145).
	 */
	@Test
	void calendarOptionsDialogDoesNotModifyDefaultInstanceWhenProjectSharesIt() {
		CalendarOption originalGlobalInstance = CalendarOption.getInstance();
		try {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			ResourcePool pool = ResourcePool.createRourcePool("default instance test", undo);
			Project project = Project.createProject(pool, undo);

			// New project shares the default instance (calendarOption == getDefaultInstance())
			CalendarOption defaultInstance = CalendarOption.getDefaultInstance();
			assertSame(defaultInstance, project.getCalendarOption(), "new project should share default instance");

			// Capture original default instance values
			double originalHoursPerDay = defaultInstance.getHoursPerDay();
			double originalHoursPerWeek = defaultInstance.getHoursPerWeek();
			int originalDefaultStartHour = defaultInstance.getDefaultStartHour();

			// Simulate dialog OK flow with edited values
			CalendarOption editedOption = CalendarOption.getNewInstance();
			editedOption.setHoursPerDay(7.5);
			editedOption.setHoursPerWeek(37.5);
			editedOption.setDefaultStartHour(10);

			CalendarDialogBox.Form form = new CalendarDialogBox.Form(editedOption);
			CalendarOption newOption = CalendarOption.getNewInstance();
			form.copyToOption(newOption);
			CalendarOption.setInstance(newOption);
			project.setCalendarOption(newOption);

			// Verify project now has its own option (not the default instance)
			assertNotSame(defaultInstance, project.getCalendarOption(), "project should have its own option after edit");
			assertSame(newOption, project.getCalendarOption(), "project should reference the new option");

			// Verify default instance is UNCHANGED
			assertEquals(originalHoursPerDay, defaultInstance.getHoursPerDay(), "default instance hoursPerDay should be unchanged");
			assertEquals(originalHoursPerWeek, defaultInstance.getHoursPerWeek(), "default instance hoursPerWeek should be unchanged");
			assertEquals(originalDefaultStartHour, defaultInstance.getDefaultStartHour(), "default instance start hour should be unchanged");

			// Verify global instance is the new option
			assertSame(newOption, CalendarOption.getInstance(), "global instance should be updated to new option");

			// Verify project's derived values are from the new option
			assertEquals(7.5 * 60.0, project.getDurationDefaults().minutesPerDay(), 0.1);
			assertEquals(10, project.getDefaultStartTime().getHour());
		} finally {
			CalendarOption.setInstance(originalGlobalInstance);
		}
	}
}
