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
package com.microproject.ui.dialog.util;

import static com.microproject.ui.testsupport.CalendarDocuments.openStaffed;
import static com.microproject.ui.testsupport.CalendarDocuments.projectCalendar;
import static com.microproject.ui.testsupport.CalendarDocuments.reopen;
import static com.microproject.ui.testsupport.CalendarDocuments.resource;
import static com.microproject.ui.testsupport.CalendarDocuments.works;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import javax.swing.JComboBox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.document.ObjectEvent;
import com.microproject.i18n.Messages;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.DocumentCalendars;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.testsupport.CalendarDocuments.FileCalendar;
import com.microproject.ui.testsupport.ResourceCalendarRoute;

/** #4129: a base calendar picker changes only a resource that its document still has. */
class ResourceCalendarPickerTest {
	private static final int TUESDAY = 3;
	private final String closed = "Tuesday closed " + UUID.randomUUID();

	private Project open() throws Exception {
		Project project = openStaffed(new FileCalendar(1, "Plan " + closed, 0), new FileCalendar(2, closed, TUESDAY));
		for (WorkingCalendar calendar : List.of(projectCalendar(project), DocumentCalendars.named(project, closed).get(0)))
			CalendarService.getInstance().add(calendar); // as opening a file does
		return project;
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void pickerOfADeletedResourceChangesNothingAndUndoOfTheDeletionMakesItWorkAgain(boolean ownCalendar) throws Exception {
		Project project = open();
		ResourceImpl ann = resource(project, "Ann");
		if (ownCalendar) {
			WorkingCalendar own = WorkingCalendar.getInstanceBasedOn(projectCalendar(project));
			own.setName("Ann");
			ann.setWorkCalendar(own);
		}
		var calendar = ann.getWorkCalendar();
		ResourceCalendarRoute.onEdt(() -> {
			NodeModel rows = project.getResourcePool().getResourceOutline();
			JComboBox<?> picker = ResourceCalendarRoute.picker(new FieldComponentMap(ann));
			project.getUndoController().discardAllEdits();
			rows.remove(rows.search(ann), NodeModel.NORMAL);
			assertNull(rows.search(ann));
			String steps = project.getUndoController().getEditNames().toString();
			clean(project, ann);
			long revision = project.getMutationState().revision(), poolRevision = project.getResourcePool().getCoordinationRevision();

			ResourceCalendarRoute.pick(picker, closed);

			assertSame(calendar, ann.getWorkCalendar());
			assertEquals(ownCalendar ? projectCalendar(project) : CalendarService.getInstance().getStandardInstance(), ann.getBaseCalendar());
			assertFalse(project.needsSaving());
			assertFalse(project.isGroupDirty());
			assertFalse(ann.isDirty());
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(poolRevision, project.getResourcePool().getCoordinationRevision());
			assertEquals(steps, project.getUndoController().getEditNames().toString());
			var verifier = (FieldVerifier) picker.getInputVerifier();
			assertFalse(verifier.verify(picker), "the choice is refused, not silently dropped");
			assertEquals(Messages.getString("ResourceInformationDialog.DraftConflict"), verifier.getException().getMessage());

			project.getUndoController().undo();
			assertTrue(verifier.verify(picker));
			assertEquals(closed, ann.getBaseCalendar().toString());
			assertTrue(project.needsSaving());
		});
		Project reopened = reopen(project);
		assertFalse(works((WorkingCalendar) resource(reopened, "Ann").getWorkCalendar(), 13));
	}

	/** The document was closed, or its pool was replaced, while the picker stayed open. */
	@Test
	void pickerOfAClosedDocumentChangesNothing() throws Exception {
		Project project = open();
		ResourceImpl ann = resource(project, "Ann");
		var calendar = ann.getWorkCalendar();
		ResourceCalendarRoute.onEdt(() -> {
			JComboBox<?> picker = ResourceCalendarRoute.picker(new FieldComponentMap(ann));
			project.getUndoController().discardAllEdits();
			project.getResourcePool().removeProject(project);
			clean(project, ann);
			ResourceCalendarRoute.pick(picker, closed);
			assertSame(calendar, ann.getWorkCalendar());
			assertFalse(ann.isDirty());
			assertFalse(project.getUndoController().canUndo());
		});
	}

	/** An update sent by the choice can show another resource in the same picker. The choice belongs to the first one. */
	@Test
	void choiceStaysWithItsResourceWhenTheNotificationShowsAnother() throws Exception {
		Project project = open();
		ResourceImpl ann = resource(project, "Ann"), ben = resource(project, "Ben");
		ResourceCalendarRoute.onEdt(() -> {
			var map = new FieldComponentMap(ann);
			JComboBox<?> picker = ResourceCalendarRoute.picker(map);
			project.getUndoController().discardAllEdits();
			boolean[] shown = { false };
			project.getResourcePool().addObjectListener(event -> {
				if (shown[0] || event.getObject() != ann) return;
				shown[0] = true;
				map.setObject(ben);
			});
			ResourceCalendarRoute.pick(picker, closed);
			assertTrue(shown[0]);
			assertEquals(closed, ann.getBaseCalendar().toString());
			assertSame(projectCalendar(project), ben.getWorkCalendar());
			assertTrue(((FieldVerifier) picker.getInputVerifier()).verify(picker));
			assertEquals(closed, ben.getBaseCalendar().toString(), "the same entry is a new choice for the other resource");
			project.getUndoController().undo();
			assertSame(projectCalendar(project), ben.getWorkCalendar());
			assertEquals(closed, ann.getBaseCalendar().toString());
			project.getUndoController().undo();
			assertSame(projectCalendar(project), ann.getWorkCalendar());
		});
	}

	/** A view that fails after the edit was made does not turn it into a half restored one. */
	@Test
	void failingViewLeavesTheChoiceAndItsUndoComplete() throws Exception {
		Project project = open();
		ResourceImpl ann = resource(project, "Ann");
		ResourceCalendarRoute.onEdt(() -> {
			JComboBox<?> picker = ResourceCalendarRoute.picker(new FieldComponentMap(ann));
			project.getUndoController().discardAllEdits();
			ObjectEvent.Listener failing = event -> {
				if (event.getObject() == ann) throw new IllegalStateException("injected view failure");
			};
			project.getResourcePool().addObjectListener(failing);
			assertThrows(IllegalStateException.class, () -> ResourceCalendarRoute.pick(picker, closed));
			project.getResourcePool().removeObjectListener(failing);
			assertEquals(closed, ann.getBaseCalendar().toString());
			project.getUndoController().undo();
			assertSame(projectCalendar(project), ann.getWorkCalendar());
			assertEquals(CalendarService.getInstance().getStandardInstance(), projectCalendar(project).getBaseCalendar());
		});
	}

	private static void clean(Project project, ResourceImpl resource) {
		resource.setDirty(false);
		project.setGroupDirty(false);
		project.setDirty(false);
		assertFalse(project.needsSaving());
	}
}
