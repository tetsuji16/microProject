/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.i18n.Messages;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.editor.DateEditor;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/** Actual task-table draft and alert boundary, including removal of a cancelled date editor. */
class DateEditorWarningOwnerTest {
	private static Stream<Arguments> dateRoutes() {
		return Stream.of("Field.start", "Field.finish").flatMap(id ->
			Stream.of(Arguments.of(id, KeyEvent.VK_ENTER), Arguments.of(id, KeyEvent.VK_TAB)));
	}

	@ParameterizedTest
	@MethodSource("dateRoutes")
	void invalidDateUsesPersistentDocumentOwnerWithoutEditingModel(String id, int key) throws Exception {
		try (var fixture = new HeadlessDocumentFixture("Before", "Other"); var alerts = new Alerts()) {
			var task = fixture.task(0);
			HeadlessDocumentFixture.onEdt(() -> {
				var sheet = fixture.sheet();
				var model = (SpreadSheetModel) sheet.getModel();
				int col = -1;
				for (int c = 0; c < sheet.getColumnCount(); c++) {
					var field = model.getFieldInViewColumn(c);
					if (field != null && id.equals(field.getId())) { col = c; break; }
				}
				assertTrue(col >= 0, id);
				int row = sheet.taskNodeToViewRow((com.microproject.node.Node) fixture.project.getTaskModel().search(task));
				assertTrue(row >= 0);
				fixture.undo.clear();
				long start = task.getStart(), finish = task.getEnd(), duration = task.getDurationMillis();
				var dirty = fixture.project.captureDirtyState();
				long revision = fixture.project.getMutationState().revision();
				var history = List.copyOf(fixture.undo.getEditNames());
				sheet.changeSelection(row, col, false, false);
				assertTrue(sheet.editCellAt(row, col));
				var editor = (DateEditor.ExtDateField) sheet.getEditorComponent();
				assertTrue(SwingUtilities.isDescendingFrom(editor, sheet));
				var text = editor.getTextField();
				text.setText("not a date");
				fire(text, key);
				assertEquals(1, alerts.warnings.size());
				Warning warning = alerts.warnings.getFirst();
				assertEquals(Messages.getString("Message.invalidDate"), warning.message());
				assertSame(fixture.frame, warning.document(), "the alert parent was detached or belongs to another document");
				if (key == KeyEvent.VK_ENTER)
					assertSame(sheet, warning.parent(), "a canceled editor must use the persistent table");
				assertEquals(key == KeyEvent.VK_TAB, sheet.isEditing(), "Tab retains draft, Enter cancels invalid date");
				if (sheet.isEditing()) {
					assertEquals("not a date", text.getText());
					sheet.getCellEditor().cancelCellEditing();
				} else {
					assertFalse(SwingUtilities.isDescendingFrom(editor, sheet), "Enter actually removes the editor");
				}
				assertEquals(start, task.getStart());
				assertEquals(finish, task.getEnd());
				assertEquals(duration, task.getDurationMillis());
				assertEquals(revision, fixture.project.getMutationState().revision());
				assertEquals(dirty, fixture.project.captureDirtyState());
				assertEquals(history, fixture.undo.getEditNames());
			});
		}
	}

	/** Removing the rejected editor can synchronously publish another active document. */
	@org.junit.jupiter.api.Test
	void changingActiveDocumentDuringCancellationDoesNotRetargetWarning() throws Exception {
		try (var fixture = new HeadlessDocumentFixture("Source", "Other"); var alerts = new Alerts()) {
			var peerUndo = new com.microproject.undo.DataFactoryUndoController();
			var peer = com.microproject.model.task.Project.createProject(
				com.microproject.model.resource.ResourcePool.createRourcePool("Peer warning owner", peerUndo), peerUndo);
			peer.initialize(false, false);
			var peerTask = peer.createScriptedTask();
			peerTask.setName("Peer task");
			peer.recalculate();
			var peerFrameRef = new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
			HeadlessDocumentFixture.onEdt(() -> {
				var peerFrame = fixture.manager.addProjectFrame(peer);
				peerFrame.activateGanttView();
				peerFrameRef.set(peerFrame);
				fixture.manager.setCurrentFrame(fixture.frame, false);
			});
			HeadlessDocumentFixture.onEdt(() -> {
				var peerFrame = peerFrameRef.get();
				var source = fixture.task(0);
				var sheet = fixture.sheet();
				var model = (SpreadSheetModel) sheet.getModel();
				int col = -1;
				for (int c = 0; c < sheet.getColumnCount(); c++) {
					var field = model.getFieldInViewColumn(c);
					if (field != null && "Field.start".equals(field.getId())) { col = c; break; }
				}
				assertTrue(col >= 0);
				int row = sheet.taskNodeToViewRow((com.microproject.node.Node) fixture.project.getTaskModel().search(source));
				assertTrue(row >= 0);
				assertSame(fixture.frame, fixture.manager.getCurrentFrame());
				fixture.undo.clear();
				peerUndo.clear();
				long sourceStart = source.getStart(), peerStart = peerTask.getStart();
				long sourceRevision = fixture.project.getMutationState().revision(), peerRevision = peer.getMutationState().revision();
				var sourceDirty = fixture.project.captureDirtyState();
				var peerDirty = peer.captureDirtyState();
				var sourceHistory = List.copyOf(fixture.undo.getEditNames());
				var peerHistory = List.copyOf(peerUndo.getEditNames());
				sheet.changeSelection(row, col, false, false);
				assertTrue(sheet.editCellAt(row, col));
				var editor = (DateEditor.ExtDateField) sheet.getEditorComponent();
				editor.getTextField().setText("not a date");
				var activeAtWarning = new java.util.concurrent.atomic.AtomicReference<DocumentFrame>();
				alerts.onWarning = () -> activeAtWarning.set(fixture.manager.getCurrentFrame());
				var observedCancellation = new java.util.concurrent.atomic.AtomicBoolean();
				java.beans.PropertyChangeListener switchOnRemoval = event -> {
					if (event.getOldValue() == null || event.getNewValue() != null) return;
					observedCancellation.set(true);
					fixture.manager.setCurrentFrame(peerFrame, false);
				};
				sheet.addPropertyChangeListener("tableCellEditor", switchOnRemoval);
				try {
					fire(editor.getTextField(), KeyEvent.VK_ENTER);
				} finally {
					sheet.removePropertyChangeListener("tableCellEditor", switchOnRemoval);
				}
				assertTrue(observedCancellation.get(), "the real JTable editor removal must publish the peer");
				assertSame(peerFrame, activeAtWarning.get(), "the peer really was current before alert presentation");
				assertEquals(1, alerts.warnings.size());
				Warning warning = alerts.warnings.getFirst();
				assertEquals(Messages.getString("Message.invalidDate"), warning.message());
				assertSame(fixture.frame, warning.document(), "alert belongs to source, not the current peer");
				assertSame(sheet, warning.parent());
				assertFalse(sheet.isEditing());
				assertEquals(sourceStart, source.getStart());
				assertEquals(peerStart, peerTask.getStart());
				assertEquals(sourceRevision, fixture.project.getMutationState().revision());
				assertEquals(peerRevision, peer.getMutationState().revision());
				assertEquals(sourceDirty, fixture.project.captureDirtyState());
				assertEquals(peerDirty, peer.captureDirtyState());
				assertEquals(sourceHistory, fixture.undo.getEditNames());
				assertEquals(peerHistory, peerUndo.getEditNames());
			});
		}
	}

