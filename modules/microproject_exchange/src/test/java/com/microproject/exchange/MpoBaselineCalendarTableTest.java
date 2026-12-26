/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Issue #3348: baseline profiles store each distinct calendar once and refer to it. */
class MpoBaselineCalendarTableTest {
	/** Saved before version 2, so its baseline profiles are version 1. */
	private static final Path VERSION_1 = Path.of("testdata", "save-output-3286-input.mpo");

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;

	@Test void onlyCalendarsWithEqualContentShareAnId() {
		var table = new MpoBaselineProfilesJson.CalendarTable(MpoFileImporter.JSON.createArrayNode());
		WorkingCalendar first = WorkingCalendar.getStandardBasedInstance();
		first.setName("Same");
		WorkingCalendar copy = first.makeScratchCopy();
		WorkingCalendar changed = first.makeScratchCopy();
		changed.setWeekDay(1, WorkDay.getNonWorkingDay());
		int id = table.reference(first);
		assertEquals(id, table.reference(copy));
		assertNotEquals(id, table.reference(changed), "a shared name must not merge different calendars");
	}

	@Test void version1OpensAndIsSavedAsAVersion2TableThatReopens() throws Exception {
		assertEquals(1, profiles(VERSION_1).path("version").intValue());
		Path saved = save(open(VERSION_1), "saved.mpo");
		ObjectNode root = profiles(saved);
		assertEquals(2, root.path("version").intValue());
		assertTrue(root.path("calendars").size() < root.path("tasks").size(), "equal calendars are stored once");
		open(saved);
	}

	/** Releases before version 2 refuse any other version, also when the entry lists no baseline. */
	@Test void aProjectWithoutBaselinesKeepsTheVersion1Entry() throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("plain", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		opened.open(project);
		project.createScriptedTask().setName("Task");

		Path saved = save(project, "plain.mpo");

		assertEquals(MpoFileImporter.JSON.readTree("{\"version\":1,\"tasks\":[]}"), profiles(saved));
		open(saved);
	}

	@Test void damagedReferencesAreRefused() throws Exception {
		Path saved = save(open(VERSION_1), "saved.mpo");
		Project project = open(saved);
		ObjectNode valid = profiles(saved);
		assertDoesNotThrow(() -> restore(project, valid));
		assertRefused(project, valid, root -> root.remove("calendars"));
		assertRefused(project, valid, root -> ((ObjectNode) root.path("tasks").get(0)).remove("fixedCostCalendarRef"));
		assertRefused(project, valid, root -> ((ObjectNode) root.path("tasks").get(0)).put("fixedCostCalendarRef", 9999));
		assertRefused(project, valid, root -> ((ObjectNode) root.path("tasks").get(0)).put("fixedCostCalendarRef", "0"));
		assertRefused(project, valid, root -> table(root).add(table(root).get(0).deepCopy()));
		assertRefused(project, valid, root -> ((ObjectNode) table(root).addObject().put("id", 9999))
				.set("calendar", table(root).get(0).path("calendar").deepCopy()));
		assertRefused(project, valid, root -> ((ObjectNode) table(root).get(0)).remove("calendar"));
		assertRefused(project, valid, root -> {
			ObjectNode unused = table(root).addObject().put("id", 9999);
			ObjectNode definition = (ObjectNode) table(root).get(0).path("calendar").deepCopy();
			unused.set("calendar", definition.put("name", "Unused"));
		});
	}

	private static ArrayNode table(ObjectNode root) {
		return (ArrayNode) root.path("calendars");
	}

	private static void assertRefused(Project project, ObjectNode valid, Consumer<ObjectNode> damage) {
		ObjectNode root = (ObjectNode) valid.deepCopy();
		damage.accept(root);
		assertThrows(IOException.class, () -> restore(project, root));
	}

	private static void restore(Project project, ObjectNode root) throws IOException {
		MpoBaselineProfilesJson.restoreBaselineProfiles(project, MpoFileImporter.jsonBytes(root));
	}

	private static ObjectNode profiles(Path file) throws Exception {
		try (var zip = new ZipFile(file.toFile())) {
			return (ObjectNode) MpoFileImporter.JSON.readTree(zip.getInputStream(
					zip.getEntry(MpoFileImporter.BASELINE_PROFILES_ENTRY)).readAllBytes());
		}
	}

	private Project open(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toAbsolutePath().toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}

	private Path save(Project project, String name) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		Path file = dir.resolve(name);
		writer.setFileName(file.toString());
		writer.exportFile();
		return file;
	}
}
