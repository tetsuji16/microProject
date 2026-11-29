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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Font;

import org.junit.jupiter.api.Test;

import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.format.SheetTextStyleCategory;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.TaskFontStyle;
import com.microproject.undo.DataFactoryUndoController;

class SheetTextStyleRendererTest {
	private static final Font FALLBACK = new Font(Font.DIALOG, Font.PLAIN, 12);

	@Test
	void onlyCriticalTaskRowsUseTheCriticalCategoryFont() {
		Project project = newProject();
		SheetTextStyles styles = SheetTextStyles.empty();
		styles.set(SheetTextStyleCategory.CRITICAL_TASKS,
			new SheetTextFormat(null, 0, null, true, false, false, false, null));
		project.setSheetTextStyles(styles);
		NormalTask critical = addTask(project, "Critical");
		critical.setDuration(10L * 8L * 60L * 60L * 1000L);
		NormalTask normal = addTask(project, "Normal");
		project.recalculate();
		assertTrue(critical.isCritical());
		assertFalse(normal.isCritical());

		Font criticalFont = TaskFontStyle.resolveFont(critical, FALLBACK, SheetTextStyles.resolve(critical));
		Font normalFont = TaskFontStyle.resolveFont(normal, FALLBACK, SheetTextStyles.resolve(normal));
		assertTrue(criticalFont.isBold());
		assertFalse(normalFont.isBold());
		assertEquals(FALLBACK, normalFont, "a non-critical row keeps the view default font");
	}

	@Test
	void perTaskFormatWinsOverTheCategoryFormat() {
		Project project = newProject();
		SheetTextStyles styles = SheetTextStyles.empty();
		styles.set(SheetTextStyleCategory.CRITICAL_TASKS,
			new SheetTextFormat("Dialog", 12, 0x123456, true, false, false, false, 0xABCDEF));
		project.setSheetTextStyles(styles);
		NormalTask task = addTask(project, "Formatted");
		task.setDuration(10L * 8L * 60L * 60L * 1000L);
		project.recalculate();
		assertTrue(task.isCritical());
		task.setFontFamily("Monospaced");
		task.setFontSize(18);
		task.setFontColor(0x654321);
		SheetTextFormat category = SheetTextStyles.resolve(task);

		Font font = TaskFontStyle.resolveFont(task, FALLBACK, category);
		assertEquals("Monospaced", font.getFamily());
		assertEquals(18, font.getSize());
		assertTrue(font.isBold(), "flags without a tri-state are combined");
		assertEquals(new Color(0x654321), TaskFontStyle.resolveColor(task, Color.BLACK, category));
		assertEquals(new Color(0xABCDEF), TaskFontStyle.resolveBackground(task, null, category));
	}

	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("sheet-text-style-render-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		pool.addProject(project);
		return project;
	}

	private static NormalTask addTask(Project project, String name) {
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(8L * 60L * 60L * 1000L);
		return task;
	}
}
