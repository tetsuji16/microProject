/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.microproject.model.task.Project;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.schedule.ccpm.CriticalChainService;
import java.util.List;

class CcpmRelatedTasksTest {
	private static Project project() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("nav", undo), undo);
		project.initialize(false, false);
		return project;
	}
	@Test
	void stableIdentityIsDocumentAndGenerationScopedAndRejectsDuplicates() {
		var p = project();
		var a = p.createScriptedTask();
		var b = p.createScriptedTask();
		a.setName("Same"); b.setName("Same");
		p.recalculate();
		var service = new CriticalChainService();
		var settings = service.settings(p);
		settings.setEnabled(true);
		service.apply(p, null, settings);
		var receipt = new CcpmRelatedTasks(p, service.analysis(p));
		assertSame(a, receipt.resolve(p, a));
		assertSame(b, receipt.resolve(p, b));
		assertNull(receipt.resolve(project(), a));
		// Another document with a task of the same id and name: neither direction selects anything.
		var other = project();
		var twin = other.createScriptedTask();
		twin.setName("Same");
		twin.setUniqueId(a.getUniqueId());
		assertNull(receipt.resolve(other, a));
		assertNull(receipt.resolve(other, twin));
		assertNull(receipt.resolve(p, twin));
		var initialId = b.getUniqueId();
		b.setUniqueId(a.getUniqueId());
		assertNull(receipt.resolve(p, a));
		assertNull(receipt.resolve(p, b));
		b.setUniqueId(initialId);
		service.clear(p);
		assertNull(receipt.resolve(p, a));
	}
}
