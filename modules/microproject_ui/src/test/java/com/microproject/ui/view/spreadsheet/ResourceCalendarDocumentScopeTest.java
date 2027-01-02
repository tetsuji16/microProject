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
package com.microproject.ui.view.spreadsheet;

import static com.microproject.ui.testsupport.CalendarDocuments.openStaffed;
import static com.microproject.ui.testsupport.CalendarDocuments.reopen;
import static com.microproject.ui.testsupport.CalendarDocuments.resource;
import static com.microproject.ui.testsupport.CalendarDocuments.works;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;

import javax.swing.JComboBox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.microproject.i18n.Messages;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.DocumentCalendars;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.CalendarDocuments.FileCalendar;
import com.microproject.ui.testsupport.ResourceCalendarRoute;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;

/** #4271: the name of a resource's base calendar means the calendar of the document that holds the resource pool. */
class ResourceCalendarDocumentScopeTest {
	private static final int TUESDAY = 3;
	private final String name = "Identical 4271 " + UUID.randomUUID();

	/** An open document whose calendar of this name works on Tuesdays; all documents see that one in the shared list. */
	private WorkingCalendar foreign() throws Exception {
		Project other = openStaffed(new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0));
		WorkingCalendar foreign = own(other);
		CalendarService.getInstance().add(foreign); // as opening a file does
		return foreign;
	}

	private WorkingCalendar own(Project project) {
		return DocumentCalendars.named(project, name).get(0);
	}

	private Project edited() throws Exception {
		return openStaffed(new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, TUESDAY));
	}

	@ParameterizedTest
	@EnumSource(ResourceCalendarRoute.class)
	void nameMeansTheCalendarOfTheEditedDocument(ResourceCalendarRoute route) throws Exception {
		WorkingCalendar foreign = foreign();
		Project edited = edited();
		WorkingCalendar own = own(edited);
		assertNotSame(foreign, own);
		ResourceImpl ann = resource(edited, "Ann");
		edited.getUndoController().discardAllEdits();
		ResourceCalendarRoute.onEdt(() -> {
			Object before = ann.getWorkCalendar();
			route.choose(ann, name);
			assertSame(own, ann.getBaseCalendar());
			assertFalse(works((WorkingCalendar) ann.getWorkCalendar(), 13));
			if (!route.recordsHistory()) return;
			edited.getUndoController().undo();
			assertSame(before, ann.getWorkCalendar());
			edited.getUndoController().redo();
			assertSame(own, ann.getBaseCalendar());
		});
		Project reopened = reopen(edited);
		assertFalse(works((WorkingCalendar) resource(reopened, "Ann").getWorkCalendar(), 13));
		assertTrue(works((WorkingCalendar) resource(reopened, "Ben").getWorkCalendar(), 13));
	}

	/** The pool belongs to the document that is saved as the pool, whichever of the two documents shows the resource. */
	@ParameterizedTest
	@EnumSource(ResourceCalendarRoute.class)
	void sharedPoolUsesTheCalendarsOfTheDocumentThatHoldsIt(ResourceCalendarRoute route, @TempDir Path folder) throws Exception {
		WorkingCalendar foreign = foreign();
		Project holder = edited();
		Project sharer = openStaffed(new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0));
		holder.setFileName(folder.resolve("pool.mpo").toString());
		sharer.setFileName(folder.resolve("sharer.mpo").toString());
		SharedResourcePoolService.getInstance().share(sharer, holder, SharedResourcePoolService.ConflictPolicy.SHARER_TAKES_PRECEDENCE);
		assertSame(holder.getResourcePool(), sharer.getResourcePool());
		ResourceImpl ann = resource(sharer, "Ann");
		WorkingCalendar own = own(holder), ofSharer = own(sharer);
		holder.getUndoController().discardAllEdits();
		ResourceCalendarRoute.onEdt(() -> {
			route.choose(ann, name);
			assertSame(own, ann.getBaseCalendar());
			assertNotSame(ofSharer, ann.getBaseCalendar());
			assertNotSame(foreign, ann.getBaseCalendar());
			assertSame(ofSharer, own(sharer), "a task of the other document still gets that document's calendar");
			if (!route.recordsHistory()) return;
			holder.getUndoController().undo();
			assertNotSame(own, ann.getBaseCalendar());
			holder.getUndoController().redo();
			assertSame(own, ann.getBaseCalendar());
		});
		assertFalse(works((WorkingCalendar) resource(reopen(holder), "Ann").getWorkCalendar(), 13));
	}

	@Test
	void blankRowOfTheResourceSheetOffersAndTakesTheCalendarOfTheDocument() throws Exception {
		foreign();
		Project edited = edited();
		WorkingCalendar own = own(edited);
		ResourceCalendarRoute.onEdt(() -> {
			SpreadSheet sheet = ResourceCalendarRoute.sheet(edited.getResourcePool());
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int column = model.getModelColumnForField(ResourceCalendarRoute.FIELD);
			int viewColumn = sheet.convertColumnIndexToView(column);
			assertTrue(model.getNode(2).getNode().isVoid());
			var list = (JComboBox<?>) sheet.getCellEditor(2, viewColumn).getTableCellEditorComponent(sheet, null, true, 2, viewColumn);
			assertSame(own, IntStream.range(0, list.getItemCount()).mapToObj(list::getItemAt)
				.filter(item -> Objects.toString(item, "").equals(name)).findFirst().orElseThrow());
			model.setValueAt(name, 2, column);
			assertSame(own, ((ResourceImpl) model.getNode(2).getNode().getImpl()).getBaseCalendar());
			assertTrue(NodeListTransferable.pasteString(name, sheet, 3, viewColumn));
			assertSame(own, ((ResourceImpl) model.getNode(3).getNode().getImpl()).getBaseCalendar());
		});
	}

	/** Two calendars of one name in the file: text is refused, and the list takes the very one that was picked. */
	@Test
	void ambiguousNameIsRefusedAndThePickerTakesTheChosenObject() throws Exception {
		Project edited = openStaffed(new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0), new FileCalendar(3, name, TUESDAY));
		var both = DocumentCalendars.named(edited, name);
		assertEquals(2, both.size());
		ResourceImpl ann = resource(edited, "Ann");
		ResourceCalendarRoute.onEdt(() -> {
			Object before = ann.getWorkCalendar();
			String refusal = assertThrows(RuntimeException.class, () -> ResourceCalendarRoute.TYPED.choose(ann, name)).getCause().getMessage();
			assertEquals(Messages.format("Message.ambiguousChoice", name), refusal);
			assertSame(before, ann.getWorkCalendar());
			var map = new com.microproject.ui.dialog.util.FieldComponentMap(ann);
			ResourceCalendarRoute.picker(map).setSelectedItem(both.get(1));
			assertSame(both.get(1), ann.getBaseCalendar());
			ResourceCalendarRoute.picker(map).setSelectedItem(both.get(0));
			assertSame(both.get(0), ann.getBaseCalendar());
			ResourceCalendarRoute.TYPED.choose(ann, name); // entering the shown name again is no change
			assertSame(both.get(0), ann.getBaseCalendar());
		});
	}
}
