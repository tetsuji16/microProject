/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import com.microproject.configuration.Configuration;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

/** "New tasks created" project option (#1841): creation, MPO and MSPDI persistence, older files. */
class NewTasksManualOptionTest {

	@Test
	void spreadsheetRowsFollowTheProjectOption() throws Exception {
		Project project = newProject();
		Task automatic = addRow(project, "Automatic row");
		assertFalse(automatic.isManuallyScheduled(), "the default stays automatic");
		project.setNewTasksManual(true);
		assertTrue(project.isGroupDirty(), "changing the option is an edit");
		Task manual = addRow(project, "Manual row");
		assertTrue(manual.isManuallyScheduled());
		assertFalse(automatic.isManuallyScheduled(), "existing tasks keep their mode");
		project.setNewTasksManual(false);
		assertFalse(addRow(project, "Automatic again").isManuallyScheduled());
	}

	@Test
	void directlyCreatedTasksFollowTheOptionButReplayedOnesDoNot() {
		Project project = newProject();
		project.setNewTasksManual(true);
		assertTrue(((Task) project.createLocalTaskNode(null).getImpl()).isManuallyScheduled());
		assertFalse(((Task) project.createLocalTaskNode(null, false).getImpl()).isManuallyScheduled());
	}

	@Test
	void mpoKeepsTheOptionAndWritesNothingForTheDefault() throws Exception {
		Project project = newProject();
		project.createLocalTaskNode(null);
		byte[] automatic = mpo(project);
		assertFalse(entry(automatic, "settings.xml").contains("newTasks"), "absent means automatic");
		assertFalse(reopenMpo(automatic).isNewTasksManual());

		project.setNewTasksManual(true);
		byte[] manual = mpo(project);
		assertTrue(entry(manual, "settings.xml").contains("<newTasks manual=\"true\"/>"));
		Project reopened = reopenMpo(manual);
		assertTrue(reopened.isNewTasksManual());
		assertEquals(reopenMpo(automatic).isGroupDirty(), reopened.isGroupDirty(), "the option does not dirty an opened file");
		assertTrue(addRow(reopened, "After reopen").isManuallyScheduled());
	}

	@Test
	void olderMpoFilesOpenAutomaticEvenWhenTheirHeaderSaysManual() throws Exception {
		byte[] fixture = Files.readAllBytes(Path.of("testdata", "mpo", "v024-1265-previous-writer.mpo"));
		assertTrue(entry(fixture, "content.xml").contains("<NewTasksAreManual>1</NewTasksAreManual>"),
			"the fixture carries the value earlier writers stored");
		Project project = reopenMpo(fixture);
		assertFalse(project.isNewTasksManual());
		assertFalse(addRow(project, "New row").isManuallyScheduled());
	}

	@Test
	void mspdiCarriesTheOptionBothWays() throws Exception {
		Project project = newProject();
		project.createLocalTaskNode(null);
		project.setNewTasksManual(true);
		String manual = mspdi(project);
		assertTrue(manual.contains("<NewTasksAreManual>1</NewTasksAreManual>"));
		assertTrue(importMspdi(manual).isNewTasksManual());
		project.setNewTasksManual(false);
		String automatic = mspdi(project);
		assertTrue(automatic.contains("<NewTasksAreManual>0</NewTasksAreManual>"));
		assertFalse(importMspdi(automatic).isNewTasksManual());
	}

	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("new-tasks-mode", undo), undo);
		project.initialize(false, false);
		project.setGroupDirty(false);
		return project;
	}

	private Task addRow(Project project, String name) throws Exception {
		NodeModel model = project.getTaskModel();
		Node row = model.newNode((Node) model.getRoot(), 1, NodeModel.NORMAL);
		model.replaceImplAndSetFieldValue(row, null, Configuration.getFieldFromId("Field.name"), this, name, null, NodeModel.NORMAL);
		return project.getTaskList().stream().map(Task.class::cast).filter(task -> name.equals(task.getName()))
			.findFirst().orElseThrow();
	}

	private static byte[] mpo(Project project) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, output));
		return output.toByteArray();
	}

	private static Project reopenMpo(byte[] bytes) throws Exception {
		return new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes));
	}

	private static String mspdi(Project project) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assertTrue(new MicrosoftImporter().saveProject(project, output));
		return output.toString(StandardCharsets.UTF_8);
	}

	private static Project importMspdi(String xml) throws Exception {
		return new MspImporter().importProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
			"xml", (progress, label) -> { });
	}

	private static String entry(byte[] mpo, String name) throws Exception {
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(mpo), StandardCharsets.UTF_8)) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				if (entry.getName().equals(name)) return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
		}
		return "";
	}
}
