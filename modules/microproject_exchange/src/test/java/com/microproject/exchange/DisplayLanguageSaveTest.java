/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.DurationFormat;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/** Issue #3592: the same project saves the same content before and after a change of the display language. */
class DisplayLanguageSaveTest {
	private final Locale previous = Locale.getDefault();

	@AfterEach
	void restore() {
		speak(previous);
	}

	@ParameterizedTest
	@CsvSource({ "en, ja", "ja, en", "en, en" })
	void theSavedContentDoesNotDependOnTheDisplayLanguage(String first, String second, @TempDir Path folder)
			throws Exception {
		speak(Locale.forLanguageTag(first));
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("saved", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		// A fresh scripted task can have a temporary negative UID in a full test run.
		// Use a durable MSPDI-representable UID so an ordinary first overwrite cannot
		// change the identity-map key independently of the display language.
		task.setUniqueId(321601L);
		task.setName("Task");
		var constraint = Configuration.getFieldFromId("Field.constraintType");
		constraint.setText(task, Messages.getString("ConstraintType.ALAP"), null);
		var duration = Configuration.getFieldFromId("Field.duration");
		duration.setText(task, "3d", null);
		project.recalculate();
		Path file = folder.resolve("saved.mpo");
		Map<String, String> before = save(project, file);
		assertEquals(Map.of(321601L, 321601L), MpoSidecarJson.readTaskIdentities(
			before.get(MpoFileImporter.TASK_IDENTITIES_ENTRY).getBytes(java.nio.charset.StandardCharsets.UTF_8)));

		speak(Locale.forLanguageTag(second));
		// Show the values once in the new language, as a rebuilt screen does.
		constraint.getText(task, null);
		DurationFormat.format(task.getDuration());
		assertEquals(before, save(project, file));
	}

	/** Entry name to content, without what differs between any two saves. */
	private static Map<String, String> save(Project project, Path file) throws Exception {
		project.setFileName(file.toString());
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		Map<String, String> entries = new LinkedHashMap<>();
		try (var archive = new ZipInputStream(Files.newInputStream(file))) {
			for (var entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry())
				entries.put(entry.getName(), new String(archive.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
					.replaceAll("<(CurrentDate|Title)>[^<]*</\\1>", ""));
		}
		entries.remove("META-INF/manifest.xml");
		return entries;
	}

	private static void speak(Locale language) {
		Locale.setDefault(language);
		Messages.reset();
	}
}
