/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileInputStream;
import java.nio.file.Path;
import java.util.Iterator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.node.NodeFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;

class MpoDependencySchedulingTest {
	@Test
	void failedUpstreamEditDoesNotDropTheNextLinkWhenSavingAndReopening(@TempDir Path temp) throws Exception {
		var history = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("rollback", history);
		pool.setLocal(true);
		Project project = Project.createProject(pool, history);
		project.initialize(false, false);
		class InterruptedTask extends NormalTask {
			boolean fail;
			InterruptedTask(Project owner) { super(owner); }
			@Override public void updateEndSentinel() {
				super.updateEndSentinel();
				if (!fail) return;
				fail = false;
				throw new IllegalStateException("interrupted link");
			}
		}
		try {
			var a = new InterruptedTask(project);
			project.connectTask(a);
			project.addToDefaultOutline(null, NodeFactory.getInstance().createNode(a));
			var b = project.createScriptedTask();
			var c = project.createScriptedTask();
			var d = project.createScriptedTask();
			a.setName("A"); b.setName("B"); c.setName("C"); d.setName("D");
			a.setId(1L); b.setId(2L); c.setId(3L); d.setId(4L);
			// MPO remaps negative session IDs. Use persistent UIDs distinct from the display IDs above.
			a.setUniqueId(81_001L); b.setUniqueId(81_002L);
			c.setUniqueId(81_003L); d.setUniqueId(81_004L);
			var service = DependencyService.getInstance();
			var first = service.newDependency(b, c, DependencyType.Kind.FS, 0L, this);
			var last = service.newDependency(c, d, DependencyType.Kind.FS, 0L, this);
			project.recalculate();
			history.clear();
			assertSame(last, d.getPredecessorList().findLeft(c));
			a.fail = true;
			var failure = assertThrows(IllegalStateException.class, () -> b.setPredecessors(a.getId() + "FS"));
			assertEquals("interrupted link", failure.getMessage());
			assertFalse(history.canUndo());
			assertNull(a.getSuccessorList().findRight(b));
			assertNull(b.getPredecessorList().findLeft(a));
			assertSame(first, b.getSuccessorList().findRight(c));
			assertSame(first, c.getPredecessorList().findLeft(b));
			assertSame(last, c.getSuccessorList().findRight(d));
			assertSame(last, d.getPredecessorList().findLeft(c));
			project.recalculate();
			assertSame(last, d.getPredecessorList().findLeft(c));

			Path file = temp.resolve("rollback.mpo");
			var writer = new MpoFileImporter();
			writer.setProject(project);
			writer.setFileName(file.toString());
			writer.exportFile();
			assertTrue(writer.markSavedAfterConfirmation(project));
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.setFileName(file.toString());
			reader.importFile();
			Project reopened = reader.getProject();
			try {
				reopened.recalculate();
				Task from = reopened.findByUniqueId(c.getUniqueId());
				Task to = reopened.findByUniqueId(d.getUniqueId());
				var edge = from.getSuccessorList().findRight(to);
				assertNotNull(edge);
				assertSame(edge, to.getPredecessorList().findLeft(from));
				assertEquals(DependencyType.Kind.FS, ((Dependency)edge).getDependencyKind());
				assertTrue(reopened.findByUniqueId(b.getUniqueId()).getPredecessorList().isEmpty());
			} finally { reopened.dispose(); }

			b.setPredecessors(a.getId() + "FS");
			var added = b.getPredecessorList().findLeft(a);
			assertNotNull(added);
			assertTrue(history.canUndo());
			history.undo();
			assertNull(a.getSuccessorList().findRight(b));
			assertNull(b.getPredecessorList().findLeft(a));
			assertSame(last, d.getPredecessorList().findLeft(c));
			assertTrue(history.canRedo());
			history.redo();
			assertSame(added, b.getPredecessorList().findLeft(a));
			assertSame(added, a.getSuccessorList().findRight(b));
			assertSame(last, c.getSuccessorList().findRight(d));
			assertSame(last, d.getPredecessorList().findLeft(c));
		} finally { project.dispose(); }
	}

	@Test
	void ccpmComparisonSampleSchedulesAutomaticSuccessorsAfterTheirPredecessors() throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setProjectFactory(ProjectFactory.getInstance());
		for (String sample : new String[] { "CCPM path comparison English.mpo", "CCPM path comparison 日本語.mpo" }) {
			Project project;
			try (FileInputStream input = new FileInputStream(Path.of("..", "..", "samples", sample).toFile())) {
				project = importer.loadProject(input);
			}
			assertTrue(project.isForward(), sample + " is scheduled from its start date");

			int dependencyCount = 0;
			for (Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
				Task predecessor = (Task) tasks.next();
				assertEquals(0.0D, predecessor.getPercentComplete(), 0.00001D,
					sample + ": " + predecessor.getName() + " must start without actual progress (actual start=" + predecessor.getActualStart()
						+ ", actual duration=" + predecessor.getActualDuration() + ", remaining duration=" + predecessor.getRemainingDuration() + ")");
				assertEquals(0L, predecessor.getActualStart(), sample + ": sample tasks must not have an actual start");
				assertTrue(predecessor.getTotalSlack() >= 0L,
					sample + ": an unconstrained automatic task must not have negative total slack ("
						+ predecessor.getName() + "=" + predecessor.getTotalSlack() + ")");
				for (Object value : predecessor.getSuccessorList()) {
					Dependency dependency = (Dependency) value;
					Task successor = (Task) dependency.getSuccessor();
					dependencyCount++;
					if (!dependency.isDisabled() && !successor.isManuallyScheduled()) {
						long expectedEnd = predecessor.getEffectiveWorkCalendar().add(predecessor.getStart(), predecessor.getDuration(), true);
						assertEquals(expectedEnd, predecessor.getEnd(),
							sample + ": predecessor " + predecessor.getName() + " must retain its scheduled duration");
						long dependencyDate = dependency.calcDependencyDate(true, predecessor.getStart(), predecessor.getEnd(), true);
						assertTrue(successor.getStart() >= dependencyDate,
							sample + ": successor " + successor.getName() + " starts before its predecessor link permits");
					}
				}
			}
			assertFalse(dependencyCount == 0, sample + ": sample must retain predecessor links");
		}
	}
}
