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
package com.microproject.ui.view.spreadsheet.renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.time.Instant;

import javax.swing.JLabel;
import javax.swing.JTable;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;

/** #2800: indicator icons sit in the middle of the cell, not to the left or top of it. */
class IndicatorsRendererAlignmentTest {
	private static final int CELL_WIDTH = 40;
	private static final int CELL_HEIGHT = 24;

	@Test
	void oneIndicatorIsCentredInTheCell() {
		NormalTask task = task();
		task.setNotes("note");
		assertCentred(render(task), 1);
	}

	@Test
	void twoIndicatorsAreCentredAsAGroupInTheCell() {
		NormalTask task = task();
		task.setNotes("note");
		task.setScheduleConstraint(ConstraintType.Kind.SNET, Instant.parse("2026-12-21T08:00:00Z").toEpochMilli());
		assertCentred(render(task), 2);
	}

	@Test
	void indicatorsCarryTheIconOnly() {
		NormalTask task = task();
		task.setNotes("note");
		Container cell = render(task);
		for (Component child : cell.getComponents()) {
			JLabel icon = (JLabel) child;
			assertTrue(icon.getText() == null || icon.getText().isEmpty(),
				"text beside the icon would shift the icon off the cell centre");
		}
	}

	private static NormalTask task() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("indicators", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		return (NormalTask) project.createLocalTaskNode(null).getImpl();
	}

	private static Container render(NormalTask task) {
		Component cell = new IndicatorsRenderer().getTableCellRendererComponent(new JTable(), task, false, false, 0, 0);
		cell.setSize(CELL_WIDTH, CELL_HEIGHT);
		cell.doLayout();
		return (Container) cell;
	}

	private static void assertCentred(Container cell, int expectedIcons) {
		assertEquals(expectedIcons, cell.getComponentCount());
		Rectangle icons = null;
		for (Component child : cell.getComponents()) {
			JLabel label = (JLabel) child;
			var insets = label.getInsets();
			var icon = new Rectangle(label.getX() + insets.left, label.getY() + insets.top,
				label.getIcon().getIconWidth(), label.getIcon().getIconHeight());
			icons = icons == null ? icon : icons.union(icon);
		}
		double dx = icons.getCenterX() - CELL_WIDTH / 2.0;
		double dy = icons.getCenterY() - CELL_HEIGHT / 2.0;
		assertTrue(Math.abs(dx) <= 1.0, "icons are off the horizontal centre by " + dx + "px: " + icons);
		assertTrue(Math.abs(dy) <= 1.0, "icons are off the vertical centre by " + dy + "px: " + icons);
	}
}
