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

import static com.microproject.ui.testsupport.CalendarDocuments.october;
import static com.microproject.ui.testsupport.CalendarDocuments.open;
import static com.microproject.ui.testsupport.CalendarDocuments.projectCalendar;
import static com.microproject.ui.testsupport.CalendarDocuments.reopen;
import static com.microproject.ui.testsupport.CalendarDocuments.task;
import static com.microproject.ui.testsupport.CalendarDocuments.works;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Objects;

import javax.swing.JComboBox;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.field.ObjectRef;
import com.microproject.i18n.Messages;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.DocumentCalendars;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.WalkersNodeModel;
import com.microproject.ui.dialog.util.ComponentFactory;
import com.microproject.ui.testsupport.CalendarDocuments.FileCalendar;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.common.transfer.NodeListTransferable;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/** #4114: a calendar name means the calendar of the edited document, on every route that takes the name. */
class TaskCalendarDocumentScopeTest {
	private static final int TUESDAY = 3;
	private static final Field FIELD = Configuration.getFieldFromId("Field.taskCalendar");

	/** The ways a user gives a task its calendar. */
	enum Route {
		TYPED, LIST, PASTE, DIALOG, FIELD_TEXT;

		void choose(Project project, String name) {
			NormalTask task = task(project);
			SpreadSheet sheet = sheet(project);
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int column = model.getModelColumnForField(FIELD);
			int viewColumn = sheet.convertColumnIndexToView(column);
			switch (this) {
				case TYPED -> model.setValueAt(name, 0, column);
				case LIST -> {
					var editor = sheet.getCellEditor(0, viewColumn);
					var list = (JComboBox<?>) editor.getTableCellEditorComponent(sheet,
						sheet.getValueAt(0, viewColumn), true, 0, viewColumn);
					pick(list, name);
					assertTrue(editor.stopCellEditing());
					model.setValueAt(editor.getCellEditorValue(), 0, column);
				}
				case PASTE -> assertTrue(NodeListTransferable.pasteString(name, sheet, 0, viewColumn));
				case DIALOG -> pick(dialogList(project), name);
				case FIELD_TEXT -> {
					try {
						FIELD.setText(task, name, null);
					} catch (FieldParseException refused) {
						throw new AssertionError(refused);
					}
				}
			}
		}
	}

