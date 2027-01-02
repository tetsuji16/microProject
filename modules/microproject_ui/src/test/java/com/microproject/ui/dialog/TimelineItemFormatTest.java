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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import javax.swing.JPanel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.view.views.DockableProjectToolView;
import com.microproject.undo.DataFactoryUndoController;

/** The format of a Timeline item belongs to the document's Timeline and never to the task (#4226). */
class TimelineItemFormatTest {
	private static final Font BASE = new Font(Font.DIALOG, Font.PLAIN, 11);

	@Test
	void formatsOnlyTheChosenItemsAsOneReversibleStep() {
		Project project = project("A");
		Task first = item(project), second = item(project), unchosen = item(project);
		first.setFontColor(0x112233);
		second.setFontBackground(0xF1E2D3);
		List<Object> tasks = taskState(project);
		TimelineItemFormats formats = TimelineItemFormats.of(project);
		AtomicInteger repaints = new AtomicInteger();
		formats.showIn(repaints::incrementAndGet);
		var history = project.getUndoController();
		history.discardAllEdits();
		project.markSaved();
		var before = looks(formats, project);

		assertTrue(apply(project, List.of(first, second), item -> item.withBold(true).withBackground(0x00B050)));
		assertEquals(1, history.getUndoNames(10).size());
		assertEquals(1, repaints.get());
		assertTrue(project.needsSaving());
		for (Task task : List.of(first, second)) {
			assertTrue(look(formats, task).bold());
			assertEquals(0x00B050, look(formats, task).fill());
			assertEquals(null, look(formats, task).labelBackground(), "the fill replaces the cell background of the task");
		}
		assertEquals(0x112233, look(formats, first).color(), "what was not set still follows the task");
		assertEquals(before.get(2), look(formats, unchosen));
		var after = looks(formats, project);

		history.undo();
		assertEquals(before, looks(formats, project));
		history.redo();
		assertEquals(after, looks(formats, project));
		assertEquals(3, repaints.get());
		assertEquals(tasks, taskState(project), "no field or date of any task may change");
	}

	@Test
	void nothingIsRecordedWhenTheLookStaysTheSame() {
		Project project = project("A");
		Task task = item(project);
		task.setFontFamily("Serif");
		task.setFontSize(14);
		task.setFontBold(true);
		var history = project.getUndoController();
		history.discardAllEdits();
		project.markSaved();
		for (UnaryOperator<TimelineItemFormat> same : List.<UnaryOperator<TimelineItemFormat>>of(
				item -> item.withFamily("Serif"), item -> item.withSize(14), item -> item.withBold(true),
				item -> item.withColor(null), item -> item.withBackground(null)))
			assertFalse(apply(project, List.of(task), same));
		assertFalse(history.canUndo());
		assertFalse(project.needsSaving());

		// Automatic differs from a color that follows the task, and so does the same color chosen here.
		task.setFontColor(0xC00000);
		task.setFontBackground(0xFFFF00);
		TimelineItemFormats formats = TimelineItemFormats.of(project);
		assertTrue(apply(project, List.of(task), item -> item.withColor(0xC00000)));
		assertTrue(look(formats, task).ownColor());
		assertTrue(apply(project, List.of(task), item -> item.withColor(null).withBackground(null)));
		assertEquals(null, look(formats, task).color());
		assertEquals(null, look(formats, task).background());
		assertEquals(0xC00000, task.getFontColor());
	}

	@Test
	void refusesTheWholeSelectionWhenOneTargetIsNoWritableItemOfTheDocument() {
		Project project = project("A"), otherProject = project("B");
		Task task = item(project), hidden = item(project), deleted = item(project), foreign = item(otherProject);
		hidden.setDisplayOnTimeline(false);
		project.getTaskList().remove(deleted);
		var history = project.getUndoController();
		history.discardAllEdits();
		TimelineItemFormats formats = TimelineItemFormats.of(project);
		for (Task wrong : List.of(hidden, deleted, foreign))
			assertFalse(apply(project, List.of(task, wrong), item -> item.withBold(true)));
		project.setReadOnly(true);
		assertFalse(apply(project, List.of(task), item -> item.withBold(true)));
		project.setReadOnly(false);
		assertFalse(look(formats, task).bold());
		assertFalse(history.canUndo());

		foreign.setUniqueId(task.getUniqueId());
		assertTrue(apply(project, List.of(task), item -> item.withBold(true)));
		assertFalse(look(formats, foreign).bold(), "a task of a linked file with the same ID is another item");
	}

