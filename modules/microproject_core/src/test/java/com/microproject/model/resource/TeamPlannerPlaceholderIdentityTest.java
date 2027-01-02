/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.resource;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class TeamPlannerPlaceholderIdentityTest {
	@Test void nameUidAssignmentAndDocumentDoNotChangeResourceIdentity() {
		var undo1 = new DataFactoryUndoController();
		var undo2 = new DataFactoryUndoController();
		var first = Project.createProject(ResourcePool.createRourcePool("first", undo1), undo1);
		var second = Project.createProject(ResourcePool.createRourcePool("second", undo2), undo2);
		first.initialize(false, false);
		second.initialize(false, false);
		Resource real = first.getResourcePool().newResourceInstance();
		Resource other = second.getResourcePool().newResourceInstance();
		real.setName(Messages.getString("Text.Unassigned"));
		other.setName(Messages.getString("Text.Unassigned"));
		real.setUniqueId(0L);
		assertFalse(TeamPlannerService.isUnassignedPlaceholder(real));
		assertFalse(TeamPlannerService.isUnassignedPlaceholder(other));
		assertTrue(TeamPlannerService.isUnassignedPlaceholder(ResourceImpl.getUnassignedInstance()));
		var task = second.createScriptedTask();
		AssignmentService.getInstance().newAssignment(task, other, 1D, 0L, this);
		assertFalse(TeamPlannerService.isUnassignedPlaceholder(real));
		assertFalse(TeamPlannerService.isUnassignedPlaceholder(other));
		assertTrue(TeamPlannerService.isUnassignedPlaceholder(ResourceImpl.getUnassignedInstance()));
	}
}
