/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class TaskDiscussionTest {
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path directory;

	private Project project() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("discussion", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setStart(Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
		project.setStartConstraint(project.getStart());
		for (String name : List.of("Design", "Build")) {
			var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(name);
		}
		for (int i = 0; i < 2; i++) pool.newResourceInstance().setName("Team member");
		project.recalculate();
		undo.clear();
		return opened.open(project);
	}

	@Test void sameNameMentionsSurviveUndoRedoAndMpoWithoutAttachment() throws Exception {
		var p = edt(this::project);
		var task = p.getTaskList().getFirst();
		long start = task.getStart(), finish = task.getEnd();
		var board = edt(() -> new TaskBoard(p));
		var saved = directory.resolve("test.mpo");
		var original = p.getWorkBoardData();
		edt(() -> {
			var panel = board.discussionFor(task.getUniqueId());
			assertEquals(original, p.getWorkBoardData());
			var people = TaskDiscussion.people(p);
			assertEquals(2, people.size());
			assertEquals(people.getFirst().name(), people.getLast().name());
			assertNotEquals(people.getFirst().toString(), people.getLast().toString());
			component(panel, "discussionAuthor", JComboBox.class).setSelectedIndex(0);
			component(panel, "discussionMentions", JList.class).setSelectedIndex(1);
			var input = component(panel, "discussionText", JTextArea.class);
			input.setText("確認してください");
			component(panel, "discussionAttachment", JTextField.class).setText("evidence/plan.pdf");
			var post = component(panel, "discussionPost", JButton.class);
			post.doClick();
			var data = p.getWorkBoardData();
			var c = data.comments().getFirst();
			assertEquals(people.getFirst().id(), c.authorId());
			assertEquals(List.of(people.getLast().id()), c.mentions());
			assertEquals(data.attachments().getFirst().id(), c.attachmentIds().getFirst());
			assertTrue(component(panel, "discussionHistory", JTextArea.class).getText().contains("@" + people.getLast()));
			assertTrue(board.undo());
			assertEquals(original, p.getWorkBoardData());
			assertTrue(board.redo());
			assertEquals(data, p.getWorkBoardData());
			var other = board.discussionFor(p.getTaskList().getLast().getUniqueId());
			assertEquals(Messages.getString("TaskDiscussion.empty"), component(other, "discussionHistory", JTextArea.class).getText());
			var writer = new MpoFileImporter();
			writer.setProject(p);
			writer.setFileName(saved.toString());
			writer.exportFile();
			assertNotNull(writer.getCommittedNativeArchive());
			assertEquals(start, task.getStart());
			assertEquals(finish, task.getEnd());
			return null;
		});
		var imported = edt(() -> {
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(saved.toString());
			reader.importFile();
			return opened.open(reader.getProject());
		});
		var data = imported.getWorkBoardData();
		var comment = data.comments().getFirst();
		assertEquals("確認してください", comment.text());
		assertEquals(1, comment.mentions().size());
		var importedPeople = TaskDiscussion.people(imported);
		assertEquals(importedPeople.getFirst().id(), comment.authorId());
		assertEquals(List.of(importedPeople.getLast().id()), comment.mentions());
		assertEquals(importedPeople.getFirst().name(), importedPeople.getLast().name());
		assertEquals("evidence/plan.pdf", data.attachments().getFirst().path());
		var reopenedTask = imported.getTaskList().stream().filter(t -> t.getName().equals("Design")).findFirst().orElseThrow();
		assertEquals(reopenedTask.getUniqueId(), comment.taskId());
		assertEquals(start, reopenedTask.getStart());
		assertEquals(finish, reopenedTask.getEnd());
		assertFalse(Files.exists(directory.resolve("evidence/plan.pdf")));
		assertFalse(TaskDiscussion.hasLocalFile(saved.toString(), data.attachments().getFirst().path()));
		Files.createDirectories(directory.resolve("evidence"));
		Files.writeString(directory.resolve("evidence/plan.pdf"), "test");
		assertTrue(TaskDiscussion.hasLocalFile(saved.toString(), "evidence/plan.pdf"));
	}

	@Test void invalidDraftOrReadOnlyNeverChangesDiscussion() throws Exception {
		edt(() -> {
			var p = project();
			var board = new TaskBoard(p);
			long task = p.getTaskList().getFirst().getUniqueId();
			var panel = board.discussionFor(task);
			p.setDirty(false);
			var before = p.getWorkBoardData();
			var post = component(panel, "discussionPost", JButton.class);
			post.doClick();
			assertEquals(before, p.getWorkBoardData());
			component(panel, "discussionText", JTextArea.class).setText("draft");
			for (String value : List.of(".. /file", "CON.txt", "dir./file", "name ", "x".repeat(4097), "../escape", "https://example.invalid/data", "/absolute", "C:\\temp", "\\\\server\\file")) {
				component(panel, "discussionAttachment", JTextField.class).setText(value);
				post.doClick();
				assertEquals(before, p.getWorkBoardData());
			}
			long author = TaskDiscussion.people(p).getFirst().id();
			assertThrows(IllegalArgumentException.class, () -> TaskDiscussion.append(p, task, author,
					"x".repeat(com.microproject.model.workboard.WorkBoardData.MAX_TEXT_CHARS + 1), List.of(), null));
			assertThrows(IllegalArgumentException.class, () -> TaskDiscussion.append(p, task, author,
					"draft", List.of(Long.MAX_VALUE), null));
			assertEquals(before, p.getWorkBoardData());
			assertFalse(p.isDirty());
			assertFalse(board.canUndo());
			p.setReadOnly(true);
			component(panel, "discussionAttachment", JTextField.class).setText("");
			post.doClick();
			assertEquals(before, p.getWorkBoardData());
			assertFalse(component(board.discussionFor(task), "discussionPost", JButton.class).isEnabled());
			return null;
		});
	}

	private static <T extends JComponent> T component(Container parent, String name, Class<T> type) {
		for (Component c : parent.getComponents()) {
			if (name.equals(c.getName()) && type.isInstance(c)) return type.cast(c);
			if (c instanceof Container container) {
				T found = component(container, name, type);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static <T> T edt(Callable<T> task) throws Exception {
		var action = new FutureTask<>(task);
		SwingUtilities.invokeAndWait(action);
		return action.get();
	}
}
