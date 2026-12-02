/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;
import com.microproject.model.resource.ResourcePool;
import com.microproject.session.SessionFactory;
import com.microproject.undo.DataFactoryUndoController;

import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

/**
 * Closing a project must not force a full garbage collection: the collection stops every thread, including the
 * window's, for a time that grows with the heap, once for each project closed.
 */
class ProjectCloseWithoutForcedGcTest {
	private final JobQueue originalQueue = SessionFactory.getInstance().getJobQueue();

	@TempDir
	Path folder;

	@BeforeEach
	void useTestQueue() {
		SessionFactory.getInstance().setJobQueue(new JobQueue("close-gc-test", false));
	}

	@AfterEach
	void restoreQueue() {
		SessionFactory.getInstance().setJobQueue(originalQueue);
	}

	@Test
	void closingProjectsDoesNotForceAGarbageCollection() throws Exception {
		ProjectFactory factory = ProjectFactory.createInstance();
		openProject(factory, "first.pod");
		openProject(factory, "second.pod");
		openProject(factory, "third.pod");

		List<String> causes;
		try (Recording recording = new Recording()) {
			recording.enable("jdk.GarbageCollection");
			recording.start();
			closeAll(factory);
			recording.stop();
			Path dump = folder.resolve("close.jfr");
			recording.dump(dump);
			causes = RecordingFile.readAllEvents(dump).stream()
				.map(ProjectCloseWithoutForcedGcTest::cause)
				.toList();
		}

		List<Project> open = new java.util.ArrayList<>();
		factory.getPortfolio().forProjects(open::add);
		assertEquals(List.of(), open, "every project must be closed");
		assertTrue(causes.stream().noneMatch("System.gc()"::equals),
			"closing projects forced a full garbage collection: " + causes);
	}

	private static String cause(RecordedEvent event) {
		return event.hasField("cause") ? event.getString("cause") : "";
	}

	private static void closeAll(ProjectFactory factory) throws InterruptedException {
		CountDownLatch closed = new CountDownLatch(1);
		Job job = factory.getPortfolio().getRemoveAllProjectsJob(new JobRunnable("closed") {
			@Override public Object run() {
				closed.countDown();
				return null;
			}
		}, false, null);
		SessionFactory.getInstance().getLocalSession().schedule(job);
		assertTrue(closed.await(30, TimeUnit.SECONDS), "the close job did not finish");
	}

	private void openProject(ProjectFactory factory, String fileName) throws Exception {
		Path projectFile = Files.writeString(folder.resolve(fileName), "saved project data");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("close gc test", undo), undo);
		project.setLocal(true);
		project.setFileName(projectFile.toString());
		factory.addProject(project, false, false);
	}
}
