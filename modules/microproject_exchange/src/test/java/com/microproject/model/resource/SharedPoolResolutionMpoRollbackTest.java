/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.resource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.undo.DataFactoryUndoController;

class SharedPoolResolutionMpoRollbackTest {
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
	void injectedMpoResolutionFailureRestoresDirtyRevisionHistoryAndFiles(boolean poolWins, @TempDir Path folder) throws Exception {
		Path ownerFile = folder.resolve("assignment-owner.mpo");
		Path poolFile = folder.resolve("shared-pool.mpo");
		Project savedOwner = newProject("owner", ownerFile, 4101L);
		Project savedPool = newProject("pool", poolFile, 4102L);
		Resource ownerResource = addResource(savedOwner, "Alex", 5101L);
		Resource poolResource = addResource(savedPool, "Alex", 5101L);
		addAssignment(savedPool, poolResource, 6103L, "Pool assignment");
		addAssignment(savedOwner, ownerResource, 6101L, "First task");
		addAssignment(savedOwner, ownerResource, 6102L, "Second task");
		savedOwner.setSharedResourcePoolFile(poolFile.toString());
		savedOwner.setSharedResourcePoolProjectId(savedPool.getUniqueId());
		savedOwner.setResourcePoolTakesPrecedence(poolWins);
		save(savedPool, poolFile);
		save(savedOwner, ownerFile);

		// Leave the original owner's saved bookings in the live pool, as on a real reopen.
		ProjectFactory factory = ProjectFactory.createInstance();
		Project destination = load(poolFile);
		assertTrue(factory.addProject(destination, false, false));
		assertTrue(factory.addProject(savedOwner, false, false));
		assertSame(destination.getResourcePool(), savedOwner.getResourcePool());
		savedOwner.markSaved();
		var sessions = com.microproject.session.SessionFactory.getInstance();
		var previousQueue = sessions.getJobQueue();
		try {
			sessions.setJobQueue(new com.microproject.job.JobQueue("pool-resolution-close", false));
			factory.removeProject(savedOwner, true, false, false);
			long deadline = System.nanoTime() + 15_000_000_000L;
			while (factory.hasPendingClose(savedOwner) && System.nanoTime() < deadline) Thread.sleep(10);
			assertFalse(factory.hasPendingClose(savedOwner));
		} finally {
			sessions.setJobQueue(previousQueue);
		}
		org.junit.jupiter.api.Assertions.assertNull(factory.findFromId(savedOwner.getUniqueId()));
		var reservations = assignments(savedOwner);
		var reservedResource = reservations.getFirst().getResource();
		assertEquals(2, reservations.size());
		long reservedWork = reservedResource.getWork(null);
		var retiredDirty = savedOwner.captureDirtyState();
		long retiredRevision = savedOwner.getMutationState().revision();
		Project candidate = load(ownerFile);
		candidate.setResourcePoolTakesPrecedence(poolWins);
		candidate.markSaved();
		destination.markSaved();
		List<Assignment> candidateAssignments = assignments(candidate);
		List<Resource> originalResources = candidateAssignments.stream().map(Assignment::getResource).toList();
		byte[] ownerBytes = Files.readAllBytes(ownerFile);
		byte[] poolBytes = Files.readAllBytes(poolFile);
		Project.DirtyState candidateDirty = candidate.captureDirtyState();
		Project.DirtyState destinationDirty = destination.captureDirtyState();
		long candidateRevision = candidate.getMutationState().revision();
		long destinationRevision = destination.getMutationState().revision();
		long candidatePoolRevision = candidate.getResourcePool().getCoordinationRevision();
		long destinationPoolRevision = destination.getResourcePool().getCoordinationRevision();
		boolean candidateCanUndo = candidate.getUndoController().canUndo();
		boolean candidateCanRedo = candidate.getUndoController().canRedo();
		boolean destinationCanUndo = destination.getUndoController().canUndo();
		boolean destinationCanRedo = destination.getUndoController().canRedo();

		try (var resolution = SharedResourcePoolService.getInstance().beginResolutionTransaction()) {
			SharedResourcePoolService.failAfterFirstRewireForTest(() -> { throw new IllegalStateException("injected"); });
			try {
				IllegalStateException failure = assertThrows(IllegalStateException.class,
					() -> SharedResourcePoolService.getInstance().resolve(candidate, List.of(candidate, destination)));
				assertEquals("injected", failure.getMessage());
				if (failure.getSuppressed().length != 0) throw failure;
			} finally {
				SharedResourcePoolService.failAfterFirstRewireForTest(null);
			}
		}

		assertTrue(candidate.getResourcePool().getResourceList().contains(candidateAssignments.get(0).getResource()));
		assertEquals(originalResources, candidateAssignments.stream().map(Assignment::getResource).toList());
		assertEquals(reservedWork, reservedResource.getWork(null));
		for (Assignment reservation : reservations) {
			assertSame(reservedResource, reservation.getResource());
			assertSame(reservation, reservedResource.findAssignment(reservation.getTask()));
		}
		assertEquals(retiredDirty, savedOwner.captureDirtyState());
		assertEquals(retiredRevision, savedOwner.getMutationState().revision());
		assertEquals(candidateDirty, candidate.captureDirtyState());
		assertEquals(destinationDirty, destination.captureDirtyState());
		assertEquals(candidateRevision, candidate.getMutationState().revision());
		assertEquals(destinationRevision, destination.getMutationState().revision());
		assertEquals(candidatePoolRevision, candidate.getResourcePool().getCoordinationRevision());
		assertEquals(destinationPoolRevision, destination.getResourcePool().getCoordinationRevision());
		assertEquals(candidateCanUndo, candidate.getUndoController().canUndo());
		assertEquals(candidateCanRedo, candidate.getUndoController().canRedo());
		assertEquals(destinationCanUndo, destination.getUndoController().canUndo());
		assertEquals(destinationCanRedo, destination.getUndoController().canRedo());
		assertArrayEquals(ownerBytes, Files.readAllBytes(ownerFile));
		assertArrayEquals(poolBytes, Files.readAllBytes(poolFile));
	}