	@ParameterizedTest
	@EnumSource(Route.class)
	void nameOfAnUnusedCalendarMeansTheOneOfTheEditedDocument(Route route) throws Exception {
		String name = "Identical 4114 " + route;
		Project other = open(2, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0));
		Project edited = open(-1, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, TUESDAY));
		WorkingCalendar foreign = (WorkingCalendar) task(other).getTaskCalendar();
		onEdt(() -> {
			NormalTask task = task(edited);
			Object before = task.getTaskCalendar();
			assertDates(task, 13);
			route.choose(edited, name);
			WorkingCalendar chosen = (WorkingCalendar) task.getTaskCalendar();
			assertOwn(task, foreign, chosen, name);
			if (route == Route.FIELD_TEXT) return; // the bare field write records no history
			edited.getUndoController().undo();
			assertSame(before, task.getTaskCalendar());
			assertDates(task, 13);
			edited.getUndoController().redo();
			assertOwn(task, foreign, chosen, name);
		});

		// The other document keeps its own calendar, also when it is edited after the switch and after a close.
		onEdt(() -> {
			task(other).setTaskCalendar(null);
			route.choose(other, name);
			assertSame(foreign, task(other).getTaskCalendar());
		});
		other.getResourcePool().removeProject(other);
		other.dispose();
		onEdt(() -> {
			NormalTask task = task(edited);
			WorkingCalendar chosen = (WorkingCalendar) task.getTaskCalendar();
			task.setTaskCalendar(null);
			route.choose(edited, name);
			assertOwn(task, foreign, chosen, name);
		});

		Project reopened = reopen(edited);
		NormalTask again = task(reopened);
		WorkingCalendar saved = (WorkingCalendar) again.getTaskCalendar();
		assertOwn(again, foreign, saved, name);
		onEdt(() -> {
			again.setTaskCalendar(null);
			route.choose(reopened, name);
			assertOwn(again, foreign, saved, name);
		});
	}

	private static void assertOwn(NormalTask task, WorkingCalendar foreign, WorkingCalendar own, String name) {
		WorkingCalendar calendar = (WorkingCalendar) task.getTaskCalendar();
		assertSame(own, calendar);
		assertNotSame(foreign, calendar, "the calendar of the other document");
		assertEquals(name, calendar.getName());
		assertFalse(works(calendar, 13), "Tuesday is closed in the edited document");
		assertDates(task, 14);
	}

	/** The sixteen hours start on Monday the 12th; they end on Tuesday, or on Wednesday when Tuesday is closed. */
	private static void assertDates(NormalTask task, int lastDay) {
		task.getProject().recalculate();
		assertEquals(new Date(october(12, 8)), new Date(task.getStart()));
		assertEquals(new Date(october(lastDay, 17)), new Date(task.getEnd()));
	}

	/** A pasted task owns a private copy; choosing the document's calendar of the same name must be undoable. */
	@ParameterizedTest
	@EnumSource(value = Route.class, names = { "LIST", "DIALOG" })
	void undoGivesBackTheVeryCalendarBehindAnEqualName(Route route) throws Exception {
		String name = "Copied 4114 " + route;
		Project edited = open(-1, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, TUESDAY));
		Project donor = open(2, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0));
		WorkingCalendar source = (WorkingCalendar) task(donor).getTaskCalendar();
		WorkingCalendar copy = WorkingCalendar.copyTaskCalendarDefinitions(List.of(source), edited).get(source);
		onEdt(() -> {
			NormalTask task = task(edited);
			task.setTaskCalendar(copy);
			route.choose(edited, name);
			WorkingCalendar chosen = (WorkingCalendar) task.getTaskCalendar();
			assertOwn(task, source, chosen, name);
			assertNotSame(copy, chosen);
			edited.getUndoController().undo();
			assertSame(copy, task.getTaskCalendar());
			edited.getUndoController().redo();
			assertSame(chosen, task.getTaskCalendar());
		});
	}

	/**
	 * A calendar stored with a few changed days is read back as the exact object and as its flat copy. A name given
	 * after reopening has to mean the exact one, or the next save holds two definitions of one calendar.
	 */
	@ParameterizedTest
	@EnumSource(Route.class)
	void chosenAfterReopeningIsTheCalendarThatOtherTasksUse(Route route) throws Exception {
		String name = "Sparse 4114 " + route;
		Project edited = open(-1, new FileCalendar(1, "Plan", 0));
		WorkingCalendar sparse = WorkingCalendar.getStandardBasedInstance();
		sparse.setName(name);
		CalendarService.getInstance().setWeekDayNonWorking(sparse, TUESDAY);
		CalendarService.getInstance().add(sparse);
		NormalTask user = edited.createScriptedTask();
		user.setName("User");
		user.setTaskCalendar(sparse);
		Project reopened = reopen(edited);
		WorkingCalendar used = (WorkingCalendar) user(reopened).getTaskCalendar();
		onEdt(() -> {
			route.choose(reopened, name);
			assertOwn(task(reopened), sparse, used, name);
		});
		Project again = reopen(reopened);
		assertSame(user(again).getTaskCalendar(), task(again).getTaskCalendar());
		assertDates(task(again), 14);
	}

	/**
	 * The saved definitions of calendars of one name get UIDs of their own, here those of 2 and 3 become 3 and 4.
	 * The reopened document must still offer the two that its tasks use, each with its own days.
	 */
	@Test
	void reopenedDocumentOffersEachCalendarOfOneNameThatItsTasksUse() throws Exception {
		String name = "Double saved 4114";
		Project edited = open(2, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0), new FileCalendar(3, name, TUESDAY));
		NormalTask user = edited.createScriptedTask();
		user.setName("User");
		user.setTaskCalendar(DocumentCalendars.named(edited, name).get(1));
		assertOffersTheCalendarsInUse(reopen(edited), name);
		assertOffersTheCalendarsInUse(reopen(reopen(edited)), name);
	}

	/** As above, with the private copy that a task pasted from another document brings. */
	@ParameterizedTest
	@ValueSource(ints = { -1, 2 })
	void reopenedDocumentKeepsItsOwnCalendarApartFromAPastedNamesake(int ownUse) throws Exception {
		String name = "Pasted saved 4114 " + ownUse;
		Project donor = open(2, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0));
		Project edited = ownUse < 0 ? open(-1, new FileCalendar(1, name, TUESDAY))
			: open(ownUse, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, TUESDAY));
		WorkingCalendar source = (WorkingCalendar) task(donor).getTaskCalendar();
		NormalTask user = edited.createScriptedTask();
		user.setName("User");
		user.setTaskCalendar(WorkingCalendar.copyTaskCalendarDefinitions(List.of(source), edited).get(source));
		Project reopened = reopen(edited);
		assertFalse(works((WorkingCalendar) task(reopened).getWorkCalendar(), 13));
		assertTrue(works((WorkingCalendar) user(reopened).getTaskCalendar(), 13));
		assertOffersTheCalendarsInUse(reopened, name);
	}

	private static void assertOffersTheCalendarsInUse(Project project, String name) {
		var used = List.of((WorkingCalendar) task(project).getWorkCalendar(), (WorkingCalendar) user(project).getTaskCalendar());
		var offered = DocumentCalendars.choices(project).stream().filter(calendar -> name.equals(calendar.getName())).toList();
		assertEquals(2, offered.size());
		for (WorkingCalendar calendar : used) assertTrue(DocumentCalendars.offers(project, calendar), "UID " + calendar.getUniqueId());
		assertNotSame(used.get(0), used.get(1));
	}

	/** By name, because a saved task does not always keep the UID that this session gave it. */
	private static NormalTask user(Project project) {
		return (NormalTask) project.getTaskList().stream().filter(task -> "User".equals(task.getName())).findFirst().orElseThrow();
	}

	@Test
	void ambiguousNameIsRefusedAndTheListTellsTheCalendarsApart() throws Exception {
		String name = "Double 4114";
		Project edited = open(-1, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0), new FileCalendar(3, name, TUESDAY));
		onEdt(() -> {
			NormalTask task = task(edited);
			Object before = task.getTaskCalendar();
			SpreadSheet sheet = sheet(edited);
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int column = model.getModelColumnForField(FIELD);
			String refusal = assertThrows(RuntimeException.class, () -> model.setValueAt(name, 0, column)).getCause().getMessage();
			assertEquals(Messages.format("Message.ambiguousChoice", name), refusal);
			assertFalse(NodeListTransferable.pasteString(name, sheet, 0, sheet.convertColumnIndexToView(column)));
			assertSame(before, task.getTaskCalendar());
			assertFalse(edited.getUndoController().canUndo());

			JComboBox<?> list = dialogList(edited);
			var shown = new java.util.ArrayList<String>();
			for (int i = 0; i < list.getItemCount(); i++) shown.add(shown(list, i));
			assertTrue(shown.contains(name + " (" + FIELD.getName() + " #2)"), shown.toString());
			assertTrue(shown.contains(name + " (" + FIELD.getName() + " #3)"), shown.toString());
			assertTrue(shown.contains("Plan"), shown.toString());
			list.setSelectedIndex(shown.indexOf(name + " (" + FIELD.getName() + " #3)"));
			assertEquals(3L, ((WorkingCalendar) task.getTaskCalendar()).getUniqueId());
			assertDates(task, 14);
			int viewColumn = sheet.convertColumnIndexToView(column);
			var editor = (JComboBox<?>) sheet.getCellEditor(0, viewColumn).getTableCellEditorComponent(sheet, name, true, 0, viewColumn);
			assertTrue(java.util.stream.IntStream.range(0, editor.getItemCount())
				.anyMatch(i -> shown(editor, i).equals(name + " (" + FIELD.getName() + " #2)")));
			// The cell shows the name of the calendar in use, so entering it again is no change.
			model.setValueAt(name, 0, column);
			assertTrue(NodeListTransferable.pasteString(name, sheet, 0, viewColumn));
			assertEquals(3L, ((WorkingCalendar) task.getTaskCalendar()).getUniqueId());
		});
	}

	private static <T> String shown(JComboBox<T> list, int index) {
		var renderer = (javax.swing.ListCellRenderer<Object>) list.getRenderer();
		var items = new javax.swing.JList<Object>((javax.swing.ListModel<Object>) list.getModel());
		return ((javax.swing.JLabel) renderer.getListCellRendererComponent(items, list.getItemAt(index), index, false, false)).getText();
	}

	@Test
	void nameTypedOrPastedIntoABlankRowMeansTheCalendarOfTheDocument() throws Exception {
		String name = "Identical 4114 blank";
		open(-1, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0));
		Project edited = open(-1, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, TUESDAY),
			new FileCalendar(3, "Only here 4114", 4));
		onEdt(() -> {
			SpreadSheet sheet = sheet(edited);
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int column = model.getModelColumnForField(FIELD);
			int viewColumn = sheet.convertColumnIndexToView(column);
			assertTrue(model.getNode(1).getNode().isVoid());
			var editor = (JComboBox<?>) sheet.getCellEditor(1, viewColumn).getTableCellEditorComponent(sheet, null, true, 1, viewColumn);
			assertTrue(java.util.stream.IntStream.range(0, editor.getItemCount()).mapToObj(editor::getItemAt)
				.anyMatch(item -> item instanceof WorkingCalendar calendar && name.equals(calendar.getName()) && !works(calendar, 13)));
			assertTrue(NodeListTransferable.pasteString(name, sheet, 1, viewColumn));
			NormalTask created = (NormalTask) model.getNode(1).getNode().getImpl();
			assertFalse(works((WorkingCalendar) created.getTaskCalendar(), 13));
			model.setValueAt(name, 2, column);
			created = (NormalTask) model.getNode(2).getNode().getImpl();
			assertFalse(works((WorkingCalendar) created.getTaskCalendar(), 13));
		});
	}

	@Test
	void projectCalendarNameMeansTheOneOfItsDocument() throws Exception {
		String name = "Identical 4114 project";
		open(-1, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, 0));
		Project edited = open(-1, new FileCalendar(1, "Plan", 0), new FileCalendar(2, name, TUESDAY));
		Field field = Configuration.getFieldFromId("Field.baseCalendar");
		field.setText(edited, name, null);
		assertEquals(name, projectCalendar(edited).getName());
		assertFalse(works(projectCalendar(edited), 13));
	}

	private static void pick(JComboBox<?> list, String name) {
		for (int i = 0; i < list.getItemCount(); i++) {
			Object item = list.getItemAt(i);
			if (item != list.getSelectedItem() && Objects.toString(item, "").equals(name)) {
				list.setSelectedItem(item);
				return;
			}
		}
		throw new AssertionError("The list does not offer " + name);
	}

	private static JComboBox<?> dialogList(Project project) {
		ObjectRef reference = new ObjectRef() {
			@Override public Node getNode() { return null; }
			@Override public WalkersNodeModel getNodeModel() { return null; }
			@Override public Object getObject() { return task(project); }
			@Override public Collection<?> getCollection() { return null; }
			@Override public Project getDataFactory() { return project; }
		};
		JComboBox<?> list = (JComboBox<?>) ComponentFactory.componentFor(FIELD, reference, 0);
		ComponentFactory.updateValueOfComponent(list, FIELD, reference);
		return list;
	}

	private static SpreadSheet sheet(Project project) {
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "task-calendar-scope", null);
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		var fields = new SpreadSheetFieldArray();
		fields.addField("Field.name");
		fields.addField("Field.taskCalendar");
		sheet.setCache(cache, fields, fields.getCellStyle(), fields.getActionList());
		cache.update();
		var context = new FieldContext();
		context.setLeftAssociation(true);
		context.setTaskSheetUpdate(true);
		((SpreadSheetModel) sheet.getModel()).setFieldContext(context);
		return sheet;
	}

	private static void onEdt(Runnable body) throws Exception {
		Throwable[] failure = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				body.run();
			} catch (Throwable thrown) {
				failure[0] = thrown;
			}
		});
		if (failure[0] != null) throw new AssertionError(failure[0].toString(), failure[0]);
	}
}