	@Test
	void historyRefusesReadOnlyDeletedAndConflictingTargetsAsAWhole() {
		Project project = project("A");
		Task first = item(project), second = item(project);
		TimelineItemFormats formats = TimelineItemFormats.of(project);
		var history = project.getUndoController();
		history.discardAllEdits();
		assertTrue(apply(project, List.of(first, second), item -> item.withItalic(true)));
		var formatted = looks(formats, project);

		project.setReadOnly(true);
		history.undo();
		assertTrue(history.canUndo() && !history.canRedo());
		project.setReadOnly(false);

		TimelineItemFormat own = formats.of(second);
		formats.set(second, own.withSize(30));
		history.undo();
		assertTrue(history.canUndo() && !history.canRedo());
		assertTrue(look(formats, first).italic());
		formats.set(second, own);

		int index = project.getTaskList().indexOf(second);
		project.getTaskList().remove(second);
		history.undo();
		assertTrue(history.canUndo() && !history.canRedo());
		assertTrue(look(formats, first).italic());
		project.getTaskList().add(index, second);
		assertEquals(formatted, looks(formats, project));

		history.undo();
		assertFalse(look(formats, first).italic() || look(formats, second).italic());
	}

	@Test
	void theFormatIsSavedWithTheWorkspaceOfTheDocumentAndNotInTheProjectFile(@TempDir Path folder) throws Exception {
		Project project = project("A");
		Task task = item(project), plain = item(project);
		task.setFontColor(0x112233);
		String emptyWorkspace = new TimelineViewSettings(TimelineItemFormats.of(project)).saveSettings();
		assertEquals("", emptyWorkspace, "a Timeline without formats is saved as before");
		String fileBefore = contentXml(project);
		assertTrue(apply(project, List.of(task), item -> item.withFamily("\u6e38\u30b4 = A|b").withSize(18).withBold(false)
			.withItalic(true).withUnderline(true).withColor(0x00000A).withBackground(0x00B050)));
		assertEquals(fileBefore, contentXml(project), "the project file must not change");
		TimelineItemFormat.Look expected = look(TimelineItemFormats.of(project), task);

		Path file = folder.resolve("items.mpo");
		try (var out = Files.newOutputStream(file)) { assertTrue(new MpoFileImporter().saveProject(project, out)); }
		var view = timeline(project, new TimelineViewSettings(TimelineItemFormats.of(project)));
		assertTrue(new CollaborationSession(project, file.toString(), "timeline-test").saveWorkspace(view.createWorkspace(0)));

		Project reopened;
		try (var in = Files.newInputStream(file)) { reopened = new MpoFileImporter().loadProject(in); }
		Task reopenedTask = reopened.findByUniqueId(task.getUniqueId());
		TimelineItemFormats formats = TimelineItemFormats.of(reopened);
		assertEquals(TimelineItemFormat.NONE, formats.of(reopenedTask), "without its workspace the item follows the task");
		assertEquals(0x112233, look(formats, reopenedTask).color());
		timeline(reopened, new TimelineViewSettings(formats)).restoreWorkspace(
			new CollaborationSession(reopened, file.toString(), "timeline-test").loadWorkspace(), 0);
		assertEquals(expected, look(formats, reopenedTask));
		assertEquals(TimelineItemFormat.NONE, formats.of(reopened.findByUniqueId(plain.getUniqueId())));
		assertEquals(0x112233, reopenedTask.getFontColor());
	}

