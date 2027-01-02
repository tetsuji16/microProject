/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.calendar.BaseCalendarChoicesFixture;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.options.CalendarOption;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** #4305: independently saved real MPOs, opened in either order, keep an active external predecessor. */
class MpoExternalLinkAdmissionTest {
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@RegisterExtension final BaseCalendarChoicesFixture calendars = new BaseCalendarChoicesFixture();
	@TempDir Path dir;

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void openingBothMpoDocumentsResolvesTheActiveLinkAndNewPredecessorDates(boolean successorFirst) throws Exception {
		Path firstFile = dir.resolve("predecessor.mpo");
		Path secondFile = dir.resolve("successor.mpo");
		var projects = new ArrayList<Project>();
		var poolFactory = ResourcePoolFactory.getInstance();
		var oldPools = new ArrayList<>(poolFactory.getResourcePools());
		try {
			Project authoredPredecessor = create("Predecessor", firstFile, 61031L); projects.add(authoredPredecessor);
			Project authoredSuccessor = create("Successor", secondFile, 61032L); projects.add(authoredSuccessor);
			NormalTask pred = authoredPredecessor.createScriptedTask(); pred.setName("Pred");
			NormalTask succ = authoredSuccessor.createScriptedTask(); succ.setName("Succ");
			long day = CalendarOption.getInstance().getMillisPerDay();
			pred.setDuration(day); succ.setDuration(day);
			DependencyService.getInstance().newDependency(pred, succ, DependencyType.FS, 0L, this);
			authoredPredecessor.recalculate(); authoredSuccessor.recalculate();
			long oldStart = succ.getStart();
			save(authoredSuccessor, secondFile);
			// The predecessor file changes after the referring successor was saved.
			pred.setDuration(3L * day);
			authoredPredecessor.recalculate();
			assertTrue(pred.getEnd() > oldStart, "fixture contains an obsolete predecessor date in the other file");
			save(authoredPredecessor, firstFile);
			byte[] firstBytes = Files.readAllBytes(firstFile), secondBytes = Files.readAllBytes(secondFile);

			ProjectFactory factory = ProjectFactory.createInstance();
			Project first = readAndAttach(factory, successorFirst ? secondFile : firstFile); projects.add(first);
			Dependency originalEdge = null;
			if (successorFirst) {
				originalEdge = (Dependency) task(first, "Succ").getPredecessorList().getFirst();
				assertTrue(((Task) originalEdge.getPredecessor()).isExternal());
				assertTrue(task(first, "Succ").getStart() < pred.getEnd(), "one open document still lacks the new real date");
			}
			Project second = readAndAttach(factory, successorFirst ? firstFile : secondFile); projects.add(second);
			Project p = successorFirst ? second : first, q = successorFirst ? first : second;
			Task realPred = task(p, "Pred"), realSucc = task(q, "Succ");
			Dependency edge = (Dependency) realSucc.getPredecessorList().findLeft(realPred);
			assertNotNull(edge, "link must bind to the actual other document");
			if (originalEdge != null) assertSame(originalEdge, edge);
			assertSame(realPred, edge.getPredecessor()); assertSame(realSucc, edge.getSuccessor());
			assertFalse(edge.isDisabled(), "a valid opened external link is not a duplicate of itself");
			p.recalculate(); q.recalculate(); p.recalculate(); q.recalculate();
			assertTrue(realSucc.getStart() >= realPred.getEnd(), "real finish-start controls the opened successor");
			assertTrue(realSucc.getStart() > oldStart, "successor uses the updated real predecessor date");
			assertArrayEquals(firstBytes, Files.readAllBytes(firstFile));
			assertArrayEquals(secondBytes, Files.readAllBytes(secondFile));
		} finally {
			for (Project project : projects) {
				project.getResourcePool().removeProject(project);
				poolFactory.retireClosedPool(project.getResourcePool());
			}
			poolFactory.getResourcePools().removeIf(pool -> !oldPools.contains(pool));
		}
	}

	private Project create(String name, Path file, long uid) {
		var undo = new DataFactoryUndoController();
		Project result = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		result.setName(name); result.setUniqueId(uid); result.setLocal(true); result.setFileName(file.toString());
		result.initialize(false, false);
		result.setStart(java.time.LocalDateTime.of(2026, 3, 2, 8, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli());
		return opened.open(result);
	}

	private static void save(Project project, Path file) throws Exception {
		try (var output = Files.newOutputStream(file)) {
			assertTrue(new MpoFileImporter().saveProject(project, output));
		}
	}

	private Project readAndAttach(ProjectFactory factory, Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(factory); reader.setFileName(file.toString()); reader.importFile();
		Project result = opened.open(reader.getProject());
		result.setLocal(true); result.setFileName(file.toString());
		assertTrue(factory.addProject(result, false, false));
		return result;
	}

	private static Task task(Project project, String name) {
		return project.getTaskList().stream().filter(candidate -> name.equals(candidate.getName())).findFirst().orElseThrow();
	}
}
