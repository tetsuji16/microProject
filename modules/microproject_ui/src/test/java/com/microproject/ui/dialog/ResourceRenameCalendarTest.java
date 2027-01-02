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

import static com.microproject.ui.testsupport.CalendarDocuments.openStaffed;
import static com.microproject.ui.testsupport.CalendarDocuments.october;
import static com.microproject.ui.testsupport.CalendarDocuments.projectCalendar;
import static com.microproject.ui.testsupport.CalendarDocuments.reopen;
import static com.microproject.ui.testsupport.CalendarDocuments.resource;
import static com.microproject.ui.testsupport.CalendarDocuments.works;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.microproject.configuration.Configuration;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.testsupport.CalendarDocuments.FileCalendar;
import com.microproject.ui.testsupport.ResourceCalendarRoute;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;

/** #4120: the name of a resource belongs to its own calendar, never to one that it shares. */
class ResourceRenameCalendarTest {
	private static final int TUESDAY = 3;
	private static final Field NAME = Configuration.getFieldFromId("Field.name");
	private final String plan = "Plan " + UUID.randomUUID();

	enum Route {
		SHEET, PASTE, DIALOG;

		void rename(ResourceImpl resource, String name) {
			if (this == DIALOG) {
				var drafts = new ResourceInformationTextDrafts();
				try {
					assertTrue(drafts.stage(resource, NAME, null, resource.getName(), name));
				} catch (FieldParseException refused) {
					throw new AssertionError(refused);
				}
				assertTrue(drafts.accept(resource, this, () -> true));
				return;
			}
			var sheet = ResourceCalendarRoute.sheet(resource.getResourcePool());
			var model = (SpreadSheetModel) sheet.getModel();
			int column = model.getModelColumnForField(NAME);
			int row = ResourceCalendarRoute.row(model, resource);
			if (this == SHEET) model.setValueAt(name, row, column);
			else assertTrue(NodeListTransferable.pasteString(name, sheet, row, sheet.convertColumnIndexToView(column)));
		}
	}

	@ParameterizedTest
	@EnumSource(Route.class)
	void renameLeavesTheSharedCalendarToTheProjectAndTheNeighbour(Route route) throws Exception {
		Project other = openStaffed(new FileCalendar(1, plan, TUESDAY));
		Project edited = openStaffed(new FileCalendar(1, plan, TUESDAY));
		WorkingCalendar shared = projectCalendar(edited);
		ResourceImpl ann = resource(edited, "Ann");
		ann.setInitials("");
		edited.getUndoController().discardAllEdits();
		ResourceCalendarRoute.onEdt(() -> {
			route.rename(ann, "Zoe");
			WorkingCalendar own = (WorkingCalendar) ann.getWorkCalendar();
			assertRenamed(edited, shared, ann, own);
			edited.getUndoController().undo();
			assertEquals("Ann", ann.getName());
			assertEquals("", ann.getInitials());
			assertSame(shared, ann.getWorkCalendar());
			assertEquals(plan, shared.getName());
			assertFalse(edited.getUndoController().canUndo(), "a rename is one step");
			edited.getUndoController().redo();
			assertSame(own, ann.getWorkCalendar());
			assertRenamed(edited, shared, ann, own);
			// The next rename finds the resource's own calendar.
			route.rename(ann, "Zora");
			assertSame(own, ann.getWorkCalendar());
			assertEquals("Zora", own.getName());
			edited.getUndoController().undo();
			assertSame(own, ann.getWorkCalendar());
			assertEquals("Zoe", own.getName());
		});
		assertEquals(plan, projectCalendar(other).getName());
		assertEquals(plan, resource(other, "Ann").getWorkCalendar().getName());

		Project reopened = reopen(edited);
		assertEquals("Zoe", resource(reopened, "Zoe").getWorkCalendar().getName());
		assertFalse(works((WorkingCalendar) resource(reopened, "Zoe").getWorkCalendar(), 13));
		assertEquals(plan, projectCalendar(reopened).getName());
		assertFalse(works((WorkingCalendar) resource(reopened, "Ben").getWorkCalendar(), 13));
		var bytes = new ByteArrayOutputStream();
		new MSPDISerializer().saveProjectOrThrow(edited, bytes);
		String xml = bytes.toString(java.nio.charset.StandardCharsets.UTF_8);
		assertTrue(xml.contains("<Name>" + plan + "</Name>"), "the calendar of the project keeps its name in the exchange file");
	}

