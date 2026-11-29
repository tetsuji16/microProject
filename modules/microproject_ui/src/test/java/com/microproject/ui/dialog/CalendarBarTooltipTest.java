/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class CalendarBarTooltipTest {
	@Test
	void htmlShowsNameDatesPercentAndResources() {
		String text = CalendarBarTooltip.html("Design", "2026-01-05", "2026-01-09", "50%", "Ann, Bob");
		assertTrue(text.startsWith("<html>"));
		assertTrue(text.contains("<b>Design</b>"));
		assertTrue(text.contains("2026-01-05 → 2026-01-09"));
		assertTrue(text.contains(Messages.getString("Field.percentComplete") + ": 50%"));
		assertTrue(text.contains(Messages.getString("Field.resourceNames") + ": Ann, Bob"));
	}

	@Test
	void htmlEscapesValuesAndShowsDashWithoutResources() {
		String text = CalendarBarTooltip.html("A <b>&</b> B", "s", "f", "0%", "R&D <x>");
		assertFalse(text.contains("A <b>&</b> B"));
		assertTrue(text.contains("A &lt;b&gt;&amp;&lt;/b&gt; B"));
		assertTrue(text.contains("R&amp;D &lt;x&gt;"));
		assertTrue(CalendarBarTooltip.html("T", "s", "f", "0%", "").contains(Messages.getString("Field.resourceNames") + ": -"));
		assertTrue(CalendarBarTooltip.html("T", "s", "f", "0%", null).contains(": -</html>"));
	}

	@Test
	void forTaskReportsRoundedPercentComplete() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("tooltip", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Build");
		task.setDuration(10L * com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		task.setPercentComplete(0.5);
		project.recalculate();
		String text = CalendarBarTooltip.forTask(task);
		assertTrue(text.contains("<b>Build</b>"));
		assertTrue(text.contains("50%"));
		assertTrue(text.contains("→"));
	}
}
