/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SheetNameTarget;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

class InformationPaneTest {
	@Test void taskNameUsesTheOriginalNode() throws Exception {
		SwingUtilities.invokeAndWait(() -> verifyName(false));
	}

	@Test void resourceNameUsesTheOriginalNode() throws Exception {
		SwingUtilities.invokeAndWait(() -> verifyName(true));
	}

	private static void verifyName(boolean resources) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("pane", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		if (resources) {
			((ResourceImpl) pool.createScriptedResource()).setName("Before");
			((ResourceImpl) pool.createScriptedResource()).setName("Other");
		} else {
			for (String name : new String[]{"Before", "Other"}) {
				var task = project.createScriptedTask();
				task.setName(name);
				project.connectTask(task);
				project.getTaskOutlines().addToAll(task, null);
			}
		}
		project.recalculate();
		String category = resources ? SpreadSheetCategories.resourceSpreadsheetCategory
			: SpreadSheetCategories.taskSpreadsheetCategory;
		var reference = resources ? NodeModelCacheFactory.createResourceNodeModelCache(pool, project.getResourceModel())
			: NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "pane-test", null);
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(category);
		SpreadSheetUtils.setFieldsAndContext(sheet, cache, category,
			resources ? "Spreadsheet.Resource.entryWorkResources" : "Spreadsheet.Task.entry", true);
		cache.update();
		var node = sheet.getNodeAtViewRow(0);
		sheet.setRowSelectionInterval(0, 0);
		assertNull(SheetNameTarget.selected(project, sheet, false, false));
		var target = SheetNameTarget.selected(project, sheet, !resources, resources);
		assertNotNull(target);
		var otherUndo = new DataFactoryUndoController();
		Project other = Project.createProject(ResourcePool.createRourcePool("other", otherUndo), otherUndo);
		other.initialize(false, false);
		assertNull(SheetNameTarget.selected(other, sheet, !resources, resources));
		other.dispose();
		undo.discardAllEdits();
		assertEquals("Before", target.value());
		assertTrue(target.owned());
		assertTrue(target.editable());
		sheet.clearSelection();
		assertNull(SheetNameTarget.selected(project, sheet, !resources, resources));
		sheet.setRowSelectionInterval(0, 1);
		assertNull(SheetNameTarget.selected(project, sheet, !resources, resources));
		sheet.setRowSelectionInterval(1, 1);
		assertNotSame(node, sheet.singleSelectedNode());
		assertFalse(target.write("Before", " "));
		assertFalse(target.write("stale", "After"));
		project.setReadOnly(true);
		assertFalse(target.write("Before", "After"));
		project.setReadOnly(false);
		PrivacyDisplayMode.toggle(project);
		assertFalse(target.editable());
		assertNotEquals("Before", target.value());
		PrivacyDisplayMode.toggle(project);
		assertFalse(undo.canUndo());
		assertTrue(target.write("Before", "After"));
		assertEquals("After", target.value());
		assertTrue(undo.canUndo());
		undo.undo();
		assertEquals("Before", target.value());
		assertFalse(undo.canUndo());
		undo.redo();
		assertEquals("After", target.value());
		target.restoreSelection();
		assertSame(node, sheet.getNodeAtViewRow(sheet.getSelectedRow()));
		assertDoesNotThrow(() -> verifyReload(project, target));
	}

	private static void verifyReload(Project project, SheetNameTarget target) throws Exception {
		var bytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, bytes));
		var copy = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		try {
			if (target.object() instanceof ResourceImpl resource) {
				var restored = copy.getResourcePool().getResourceList().stream()
					.filter(r -> r.getUniqueId() == resource.getUniqueId()).findFirst().orElseThrow();
				assertEquals("After", restored.getName());
			} else {
				var task = (com.microproject.model.task.NormalTask) target.object();
				assertEquals("After", copy.findByUniqueId(task.getUniqueId()).getName());
			}
		} finally {
			copy.dispose();
		}
	}
}