	@org.junit.jupiter.api.Test
	void invalidDurationRemainsOwnedByTableAndDoesNotModifyTask() throws Exception {
		try (var fixture = new HeadlessDocumentFixture("Before", "Other"); var alerts = new Alerts()) {
			var task = fixture.task(0);
			HeadlessDocumentFixture.onEdt(() -> {
				var sheet = fixture.sheet();
				var model = (SpreadSheetModel) sheet.getModel();
				int col = -1;
				for (int c = 0; c < sheet.getColumnCount(); c++) {
					var field = model.getFieldInViewColumn(c);
					if (field != null && "Field.duration".equals(field.getId())) { col = c; break; }
				}
				assertTrue(col >= 0);
				int row = sheet.taskNodeToViewRow((com.microproject.node.Node) fixture.project.getTaskModel().search(task));
				assertTrue(row >= 0);
				fixture.undo.clear();
				long start = task.getStart(), finish = task.getEnd(), duration = task.getDurationMillis();
				var dirty = fixture.project.captureDirtyState();
				long revision = fixture.project.getMutationState().revision();
				var history = List.copyOf(fixture.undo.getEditNames());
				sheet.changeSelection(row, col, false, false);
				assertTrue(sheet.editCellAt(row, col));
				var text = (JTextComponent) sheet.getEditorComponent();
				text.setText("2 unknown");
				fire(text, KeyEvent.VK_ENTER);
				assertEquals(1, alerts.errors.size(), "a real duration refusal must be presented");
				var warning = alerts.errors.getFirst();
				assertEquals(Messages.getString("Message.invalidDuration"), warning.message());
				assertSame(sheet, warning.parent());
				assertSame(fixture.frame, warning.document());
				if (sheet.isEditing()) sheet.getCellEditor().cancelCellEditing();
				assertEquals(start, task.getStart());
				assertEquals(finish, task.getEnd());
				assertEquals(duration, task.getDurationMillis());
				assertEquals(revision, fixture.project.getMutationState().revision());
				assertEquals(dirty, fixture.project.captureDirtyState());
				assertEquals(history, fixture.undo.getEditNames());
			});
		}
	}

	private static void fire(JComponent input, int key) {
		Object name = input.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key, 0));
		assertNotNull(name, "actual editor key binding");
		var action = input.getActionMap().get(name);
		assertNotNull(action);
		action.actionPerformed(new ActionEvent(input, ActionEvent.ACTION_PERFORMED, String.valueOf(name)));
	}

	private record Warning(Object message, Object parent, Component document) {
		static Warning capture(Object message, Object parent) {
			return new Warning(message, parent, parent instanceof Component c
				? SwingUtilities.getAncestorOfClass(DocumentFrame.class, c) : null);
		}
	}

	private static final class Alerts implements AutoCloseable, AlertPresenter {
		final List<Warning> warnings = new ArrayList<>(), errors = new ArrayList<>();
		final boolean oldClient = Environment.isClientSide(), oldBatch = Environment.isBatchMode();
		final AlertPresenter prior;
		Runnable onWarning = () -> {};
		Alerts() throws Exception {
			var field = Alert.class.getDeclaredField("presenter");
			field.setAccessible(true);
			prior = (AlertPresenter) field.get(null);
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			Alert.setPresenter(this);
		}
		@Override public void warn(Object message, Object parent) { warnings.add(Warning.capture(message, parent)); onWarning.run(); }
		@Override public void error(Object message, Object parent) { errors.add(Warning.capture(message, parent)); }
		@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
		@Override public int confirm(Object message) { return Alert.CANCEL_OPTION; }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { warn(message, parent); }
		@Override public void close() {
			Alert.setPresenter(prior);
			Environment.setClientSide(oldClient);
			Environment.setBatchMode(oldBatch);
		}
	}
}
