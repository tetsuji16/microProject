/*
MIT License

Copyright (c) 2026 microProject

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

/** #3368: Undo of a resource rename takes back the initials the rename filled in, also in the saved file. */
class ResourceRenameUndoRoundTripTest {
	@ParameterizedTest
	@CsvSource({
		// initials before, initials after the rename
		"'', Z",
		"OL, OL",
	})
	void undoRestoresNameInitialsAndCalendar(String initials, String renamedInitials) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("rename", undo), undo);
		project.initialize(false, false);
		Resource resource = project.getResourcePool().createScriptedResource();
		resource.setName("Old");
		((ResourceImpl) resource).setInitials(initials);
		List<String> before = List.of("Old", initials, "Old");
		List<String> renamed = List.of("Zeta", renamedInitials, "Zeta");
		assertEquals(before, state(resource));
		var history = project.getResourcePool().getUndoController();
		history.discardAllEdits();
		NodeModel outline = project.getResourcePool().getResourceOutline();

		outline.setFieldValue(Configuration.getFieldFromId("Field.name"), outline.search(resource), this, "Zeta",
				new FieldContext(), NodeModel.NORMAL);

		assertEquals(renamed, state(resource));
		history.undo();
		assertEquals(before, state(resource), "Undo");
		assertFalse(history.canUndo(), "one rename is one Undo step");
		assertEquals(before, state(reload(project)), "saved after Undo");
		history.redo();
		assertEquals(renamed, state(resource), "Redo");
		assertEquals(renamed, state(reload(project)), "saved after Redo");
		history.undo();
		assertEquals(before, state(resource), "Undo again");
	}

	@Test
	void explicitInitialsAndRenameAreSeparateStepsThatTouchOnlyTheirResource() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("rename", undo), undo);
		project.initialize(false, false);
		Resource resource = project.getResourcePool().createScriptedResource();
		resource.setName("Old");
		((ResourceImpl) resource).setInitials("");
		Resource neighbour = project.getResourcePool().createScriptedResource();
		neighbour.setName("Neighbour");
		((ResourceImpl) neighbour).setInitials("");
		var otherUndo = new DataFactoryUndoController();
		Project other = Project.createProject(ResourcePool.createRourcePool("other", otherUndo), otherUndo);
		other.initialize(false, false);
		Resource foreign = other.getResourcePool().createScriptedResource();
		foreign.setName("Old");
		((ResourceImpl) foreign).setInitials("");
		var history = project.getResourcePool().getUndoController();
		history.discardAllEdits();
		otherUndo.discardAllEdits();
		((ResourceImpl) resource).setDirty(false);
		((ResourceImpl) neighbour).setDirty(false);
		var updates = new java.util.concurrent.atomic.AtomicInteger();
		project.getResourcePool().addObjectListener(event -> {
			if (event.isUpdate() && event.getObject() == resource)
				updates.incrementAndGet();
		});
		NodeModel outline = project.getResourcePool().getResourceOutline();

		outline.setFieldValue(Configuration.getFieldFromId("Field.name"), outline.search(resource), this, "Zeta",
				new FieldContext(), NodeModel.NORMAL);
		outline.setFieldValue(Configuration.getFieldFromId("Field.initials"), outline.search(resource), this, "QQ",
				new FieldContext(), NodeModel.NORMAL);

		assertEquals(List.of("Zeta", "QQ", "Zeta"), state(resource));
		assertTrue(((ResourceImpl) resource).isDirty());
		assertTrue(updates.get() > 0, "the rename is announced");
		history.undo();
		assertEquals(List.of("Zeta", "Z", "Zeta"), state(resource), "the typed initials are undone alone");
		int announced = updates.get();
		history.undo();
		assertEquals(List.of("Old", "", "Old"), state(resource));
		assertTrue(updates.get() > announced, "Undo is announced");
		assertFalse(history.canUndo());
		history.redo();
		history.redo();
		assertEquals(List.of("Zeta", "QQ", "Zeta"), state(resource));
		assertEquals(List.of("Neighbour", "", "Neighbour"), state(neighbour));
		assertFalse(((ResourceImpl) neighbour).isDirty());
		assertEquals(List.of("Old", "", "Old"), state(foreign));
		assertFalse(otherUndo.canUndo());
	}

	private static List<String> state(Resource resource) {
		return List.of(resource.getName(), resource.getInitials(), resource.getWorkCalendar().getName());
	}

	private static Resource reload(Project project) throws Exception {
		var out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, out));
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(out.toByteArray()));
		return (Resource) reopened.getResourcePool().getResourceList().get(0);
	}
}