	private void assertRenamed(Project edited, WorkingCalendar shared, ResourceImpl renamed, WorkingCalendar own) {
		assertEquals("Zoe", renamed.getName());
		assertEquals("Z", renamed.getInitials());
		assertNotSame(shared, own);
		assertEquals("Zoe", own.getName());
		assertSame(shared, own.getBaseCalendar(), "the working days still come from the shared calendar");
		assertFalse(works(own, 13));
		assertSame(shared, projectCalendar(edited));
		assertSame(shared, resource(edited, "Ben").getWorkCalendar());
		assertEquals(plan, shared.getName());
	}

	/** Days off that only the resource has stay with it, and a name that the file gave its calendar comes back. */
	@Test
	void ownCalendarIsRenamedInPlaceAndUndoGivesBackItsName() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, plan, 0));
		ResourceImpl ann = resource(edited, "Ann");
		WorkingCalendar own = WorkingCalendar.getInstanceBasedOn(projectCalendar(edited));
		own.setName("Calendar of Ann");
		CalendarService.getInstance().setDayNonWorking(own, october(14, 0));
		ann.setWorkCalendar(own);
		edited.getUndoController().discardAllEdits();
		ResourceCalendarRoute.onEdt(() -> {
			Route.SHEET.rename(ann, "Zoe");
			assertSame(own, ann.getWorkCalendar());
			assertEquals("Zoe", own.getName());
			assertFalse(works(own, 14));
			edited.getUndoController().undo();
			assertSame(own, ann.getWorkCalendar());
			assertEquals("Calendar of Ann", own.getName());
			edited.getUndoController().redo();
			assertEquals("Zoe", own.getName());
			assertFalse(works(own, 14));
		});
	}

	/** A copied resource starts with a calendar of its own, so neither of the two can rename or change the other's. */
	@Test
	void copyOfAResourceDoesNotShareItsOwnCalendar() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, plan, 0));
		WorkingCalendar shared = projectCalendar(edited);
		ResourceImpl ann = resource(edited, "Ann"), ben = resource(edited, "Ben");
		WorkingCalendar own = WorkingCalendar.getInstanceBasedOn(shared);
		own.setName("Calendar of Ann");
		CalendarService.getInstance().setDayNonWorking(own, october(14, 0));
		ann.setWorkCalendar(own);

		ResourceImpl copy = (ResourceImpl) ann.clone();
		assertEquals("Calendar of Ann", own.getName(), "copying changes nothing of the original");
		WorkingCalendar copied = (WorkingCalendar) copy.getWorkCalendar();
		assertNotSame(own, copied);
		assertSame(shared, copied.getBaseCalendar());
		assertFalse(works(copied, 14));
		copy.setName("Copy");
		assertEquals("Copy", copied.getName());
		assertEquals("Calendar of Ann", own.getName());

		ResourceImpl second = (ResourceImpl) ben.clone();
		assertSame(shared, second.getWorkCalendar(), "a copy refers to the same calendar of the project");
		assertEquals(plan, shared.getName());
		ben.setName("Bert");
		assertSame(shared, second.getWorkCalendar());
		second.setName("Second");
		assertEquals("Second", second.getWorkCalendar().getName());
		assertEquals(plan, shared.getName());
	}

	/** The initials typed for a resource without a name become its name, and so the name of its calendar. */
	@Test
	void initialsThatNameTheResourceLeaveTheSharedCalendarAlone() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, plan, 0));
		WorkingCalendar shared = projectCalendar(edited);
		ResourceImpl added = (ResourceImpl) edited.getResourcePool().createScriptedResource();
		added.setName(null);
		added.setInitials("");
		added.setName(null);
		added.setWorkCalendar(shared);
		NodeModel rows = edited.getResourcePool().getResourceOutline();
		edited.getUndoController().discardAllEdits();
		rows.setFieldValue(Configuration.getFieldFromId("Field.initials"), rows.search(added), this, "QQ", new FieldContext(), NodeModel.NORMAL);
		assertEquals("QQ", added.getName());
		assertEquals("QQ", added.getWorkCalendar().getName());
		assertEquals(plan, shared.getName());
		edited.getUndoController().undo();
		assertSame(shared, added.getWorkCalendar());
		assertEquals(plan, shared.getName());
	}
}
