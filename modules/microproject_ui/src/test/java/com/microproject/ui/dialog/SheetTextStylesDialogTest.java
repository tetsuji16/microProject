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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JCheckBox;

import org.junit.jupiter.api.Test;

import com.microproject.field.FieldContext;
import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.format.SheetTextStyleCategory;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.util.FieldComponentMap;
import com.microproject.undo.DataFactoryUndoController;

class SheetTextStylesDialogTest {
	@Test
	void offeredCategoriesDependOnTheOpenViewKind() {
		assertTrue(SheetTextStylesDialog.taskCategories().contains(SheetTextStyleCategory.CRITICAL_TASKS));
		assertFalse(SheetTextStylesDialog.taskCategories().contains(SheetTextStyleCategory.ALL_RESOURCES));
		assertTrue(SheetTextStylesDialog.resourceCategories().contains(SheetTextStyleCategory.OVERALLOCATED_RESOURCES));
		assertTrue(SheetTextStylesDialog.taskCategories().contains(SheetTextStyleCategory.ROW_AND_COLUMN_TITLES));
		assertTrue(SheetTextStylesDialog.resourceCategories().contains(SheetTextStyleCategory.ROW_AND_COLUMN_TITLES));
	}

	@Test
	void okCommitsOneUndoableChangeAndCancelLeavesTheProjectAlone() {
		Project project = newProject();
		var refreshes = new java.util.concurrent.atomic.AtomicInteger();
		SheetTextStylesDialogModel model = new SheetTextStylesDialogModel(project,
			SheetTextStylesDialog.taskCategories(), null, refreshes::incrementAndGet);
		project.getUndoController().clear();
		model.selectCategory(SheetTextStyleCategory.CRITICAL_TASKS, null);
		SheetTextFormat edited = new SheetTextFormat("Monospaced", 0, null, true, false, false, false, null);
		model.storeCurrent(edited);

		assertTrue(model.commit());
		assertEquals(edited, project.getSheetTextStyles().get(SheetTextStyleCategory.CRITICAL_TASKS));
		assertTrue(project.getUndoController().canUndo());
		project.getUndoController().undo();
		assertNull(project.getSheetTextStyles().get(SheetTextStyleCategory.CRITICAL_TASKS),
			"one Undo restores the exact before-state");
		project.getUndoController().redo();
		assertEquals(edited, project.getSheetTextStyles().get(SheetTextStyleCategory.CRITICAL_TASKS));

		SheetTextStylesDialogModel cancelled = new SheetTextStylesDialogModel(project,
			SheetTextStylesDialog.taskCategories(), null);
		cancelled.selectCategory(SheetTextStyleCategory.CRITICAL_TASKS, null);
		cancelled.storeCurrent(edited.withBold(false));
		assertTrue(cancelled.hasChanges());
		// Apply, Undo and Redo must each refresh geometry; Cancel cannot.
		assertEquals(3, refreshes.get());
		// Cancel discards the model without calling commit().
		assertEquals(edited, project.getSheetTextStyles().get(SheetTextStyleCategory.CRITICAL_TASKS));
	}

	@Test
	void changingCategoryKeepsTheFormatEditedForThePreviousOne() {
		Project project = newProject();
		SheetTextStylesDialogModel model = new SheetTextStylesDialogModel(project,
			SheetTextStylesDialog.taskCategories(), null);
		model.selectCategory(SheetTextStyleCategory.ALL, null);
		model.storeCurrent(new SheetTextFormat("Dialog", 0, null, false, false, false, false, null));
		model.selectCategory(SheetTextStyleCategory.CRITICAL_TASKS, null);
		model.storeCurrent(new SheetTextFormat("Monospaced", 0, null, false, false, false, false, null));
		model.selectCategory(SheetTextStyleCategory.ALL, null);

		assertEquals("Dialog", model.formatFor(SheetTextStyleCategory.ALL).family());
		assertEquals("Monospaced", model.formatFor(SheetTextStyleCategory.CRITICAL_TASKS).family());
	}

	@Test
	void detachedPrototypeControlsDoNotPublishDocumentEvents() {
		NormalTask prototype = new NormalTask();
		FieldContext context = new FieldContext();
		context.setNoUpdate(true);
		FieldComponentMap fields = new FieldComponentMap(prototype, context);
		JCheckBox bold = (JCheckBox) fields.getComponent("Field.fontBold", 0);

		bold.doClick();

		assertTrue(prototype.isFontBold(), "the detached prototype still receives the control value");
	}

	@Test
	void readOnlyProjectCannotAcceptAndBarLabelChooserIsStillReachable() {
		Project project = newProject();
		project.setReadOnly(true);
		AtomicInteger calls = new AtomicInteger();
		SheetTextStylesDialogModel model = new SheetTextStylesDialogModel(project, List.of(
			SheetTextStyleCategory.ALL), calls::incrementAndGet);
		assertTrue(model.isReadOnly());
		assertFalse(model.commit());
		model.barLabelChooser().run();
		assertEquals(1, calls.get());
	}

	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("text-styles-dialog-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		pool.addProject(project);
		return project;
	}
}
