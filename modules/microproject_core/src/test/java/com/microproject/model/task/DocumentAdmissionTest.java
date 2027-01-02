/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.undo.DataFactoryUndoController;

class DocumentAdmissionTest {
	private final CalendarService calendars = CalendarService.getInstance();
	private final List<ResourcePool> offered = ResourcePoolFactory.getInstance().getResourcePools();
	private final String name = "admission " + UUID.randomUUID();
	private List<ResourcePool> previouslyOffered;
	private WorkingCalendar base;
	private WorkingCalendar derived;

	@BeforeEach void remember() {
		previouslyOffered = new ArrayList<>(offered);
	}

	@AfterEach void restore() {
		offered.clear();
		offered.addAll(previouslyOffered);
	}

	/** Builds what every reader builds: a pool, a resource, a base calendar and a calendar derived from it. */
	private Project read() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePoolFactory.getInstance().createResourcePool(name, undo);
		pool.newResourceInstance().setName(name);
		base = WorkingCalendar.getStandardBasedInstance();
		base.setName(name);
		calendars.add(base);
		derived = WorkingCalendar.getInstanceBasedOn(base);
		var project = Project.createProject(pool, undo);
		project.setName(name);
		project.setWorkCalendar(derived);
		return project;
	}

	private void assertPublished(Project project, boolean published) {
		assertSame(published ? base : null, CalendarService.findBaseCalendar(name));
		assertEquals(published, calendars.getDerivedCalendars().contains(derived));
		assertEquals(published, ResourcePool.findResource(name) != null);
		assertEquals(published, offered.contains(project.getResourcePool()));
	}

	@Test void registrationsAreVisibleToTheReaderOnlyAndPublishedByOpening() throws Exception {
		Project project;
		try (var admission = DocumentAdmission.begin()) {
			project = read();
			assertSame(base, CalendarService.findBaseCalendar(name), "the reader finds its own calendar");
			assertTrue(calendars.getDerivedCalendars().contains(derived));
			base.invalidate();
			assertTrue(derived.isInvalid(), "an edit while reading still reaches the derived calendar");
			assertNull(java.util.concurrent.CompletableFuture.supplyAsync(() -> CalendarService.findBaseCalendar(name)).get());
			assertSame(project, admission.accept(project));
		}
		assertPublished(project, false);
		derived.getConcreteInstance();
		base.invalidate();
		assertTrue(derived.isInvalid(), "an edit also reaches a document that is not open yet");
		assertTrue(ProjectFactory.createInstance().addProject(project, false, false));
		assertPublished(project, true);
		derived.getConcreteInstance();
		base.invalidate();
		assertTrue(derived.isInvalid());
		DocumentAdmission.discard(project);
		assertPublished(project, true);
	}

	@Test void unacceptedAndDiscardedDocumentsLeaveNothing() {
		var builtIn = calendars.getDefaultInstance();
		var users = builtIn.getObjectsUsing();
		Project refused;
		try (var _ = DocumentAdmission.begin()) {
			refused = read();
			refused.setWorkCalendar(builtIn);
			assertTrue(builtIn.getObjectsUsing().contains(refused));
		}
		assertPublished(refused, false);
		derived.getConcreteInstance();
		base.invalidate();
		assertFalse(derived.isInvalid(), "a refused document no longer takes part in edits");
		assertEquals(users, builtIn.getObjectsUsing());

		Project unwanted;
		try (var admission = DocumentAdmission.begin()) {
			unwanted = admission.accept(read());
			unwanted.setWorkCalendar(builtIn);
		}
		DocumentAdmission.discard(unwanted);
		assertPublished(unwanted, false);
		assertEquals(users, builtIn.getObjectsUsing());
	}

	@Test void innerAdmissionFollowsTheOuterOne() {
		Project copy;
		try (var _ = DocumentAdmission.begin()) {
			try (var inner = DocumentAdmission.begin()) {
				copy = inner.accept(read());
			}
			assertSame(base, CalendarService.findBaseCalendar(name));
		}
		assertTrue(ProjectFactory.createInstance().addProject(copy, false, false));
		assertNull(CalendarService.findBaseCalendar(name), "an internal copy has nothing to publish");

		Project opened;
		WorkingCalendar fallback;
		try (var outer = DocumentAdmission.begin()) {
			try (var _ = DocumentAdmission.begin()) { read(); }
			assertNull(CalendarService.findBaseCalendar(name), "the failed attempt is gone");
			opened = read();
			fallback = base;
			outer.accept(opened);
			assertThrows(IllegalStateException.class, () -> {
				try (var _ = DocumentAdmission.begin()) { outer.accept(opened); }
			});
		}
		DocumentAdmission.publish(opened);
		assertSame(fallback, CalendarService.findBaseCalendar(name));
	}

	@Test void rollbackIsExactAndAllowsAnotherAttempt() {
		var other = ResourcePool.createRourcePool("other", new DataFactoryUndoController());
		var resource = other.newResourceInstance();
		resource.setName(name + " other");
		Project project;
		try (var admission = DocumentAdmission.begin()) { project = admission.accept(read()); }
		var bases = calendars.getBaseCalendars();
		var derivedBefore = calendars.getDerivedCalendars();
		var publication = DocumentAdmission.publish(project);
		assertPublished(project, true);
		publication.rollback();
		assertPublished(project, false);
		assertSame(resource, ResourcePool.findResource(name + " other"));
		assertEquals(bases, calendars.getBaseCalendars());
		assertEquals(derivedBefore, calendars.getDerivedCalendars());
		assertEquals(previouslyOffered, offered);
		DocumentAdmission.publish(project);
		assertPublished(project, true);
	}

	@Test void failedReplacementTakesTheReplacementBack() {
		var factory = ProjectFactory.createInstance();
		var undo = new DataFactoryUndoController();
		var previous = Project.createProject(ResourcePoolFactory.getInstance().createResourcePool("previous", undo), undo);
		previous.setName("previous");
		assertTrue(factory.addProject(previous, false, false));
		Project replacement;
		try (var admission = DocumentAdmission.begin()) { replacement = admission.accept(read()); }
		var portfolio = factory.getPortfolio();
		portfolio.setAfterSharedResourcePoolResolution(() -> { throw new IllegalStateException("injected"); });
		assertThrows(IllegalStateException.class, () -> portfolio.replaceProject(previous, replacement));
		assertPublished(replacement, false);
		assertTrue(offered.contains(previous.getResourcePool()));
		portfolio.setAfterSharedResourcePoolResolution(null);
		assertTrue(portfolio.replaceProject(previous, replacement));
		assertPublished(replacement, true);
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"1931,true,false,1", "-1931,true,false,1", "1931,false,false,1", "-1931,false,false,1", "1931,true,true,1", "-1931,true,true,1", "1931,false,true,1", "-1931,false,true,1", "1931,true,true,2", "-1931,true,true,2", "1931,false,true,2", "-1931,false,true,2"})
	void refusedOpeningRestoresEveryRegistrationAndAllowsRetry(long uid, boolean poolWins, boolean chooser, int failOnRewire) throws Exception {
		var factory = ProjectFactory.createInstance();
		var portfolio = factory.getPortfolio();
		Project candidate;
		try (var admission = DocumentAdmission.begin()) { candidate = admission.accept(read()); }
		candidate.setUniqueId(uid);
		candidate.setFileName("C:/plans/" + name + ".mpo");
		var candidatePool = candidate.getResourcePool();
		var candidateResource = candidatePool.getResourceList().getFirst();
		// Sharer precedence rewires existing destination assignments, not the sharer's own.
		var ownerTask = new NormalTask(candidate);
		candidate.connectTask(ownerTask);
		var ownerAssignment = com.microproject.model.assignment.AssignmentService.getInstance()
			.newAssignment(ownerTask, candidateResource, 1D, 0L, this, false);
		var peers = new ArrayList<Project>();
		var assigned = new ArrayList<com.microproject.model.assignment.Assignment>();
		for (int i = 0; i < 2; i++) {
			var undo = new DataFactoryUndoController();
			var peer = Project.createProject(ResourcePoolFactory.getInstance().createResourcePool(name + i, undo), undo);
			peer.setName(name + i);
			peer.setFileName("C:/plans/" + name + i + ".mpo");
			var resource = peer.getResourcePool().newResourceInstance();
			resource.setName("peer resource");
			resource.setUniqueId(candidateResource.getUniqueId());
			var task = new NormalTask(peer);
			peer.connectTask(task);
			assigned.add(com.microproject.model.assignment.AssignmentService.getInstance()
				.newAssignment(task, resource, 1D, 0L, this, false));
			peer.setSharedResourcePoolFile(candidate.getFileName());
			peer.setSharedResourcePoolProjectId(uid);
			peer.setResourcePoolTakesPrecedence(poolWins);
			assertTrue(factory.addProject(peer, false, false));
			peers.add(peer);
		}
		var resources = assigned.stream().map(a -> a.getResource()).toList();
		var pools = peers.stream().map(Project::getResourcePool).toList();
		var revisions = peers.stream().map(p -> p.getMutationState().revision()).toList();
		var dirty = peers.stream().map(Project::captureDirtyState).toList();
		var offersBefore = new ArrayList<>(offered);
		var injected = new IllegalStateException("rewire");
		var hook = com.microproject.model.resource.SharedResourcePoolService.class
			.getDeclaredMethod("failAfterFirstRewireForTest", Runnable.class);
		hook.setAccessible(true);
		var rewires = new java.util.concurrent.atomic.AtomicInteger();
		var creates = new java.util.concurrent.atomic.AtomicInteger();
		portfolio.getObjectEventManager().addListener(event -> {
			if (event.isCreate() && event.getObject() == candidate) creates.incrementAndGet();
		});
		hook.invoke(null, new Runnable() {
			@Override public void run() {
				if (rewires.incrementAndGet() == failOnRewire) throw injected;
				try { hook.invoke(null, this); }
				catch (ReflectiveOperationException unexpected) { throw new AssertionError(unexpected); }
			}
		});
		try {
			assertSame(injected, assertThrows(IllegalStateException.class,
				() -> openCandidate(factory, candidate, chooser)));
		} finally { hook.invoke(null, (Object) null); }
		assertEquals(failOnRewire, rewires.get());
		assertEquals(0, creates.get(), "refused candidate must not be published to desktop observers");
		assertNull(portfolio.exactAttachedProjectNode(candidate));
		assertFalse(candidatePool.getProjects().stream().anyMatch(p -> p == candidate));
		assertEquals(offersBefore, offered);
		assertSame(candidateResource, ownerAssignment.getResource());
		assertPublished(candidate, false);
		for (int i = 0; i < peers.size(); i++) {
			assertSame(pools.get(i), peers.get(i).getResourcePool());
			assertSame(resources.get(i), assigned.get(i).getResource());
			assertEquals(revisions.get(i).longValue(), peers.get(i).getMutationState().revision());
			assertEquals(dirty.get(i), peers.get(i).captureDirtyState());
		}
		assertTrue(openCandidate(factory, candidate, chooser));
		assertNotNull(portfolio.exactAttachedProjectNode(candidate));
		assertEquals(1, creates.get(), "successful retry publishes exactly once");
		for (var peer : peers) assertSame(candidatePool, peer.getResourcePool());
		assertEquals(1, candidatePool.getProjects().stream().filter(p -> p == candidate).count());
	}

	private boolean openCandidate(ProjectFactory factory, Project candidate, boolean chooser) throws Exception {
		if (!chooser) return factory.addProject(candidate, false, false);
		var load = new com.microproject.job.Job(new com.microproject.job.JobQueue("admission", false), "load", "load", false);
		var result = new java.util.concurrent.atomic.AtomicBoolean();
		com.microproject.util.UiDispatch.setDispatcher(new com.microproject.util.UiDispatcher() {
			@Override public void invokeLater(Runnable task) { javax.swing.SwingUtilities.invokeLater(task); }
			@Override public boolean isDispatchThread() { return javax.swing.SwingUtilities.isEventDispatchThread(); }
		});
		try {
			javax.swing.SwingUtilities.invokeAndWait(() -> result.set(factory.getPortfolio().addVerifiedChooserMpo(candidate, load, () -> true)));
		} catch (java.lang.reflect.InvocationTargetException wrapped) {
			if (wrapped.getCause() instanceof RuntimeException failure) throw failure;
			if (wrapped.getCause() instanceof Error failure) throw failure;
			throw wrapped;
		} finally { com.microproject.util.UiDispatch.setDispatcher(null); }
		return result.get();
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"false,false", "true,false", "false,true", "true,true"})
	void createObserverFailureIsReportedButDoesNotWithdrawCommittedDocument(boolean chooser, boolean fatal) throws Exception {
		var factory = ProjectFactory.createInstance();
		Project candidate;
		try (var admission = DocumentAdmission.begin()) { candidate = admission.accept(read()); }
		Throwable expected = fatal ? new InternalError("post-commit notification") : new IllegalStateException("post-commit notification");
		var calls = new java.util.concurrent.atomic.AtomicInteger();
		factory.getPortfolio().getObjectEventManager().addListener(event -> {
			if (event.isCreate() && event.getObject() == candidate) {
				calls.incrementAndGet();
				if (expected instanceof Error error) throw error;
				throw (RuntimeException) expected;
			}
		});
		assertSame(expected, assertThrows(expected.getClass(), () -> openCandidate(factory, candidate, chooser)));
		assertEquals(1, calls.get());
		assertNotNull(factory.getPortfolio().exactAttachedProjectNode(candidate));
		assertTrue(candidate.getResourcePool().getProjects().stream().anyMatch(p -> p == candidate));
		assertPublished(candidate, true);
	}

	/** A successful active rebind is itself reversible when a later shared-pool resolution refuses admission. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"true,true,1", "false,false,1", "true,false,2", "false,true,2"})
	void failedAdmissionRestoresActiveExternalLinksInBothOwnersAndRetry(boolean chooser, boolean poolWins, int failOn) throws Exception {
		var factory = ProjectFactory.createInstance();
		var portfolio = factory.getPortfolio();
		Project peer1 = activePeer("first", 1932L), peer2 = activePeer("second", 1933L);
		NormalTask firstSuccessor = peer1.createScriptedTask(); firstSuccessor.setUniqueId(88201L);
		NormalTask secondSuccessor = peer2.createScriptedTask(); secondSuccessor.setUniqueId(88301L);
		Project candidate;
		NormalTask candidatePredecessor, candidateLocal;
		NormalTask candidatePlaceholder;
		com.microproject.model.dependency.Dependency candidateOwned;
		try (var admission = DocumentAdmission.begin()) {
			Project building = read();
			building.setUniqueId(1931L);
			building.setFileName("C:/plans/" + name + ".mpo");
			candidatePredecessor = building.createScriptedTask(); candidatePredecessor.setUniqueId(88101L);
			candidateLocal = building.createScriptedTask(); candidateLocal.setUniqueId(88102L);
			candidatePlaceholder = externalPlaceholder(building, peer2, secondSuccessor);
			candidateOwned = externalLink(candidateLocal, candidatePlaceholder);
			candidate = admission.accept(building);
		}
		var candidatePool = candidate.getResourcePool();
		var candidateResource = candidatePool.getResourceList().getFirst();
		NormalTask peerPlaceholder = externalPlaceholder(peer1, candidate, candidatePredecessor);
		var peerOwned = externalLink(peerPlaceholder, firstSuccessor);
		var assignments = com.microproject.model.assignment.AssignmentService.getInstance();
		assignments.newAssignment(candidatePredecessor, candidateResource, 1D, 0L, this, false);
		var peerAssignments = new ArrayList<com.microproject.model.assignment.Assignment>();
		for (int index = 0; index < 2; index++) {
			Project peer = List.of(peer1, peer2).get(index);
			var resource = peer.getResourcePool().newResourceInstance();
			resource.setName("peer resource");
			resource.setUniqueId(candidateResource.getUniqueId());
			peerAssignments.add(assignments.newAssignment(List.of(firstSuccessor, secondSuccessor).get(index), resource, 1D, 0L, this, false));
			peer.setSharedResourcePoolFile(candidate.getFileName());
			peer.setSharedResourcePoolProjectId(candidate.getUniqueId());
			peer.setResourcePoolTakesPrecedence(poolWins);
		}
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		candidatePredecessor.setDuration(3L * day);
		candidateLocal.setDuration(3L * day);
		firstSuccessor.setDuration(day);
		secondSuccessor.setDuration(day);
		var projects = List.of(peer1, peer2, candidate);
		for (Project project : projects) project.initialize(false, false);
		assertTrue(factory.addProject(peer1, false, false));
		assertTrue(factory.addProject(peer2, false, false));
		for (Project project : projects) {
			project.recalculate();
			project.markSaved();
			project.getUndoController().clear();
			project.getUndoController().addEdit(new javax.swing.undo.AbstractUndoableEdit() {
				@Override public String getPresentationName() { return "existing history"; }
			});
		}
		long oldFirstStart = firstSuccessor.getStart(), oldSecondStart = secondSuccessor.getStart();
		assertTrue(oldFirstStart < candidatePredecessor.getEnd());
		assertTrue(oldSecondStart < candidateLocal.getEnd());
		assertFalse(peerOwned.isDisabled()); assertFalse(candidateOwned.isDisabled());
		var oldDates = projectDates(projects);
		var dirty = projects.stream().map(Project::captureDirtyState).toList();
		var revisions = projects.stream().map(project -> project.getMutationState().revision()).toList();
		var undo = projects.stream().map(project -> project.getUndoController().getUndoPresentationName()).toList();
		var resources = peerAssignments.stream().map(assignment -> assignment.getResource()).toList();
		var pools = projects.stream().map(Project::getResourcePool).toList();
		var work = peerAssignments.stream().map(assignment -> assignment.getWork(null)).toList();
		var events = new java.util.concurrent.atomic.AtomicInteger();
		for (Project project : projects) {
			project.addObjectListener(event -> events.incrementAndGet());
			project.addScheduleListener(event -> events.incrementAndGet());
		}
		var creates = new java.util.concurrent.atomic.AtomicInteger();
		portfolio.getObjectEventManager().addListener(event -> {
			if (event.isCreate() && event.getObject() == candidate) creates.incrementAndGet();
		});
		var hook = com.microproject.model.resource.SharedResourcePoolService.class
			.getDeclaredMethod("failAfterFirstRewireForTest", Runnable.class);
		hook.setAccessible(true);
		var rewires = new java.util.concurrent.atomic.AtomicInteger();
		var refused = new IllegalStateException("after active external links");
		hook.invoke(null, new Runnable() {
			@Override public void run() {
				if (rewires.incrementAndGet() != failOn) {
					try { hook.invoke(null, this); } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
					return;
				}
				assertSame(candidatePredecessor, peerOwned.getPredecessor());
				assertSame(secondSuccessor, candidateOwned.getSuccessor());
				assertFalse(peerOwned.isDisabled(), "real predecessor link was active before the refusal");
				assertFalse(candidateOwned.isDisabled(), "real successor link was active before the refusal");
				peer1.recalculate(); peer2.recalculate(); candidate.recalculate(); peer1.recalculate(); peer2.recalculate();
				assertTrue(firstSuccessor.getStart() > oldFirstStart, "active admitted predecessor changes the earlier document");
				assertTrue(secondSuccessor.getStart() > oldSecondStart, "candidate-owned admitted link changes the other earlier document");
				throw refused;
			}
		});
		try {
			assertSame(refused, assertThrows(IllegalStateException.class, () -> openCandidate(factory, candidate, chooser)));
		} finally { hook.invoke(null, (Object) null); }
		assertEquals(failOn, rewires.get());
		assertEquals(0, creates.get());
		assertEquals(0, events.get(), "withdrawn graph and schedule facts are not published");
		assertNull(portfolio.exactAttachedProjectNode(candidate));
		assertSame(peerPlaceholder, peerOwned.getPredecessor());
		assertSame(candidatePlaceholder, candidateOwned.getSuccessor());
		assertTrue(peerPlaceholder.isExternal()); assertTrue(candidatePlaceholder.isExternal());
		assertFalse(peerOwned.isDisabled()); assertFalse(candidateOwned.isDisabled());
		assertTrue(peer1.getTaskList().stream().anyMatch(task -> task == peerPlaceholder));
		assertTrue(candidate.getTaskList().stream().anyMatch(task -> task == candidatePlaceholder));
		var restoredDates = projectDates(projects);
		assertEquals(oldDates.size(), restoredDates.size());
		oldDates.forEach((task, dates) -> assertEquals(dates, restoredDates.get(task), task.getName()));
		for (int index = 0; index < projects.size(); index++) {
			Project project = projects.get(index);
			assertSame(pools.get(index), project.getResourcePool());
			assertEquals(dirty.get(index), project.captureDirtyState());
			assertEquals(revisions.get(index).longValue(), project.getMutationState().revision());
			assertEquals(undo.get(index), project.getUndoController().getUndoPresentationName());
			assertTrue(project.getUndoController().canUndo());
			assertEquals(0, project.retainedExternalTaskResolutionCount());
			if (index < peerAssignments.size()) {
				assertSame(resources.get(index), peerAssignments.get(index).getResource());
				assertEquals(work.get(index).longValue(), peerAssignments.get(index).getWork(null));
			}
		}
		assertTrue(openCandidate(factory, candidate, chooser));
		assertEquals(1, creates.get());
		assertSame(candidatePredecessor, peerOwned.getPredecessor());
		assertSame(secondSuccessor, candidateOwned.getSuccessor());
		assertFalse(peerOwned.isDisabled()); assertFalse(candidateOwned.isDisabled());
		peer1.recalculate(); peer2.recalculate(); candidate.recalculate();
		assertTrue(firstSuccessor.getStart() > oldFirstStart);
		assertTrue(secondSuccessor.getStart() > oldSecondStart);
		for (Project project : projects) assertEquals(0, project.retainedExternalTaskResolutionCount());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
	void externalResolutionBatchReversesReceiptsAcrossManagersAndStopsAfterFatal(boolean fatal) {
		var owner = activePeer("batch owner", 9911L);
		var other = activePeer("batch other", 9912L);
		var manager1 = new ExternalTaskManager();
		var manager2 = new ExternalTaskManager();
		var batch = new ExternalTaskResolutionBatch();
		var first = new NormalTask(owner);
		var second = new NormalTask(other);
		var third = new NormalTask(owner);
		var order = new ArrayList<String>();
		Throwable refusal = fatal ? new InternalError("fatal restore") : new IllegalStateException("ordinary restore");
		batch.record(manager1, owner, first, 0, () -> order.add("first"), java.util.Set.of(owner));
		batch.record(manager2, other, second, 0, () -> {
			order.add("second");
			if (refusal instanceof Error error) throw error;
			throw (RuntimeException) refusal;
		}, java.util.Set.of(other));
		batch.record(manager1, owner, third, 0, () -> order.add("third"), java.util.Set.of(owner));
		assertSame(refusal, assertThrows(Throwable.class, batch::rollback));
		assertEquals(fatal ? List.of("third", "second") : List.of("third", "second", "first"), order);
		assertTrue(third.isExternal());
		assertEquals(!fatal, first.isExternal());
		assertEquals(0, manager1.retainedResolutionCount());
		assertEquals(0, manager2.retainedResolutionCount());
		batch.rollback();
		assertEquals(fatal ? List.of("third", "second") : List.of("third", "second", "first"), order);
	}

	private static final class AdmissionFatalPool extends ResourcePool {
		private Error failure;
		private int restoreCalls;
		AdmissionFatalPool(DataFactoryUndoController undo) {
			super("fault source", undo);
			initializeOutlines();
		}
		@Override public void restoreSharedPoolState(PoolState state) {
			restoreCalls++;
			if (failure != null) throw failure;
			super.restoreSharedPoolState(state);
		}
	}

	/** Fatal shared-pool restoration cannot start another model restore through the already-open external batch. */
	@Test
	void fatalRewireRestoreStopsExternalReceiptRestorationAndProtectsAffectedOwners() throws Exception {
		var factory = ProjectFactory.createInstance();
		var portfolio = factory.getPortfolio();
		var undo = new DataFactoryUndoController();
		var source = new AdmissionFatalPool(undo);
		Project peer = Project.createProject(source, undo);
		peer.setName(name + " peer"); peer.setUniqueId(9212L); peer.setFileName("C:/plans/" + name + "-peer.mpo");
		Project unrelated = activePeer("unrelated", 9213L);
		NormalTask successor = peer.createScriptedTask(); successor.setUniqueId(91202L);
		Project candidate;
		try (var admission = DocumentAdmission.begin()) { candidate = admission.accept(read()); }
		candidate.setUniqueId(9211L); candidate.setFileName("C:/plans/" + name + ".mpo");
		NormalTask predecessor = candidate.createScriptedTask(); predecessor.setUniqueId(91201L);
		var placeholder = externalPlaceholder(peer, candidate, predecessor);
		var edge = externalLink(placeholder, successor);
		var candidateResource = candidate.getResourcePool().getResourceList().getFirst();
		var peerResource = peer.getResourcePool().newResourceInstance();
		peerResource.setName("peer resource"); peerResource.setUniqueId(candidateResource.getUniqueId());
		var assignments = com.microproject.model.assignment.AssignmentService.getInstance();
		assignments.newAssignment(predecessor, candidateResource, 1D, 0L, this, false);
		assignments.newAssignment(successor, peerResource, 1D, 0L, this, false);
		peer.setSharedResourcePoolFile(candidate.getFileName());
		peer.setSharedResourcePoolProjectId(candidate.getUniqueId());
		peer.setResourcePoolTakesPrecedence(true);
		for (Project project : List.of(peer, candidate, unrelated)) project.initialize(false, false);
		assertTrue(factory.addProject(peer, false, false));
		assertTrue(factory.addProject(unrelated, false, false));
		for (Project project : List.of(peer, candidate, unrelated)) {
			project.markSaved(); project.getUndoController().clear();
		}
		long peerRevision = peer.getMutationState().revision();
		long unrelatedRevision = unrelated.getMutationState().revision();
		var creates = new java.util.concurrent.atomic.AtomicInteger();
		portfolio.getObjectEventManager().addListener(event -> {
			if (event.isCreate() && event.getObject() == candidate) creates.incrementAndGet();
		});
		var fatal = new InternalError("fatal peer restore");
		var ordinary = new IllegalStateException("relink refused");
		var hook = com.microproject.model.resource.SharedResourcePoolService.class
			.getDeclaredMethod("failAfterFirstRewireForTest", Runnable.class);
		hook.setAccessible(true);
		hook.invoke(null, (Runnable) () -> {
			assertSame(predecessor, edge.getPredecessor());
			assertFalse(edge.isDisabled());
			source.failure = fatal;
			throw ordinary;
		});
		try {
			assertSame(fatal, assertThrows(Error.class, () -> factory.addProject(candidate, false, false)));
			assertEquals(1, source.restoreCalls);
			assertSame(predecessor, edge.getPredecessor(), "no later external model restore after the first fatal");
			assertEquals(0, creates.get(), "uncommitted candidate has no CREATE publication");
			assertTrue(peer.isContentUncertain()); assertTrue(candidate.isContentUncertain());
			assertTrue(peer.keepsLastGoodState(peer.getFileName())); assertTrue(candidate.keepsLastGoodState(candidate.getFileName()));
			assertFalse(unrelated.isContentUncertain());
			assertEquals(peerRevision, peer.getMutationState().revision());
			assertEquals(unrelatedRevision, unrelated.getMutationState().revision());
			assertFalse(peer.getUndoController().canUndo());
			assertEquals(0, peer.retainedExternalTaskResolutionCount());
			assertEquals(0, candidate.retainedExternalTaskResolutionCount());
			assertFalse(com.microproject.transaction.ProjectMutationState.isCoordinatorHeldByCurrentThread());
		} finally {
			hook.invoke(null, (Object) null);
			source.failure = null;
		}
	}

	/** An invalid-link observer belongs to the commit, not to the provisional rebind before its inverse is recorded. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
	void circularLinkWarningOccursOnlyAfterSuccessfulAdmission(boolean throwAfterCommit) throws Exception {
		var factory = ProjectFactory.createInstance();
		var portfolio = factory.getPortfolio();
		Project peer = activePeer("warning peer", 9312L);
		NormalTask local = peer.createScriptedTask(); local.setUniqueId(93202L);
		Project candidate;
		try (var admission = DocumentAdmission.begin()) { candidate = admission.accept(read()); }
		candidate.setUniqueId(9311L); candidate.setFileName("C:/plans/" + name + ".mpo");
		NormalTask real = candidate.createScriptedTask(); real.setUniqueId(93201L);
		var placeholder = externalPlaceholder(peer, candidate, real);
		var edge = externalLink(placeholder, local);
		var reverse = externalLink(local, real); // only the proposed resolved edge would complete this cycle
		var candidateResource = candidate.getResourcePool().getResourceList().getFirst();
		var peerResource = peer.getResourcePool().newResourceInstance();
		peerResource.setName("peer resource"); peerResource.setUniqueId(candidateResource.getUniqueId());
		var assignments = com.microproject.model.assignment.AssignmentService.getInstance();
		assignments.newAssignment(local, peerResource, 1D, 0L, this, false);
		assignments.newAssignment(real, candidateResource, 1D, 0L, this, false);
		peer.setSharedResourcePoolFile(candidate.getFileName());
		peer.setSharedResourcePoolProjectId(candidate.getUniqueId());
		peer.setResourcePoolTakesPrecedence(true);
		peer.initialize(false, false); candidate.initialize(false, false);
		assertTrue(factory.addProject(peer, false, false));
		assertFalse(edge.isDisabled());
		var warnings = new java.util.concurrent.atomic.AtomicInteger();
		var creates = new java.util.concurrent.atomic.AtomicInteger();
		var observer = new IllegalStateException("postcommit circular warning observer");
		portfolio.getObjectEventManager().addListener(event -> {
			if (event.isCreate() && event.getObject() == candidate) creates.incrementAndGet();
		});
		com.microproject.model.dependency.DependencyWarningNotifications.setCircularLinkWarningHandler(message -> {
			warnings.incrementAndGet();
			assertNotNull(portfolio.exactAttachedProjectNode(candidate), "warning sees a committed document");
			if (throwAfterCommit) throw observer;
		});
		var hook = com.microproject.model.resource.SharedResourcePoolService.class
			.getDeclaredMethod("failAfterFirstRewireForTest", Runnable.class);
		hook.setAccessible(true);
		try {
			if (throwAfterCommit) {
				assertSame(observer, assertThrows(IllegalStateException.class,
					() -> factory.addProject(candidate, false, false)));
			} else {
				var refused = new IllegalStateException("relink refused after invalid link");
				hook.invoke(null, (Runnable) () -> {
					assertSame(real, edge.getPredecessor());
					assertTrue(edge.isDisabled());
					assertEquals(0, warnings.get(), "provisional rebind does not warn");
					throw refused;
				});
				assertSame(refused, assertThrows(IllegalStateException.class,
					() -> factory.addProject(candidate, false, false)));
				hook.invoke(null, (Object) null);
				assertEquals(0, warnings.get(), "failed candidate's warning was withdrawn");
				assertEquals(0, creates.get());
				assertNull(portfolio.exactAttachedProjectNode(candidate));
				assertSame(placeholder, edge.getPredecessor());
				assertFalse(edge.isDisabled());
				assertTrue(factory.addProject(candidate, false, false));
			}
			assertEquals(1, warnings.get());
			assertEquals(1, creates.get(), "other committed callbacks still run after a failed observer");
			assertNotNull(portfolio.exactAttachedProjectNode(candidate));
			assertPublished(candidate, true);
			assertSame(real, edge.getPredecessor());
			assertTrue(edge.isDisabled());
			assertFalse(reverse.isDisabled());
			assertFalse(peer.isContentUncertain());
			assertFalse(candidate.isContentUncertain());
			assertEquals(0, peer.retainedExternalTaskResolutionCount());
			assertEquals(0, candidate.retainedExternalTaskResolutionCount());
		} finally {
			hook.invoke(null, (Object) null);
			com.microproject.model.dependency.DependencyWarningNotifications.setCircularLinkWarningHandler(null);
		}
	}

	private Project activePeer(String suffix, long uid) {
		var undo = new DataFactoryUndoController();
		Project peer = Project.createProject(ResourcePoolFactory.getInstance().createResourcePool(name + suffix, undo), undo);
		peer.setName(name + suffix); peer.setUniqueId(uid); peer.setFileName("C:/plans/" + name + suffix + ".mpo");
		return peer;
	}

	private static NormalTask externalPlaceholder(Project owner, Project target, NormalTask real) {
		NormalTask placeholder = new NormalTask(owner);
		placeholder.setExternal(true);
		placeholder.setProjectId(target.getUniqueId());
		placeholder.setUniqueId(real.getUniqueId());
		placeholder.setExternalProjectFile(target.getFileName());
		owner.connectTask(placeholder);
		owner.addToDefaultOutline(null, com.microproject.node.NodeFactory.getInstance().createNode(placeholder));
		owner.addExternalTask(placeholder);
		return placeholder;
	}

	private static com.microproject.model.dependency.Dependency externalLink(Task predecessor, Task successor) {
		var edge = com.microproject.model.dependency.Dependency.getInstance(predecessor, successor);
		predecessor.getSuccessorList().add(edge); successor.getPredecessorList().add(edge);
		com.microproject.model.dependency.DependencyService.getInstance().updateSentinels(edge);
		return edge;
	}

	private static java.util.Map<Task, List<Long>> projectDates(List<Project> projects) {
		var dates = new java.util.IdentityHashMap<Task, List<Long>>();
		for (Project project : projects)
			for (Task task : project.getTaskList())
				dates.put(task, List.of(task.getStart(), task.getEnd(), (long) task.getCalculationStateCount()));
		return dates;
	}

	@Test void newProjectThatIsNotAddedLeavesThePoolListAlone() {
		var factory = ProjectFactory.createInstance();
		var options = new com.microproject.session.CreateOptions();
		options.setName(name);
		options.setLocal(true);
		options.setVerify(false);
		options.setSync(false);
		Project first;
		try (var admission = DocumentAdmission.begin()) { first = admission.accept(read()); }
		assertTrue(factory.addProject(first, false, false));
		var resource = ResourcePool.findResource(name);
		assertNotNull(resource);
		options.setVerify(true);
		assertNull(factory.createProject(options), "the open project of that name stays");
		assertSame(resource, ResourcePool.findResource(name));
		assertEquals(previouslyOffered.size() + 1, offered.size());
		assertFalse(offered.stream().anyMatch(pool -> pool != first.getResourcePool() && !previouslyOffered.contains(pool)));
	}
}