	@Test
	void aRebuiltViewKeepsTheFormatsAndTheirHistory() {
		Project project = project("A");
		Task task = item(project);
		var history = project.getUndoController();
		history.discardAllEdits();
		TimelineItemFormats.of(project).showIn(() -> { });
		assertTrue(apply(project, List.of(task), item -> item.withSize(20)));
		String saved = new TimelineViewSettings(TimelineItemFormats.of(project)).saveSettings();
		history.undo();

		// The display restarts over the open document, with the workspace captured before the Undo.
		TimelineItemFormats formats = TimelineItemFormats.of(project);
		AtomicInteger repaints = new AtomicInteger();
		formats.showIn(repaints::incrementAndGet);
		new TimelineViewSettings(formats).restoreSettings(saved);
		assertEquals(TimelineItemFormat.NONE, formats.of(task), "an older workspace must not bring back what was undone");
		history.redo();
		assertEquals(20, look(formats, task).size());
		assertEquals(1, repaints.get(), "the new view shows the replayed step");
	}

	@Test
	void aDeletedTaskLeavesNoFormatInTheWorkspaceAndMalformedEntriesAreSkipped() {
		Project project = project("A");
		Task task = item(project), deleted = item(project);
		assertTrue(apply(project, List.of(task, deleted), item -> item.withBold(true)));
		project.getTaskList().remove(deleted);
		Properties saved = ViewSettingsState.Codec.read(new TimelineViewSettings(TimelineItemFormats.of(project)).saveSettings());
		assertEquals(java.util.Set.of("item." + task.getUniqueId() + ".bold"), saved.stringPropertyNames());

		Project other = project("B");
		Task target = item(other);
		long id = target.getUniqueId();
		new TimelineViewSettings(TimelineItemFormats.of(other)).restoreSettings("item." + id + ".size=-3\nitem." + id
			+ ".color=red\nitem." + id + ".bold=maybe\nitem." + id + ".background=ff00000\nitem." + id
			+ ".italic=true\nitem.x.bold=true\nitem.99999999999999999999.bold=true\nitem." + id + ".later=1\n");
		assertEquals(TimelineItemFormat.NONE.withItalic(true), TimelineItemFormats.of(other).of(target));
	}

	@Test
	void theTextStyleOfTheTimelineStaysUnderAnItemUntilTheItemSetsItsOwn() {
		Project project = project("A");
		Task task = item(project);
		Font bold = BASE.deriveFont(Font.BOLD);
		assertTrue(TimelineItemFormat.NONE.over(task, bold).bold());
		assertTrue(TimelineItemFormat.NONE.withColor(0xFF0000).over(task, bold).bold());
		assertFalse(TimelineItemFormat.NONE.withBold(false).over(task, bold).bold());
		assertNotEquals(Font.BOLD, TimelineDialogBox.taskFont(bold, task,
			TimelineItemFormat.NONE.withBold(false).over(task, bold)).getStyle());
	}

	private static boolean apply(Project project, List<Task> targets, UnaryOperator<TimelineItemFormat> change) {
		return TimelineItemFormatCommand.apply(project, TimelineItemFormats.of(project), targets, BASE, change);
	}

	private static TimelineItemFormat.Look look(TimelineItemFormats formats, Task task) {
		return formats.of(task).over(task, BASE);
	}

	private static List<TimelineItemFormat.Look> looks(TimelineItemFormats formats, Project project) {
		return project.getTasks().stream().map(task -> look(formats, task)).toList();
	}

	private static List<Object> taskState(Project project) {
		List<Object> state = new ArrayList<>();
		for (Task task : project.getTasks())
			state.add(List.of(TimelineItemFormat.NONE.over(task, BASE), task.isFontStrikethrough(), task.getStart(),
				task.getEnd(), task.isDisplayOnTimeline()));
		return state;
	}

	private static String contentXml(Project project) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, out));
		try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(out.toByteArray()))) {
			for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				if (entry.getName().equals("content.xml")) 
					return new String(zip.readAllBytes(), StandardCharsets.UTF_8)
						.replaceAll("<(CurrentDate|LastSaved)>[^<]*", "<$1>"); // the time of the save
		}
		throw new AssertionError("the project file has no content.xml");
	}

	private static DockableProjectToolView timeline(Project project, TimelineViewSettings settings) {
		JPanel panel = new JPanel();
		panel.putClientProperty(ViewSettingsState.PROPERTY, settings);
		return new DockableProjectToolView(project, "Timeline", panel);
	}

	private static Project project(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static Task item(Project project) {
		Task task = project.createScriptedTask();
		task.setDisplayOnTimeline(true);
		return task;
	}
}