	@Test
	void reloadedMpoCandidateStillResolvesAndRewiresAllAssignments(@TempDir Path folder) throws Exception {
		Path ownerFile = folder.resolve("success-owner.mpo");
		Path poolFile = folder.resolve("success-pool.mpo");
		Project owner = newProject("owner", ownerFile, 4201L);
		Project pool = newProject("pool", poolFile, 4202L);
		Resource ownerResource = addResource(owner, "Alex", 5201L);
		Resource poolResource = addResource(pool, "Alex", 5201L);
		addAssignment(owner, ownerResource, 6201L, "First task");
		addAssignment(owner, ownerResource, 6202L, "Second task");
		owner.setSharedResourcePoolFile(poolFile.toString());
		owner.setSharedResourcePoolProjectId(pool.getUniqueId());
		owner.setResourcePoolTakesPrecedence(true);
		save(pool, poolFile);
		save(owner, ownerFile);

		Project candidate = load(ownerFile);
		Project destination = load(poolFile);
		assertTrue(SharedResourcePoolService.getInstance().resolve(candidate, List.of(candidate, destination)));
		assertSame(destination.getResourcePool(), candidate.getResourcePool());
		assertEquals(2, assignments(candidate).size());
		assertTrue(assignments(candidate).stream().allMatch(assignment -> assignment.getResource() ==
			destination.getResourcePool().getResourceList().stream()
				.filter(resource -> resource.getUniqueId() == 5201L).findFirst().orElseThrow()));
		assertFalse(candidate.isSharedResourcePoolUnresolved());
	}

	private static Project newProject(String name, Path file, long id) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.setName(name);
		project.setUniqueId(id);
		project.setFileName(file.toString());
		return project;
	}

	private static Resource addResource(Project project, String name, long id) {
		Resource resource = project.getResourcePool().newResourceInstance();
		resource.setName(name);
		project.getResourcePool().setResourceUniqueId(resource, id);
		return resource;
	}

	private static void addAssignment(Project project, Resource resource, long taskId, String name) {
		NormalTask task = project.createScriptedTask();
		task.setUniqueId(taskId);
		task.setName(name);
		AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, project, false);
	}

	private static List<Assignment> assignments(Project project) {
		List<Assignment> values = new ArrayList<>();
		for (var task : project.getTasks())
			if (task instanceof NormalTask normal)
				for (Object association : normal.getAssignments())
					if (association instanceof Assignment assignment) values.add(assignment);
		return values;
	}

	private static void save(Project project, Path file) throws Exception {
		MpoFileImporter writer = new MpoFileImporter();
		writer.setProjectFactory(ProjectFactory.createInstance());
		writer.setFileName(file.toString());
		writer.setProject(project);
		writer.exportFile();
	}

	private static Project load(Path file) throws Exception {
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.createInstance());
		reader.setFileName(file.toString());
		try (var input = new FileInputStream(file.toFile())) {
			Project project = reader.loadProject(input);
			project.setFileName(file.toString());
			return project;
		}
	}
}
