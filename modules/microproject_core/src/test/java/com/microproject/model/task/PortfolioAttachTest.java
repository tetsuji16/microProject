/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/** A project becomes an open document completely or not at all. */
class PortfolioAttachTest {
	private enum Step {
		MEMBERSHIP, EXTERNAL_LINKS, SHARED_POOLS;

		void fail(Portfolio portfolio, boolean fail) {
			Runnable hook = fail ? () -> { throw new IllegalStateException("injected"); } : null;
			switch (this) {
			case MEMBERSHIP -> portfolio.setAfterProjectMembershipReplacement(hook);
			case EXTERNAL_LINKS -> portfolio.setAfterExternalTaskRebinding(hook);
			case SHARED_POOLS -> portfolio.setAfterSharedResourcePoolResolution(hook);
			}
		}
	}

	private final ProjectFactory factory = ProjectFactory.getInstance();
	private final List<ResourcePool> offered = ResourcePoolFactory.getInstance().getResourcePools();
	private final List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();
	private Portfolio savedPortfolio;
	private Portfolio portfolio;
	private List<ResourcePool> savedPools;

	@BeforeEach void isolate() {
		savedPortfolio = factory.portfolio;
		savedPools = List.copyOf(offered);
		portfolio = factory.portfolio = new Portfolio(factory);
		portfolio.addObjectListener(event -> events.add((event.isCreate() ? "create " : event.isDelete() ? "delete " : "other ")
			+ event.getObject()));
	}

	@AfterEach void restore() {
		factory.portfolio = savedPortfolio;
		offered.clear();
		offered.addAll(savedPools);
	}

	@ParameterizedTest
	@EnumSource(Step.class)
	void failedOpeningIsTakenBackAndCanBeRepeated(Step step) {
		// Both open projects wait for the same task of the candidate, which also waits for two tasks of the first.
		Project first = open("first"), second = open("second");
		Project candidate;
		try (var admission = DocumentAdmission.begin()) { candidate = admission.accept(create("candidate")); }
		NormalTask target = candidate.createScriptedTask(), source = first.createScriptedTask();
		NormalTask afterTarget = first.createScriptedTask(), alsoAfterTarget = second.createScriptedTask();
		NormalTask afterSource = candidate.createScriptedTask();
		for (Project project : List.of(first, second, candidate)) project.initialize(false, false);
		Dependency firstLink = linkToClosed(first, target, afterTarget);
		Dependency secondLink = linkToClosed(second, target, alsoAfterTarget);
		Dependency candidateLink = linkToClosed(candidate, source, afterSource);
		Dependency chained = linkToClosed(candidate, afterTarget, afterSource);
		List<Dependency> links = List.of(firstLink, secondLink, candidateLink, chained);
		List<Project> all = List.of(first, second, candidate);
		for (Project project : all) project.markSaved();
		var placeholders = links.stream().map(Dependency::getPredecessor).toList();
		var tasks = all.stream().map(project -> List.copyOf(project.getTaskList())).toList();
		var starts = all.stream().map(PortfolioAttachTest::starts).toList();
		var revisions = all.stream().map(project -> project.getMutationState().revision()).toList();
		long poolRevision = candidate.getResourcePool().getCoordinationRevision();
		var poolsBefore = List.copyOf(offered);

		for (int attempt = 0; attempt < 2; attempt++) {
			step.fail(portfolio, true);
			var failure = assertThrows(IllegalStateException.class, () -> portfolio.addProject(candidate, false, false));
			step.fail(portfolio, false);
			assertEquals("injected", failure.getMessage());
			assertEquals(0, failure.getSuppressed().length);
			assertEquals(List.of(first, second), openProjects());
			assertEquals(List.of(), events, "no window may show a document that is not open");
			assertEquals(poolsBefore, offered);
			assertEquals(List.of(), candidate.getResourcePool().getProjects());
			assertEquals(poolRevision, candidate.getResourcePool().getCoordinationRevision());
			assertEquals(placeholders, links.stream().map(Dependency::getPredecessor).toList());
			for (var placeholder : placeholders) assertTrue(((Task) placeholder).isExternal());
			assertEquals(List.of(), List.copyOf(target.getSuccessorList()));
			assertEquals(List.of(), List.copyOf(source.getSuccessorList()));
			assertEquals(List.of(), List.copyOf(afterTarget.getSuccessorList()));
			assertEquals(List.of(candidateLink, chained), List.copyOf(afterSource.getPredecessorList()));
			assertEquals(List.of(firstLink), List.copyOf(afterTarget.getPredecessorList()));
			assertEquals(tasks, all.stream().map(project -> List.copyOf(project.getTaskList())).toList());
			assertEquals(starts, all.stream().map(PortfolioAttachTest::starts).toList());
			assertEquals(revisions, all.stream().map(project -> project.getMutationState().revision()).toList());
			for (Project project : all) {
				assertFalse(project.isGroupDirty(), () -> project + " is not changed");
				assertFalse(project.getUndoController().canUndo());
				assertEquals(0, project.retainedExternalTaskResolutionCount());
			}
		}

		assertTrue(portfolio.addProject(candidate, false, false));
		assertEquals(List.of("create candidate"), events);
		assertEquals(List.of(first, second, candidate), openProjects());
		assertEquals(List.of(candidate), candidate.getResourcePool().getProjects());
		assertEquals(poolsBefore.size() + 1, offered.size());
		assertSame(target, firstLink.getPredecessor());
		assertSame(target, secondLink.getPredecessor());
		assertSame(source, candidateLink.getPredecessor());
		assertSame(afterTarget, chained.getPredecessor());
		assertEquals(List.of(firstLink, secondLink), List.copyOf(target.getSuccessorList()));
		for (Project project : all) assertEquals(0, project.retainedExternalTaskResolutionCount());
	}

	@Test void projectThatCannotReplaceAnOpenOneLeavesItOpen() throws Exception {
		Project previous = open("same name");
		previous.markSaved();
		Project candidate = create("same name");
		events.clear();
		var session = com.microproject.session.SessionFactory.getInstance();
		var previousQueue = session.getJobQueue();
		session.setJobQueue(new com.microproject.job.JobQueue("portfolio-attach", false));
		boolean wasClient = Environment.isClientSide(), wasBatch = Environment.isBatchMode();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(new AgreeingPresenter());
		try {
			Step.SHARED_POOLS.fail(portfolio, true);
			assertThrows(IllegalStateException.class, () -> portfolio.addProject(candidate, false, true));
			var idle = new java.util.concurrent.CountDownLatch(1);
			var barrier = session.getLocalSession().getEmptyJob("after a close", null);
			barrier.addCompletionRunnable(idle::countDown);
			session.getLocalSession().schedule(barrier);
			assertTrue(idle.await(20, java.util.concurrent.TimeUnit.SECONDS));
			assertTrue(openProjects().stream().anyMatch(project -> project == previous),
				"the open document must not close for one that did not open");
			assertEquals(1, openProjects().size());
			Step.SHARED_POOLS.fail(portfolio, false);
			assertTrue(portfolio.addProject(candidate, false, true));
			assertSame(candidate, openProjects().getLast());
			for (long end = System.nanoTime() + 20_000_000_000L; openProjects().size() > 1 && System.nanoTime() < end;)
				Thread.sleep(10);
			assertEquals(1, openProjects().size());
			assertSame(candidate, openProjects().getFirst());
		} finally {
			session.setJobQueue(previousQueue);
			Alert.setPresenter(null);
			Environment.setClientSide(wasClient);
			Environment.setBatchMode(wasBatch);
		}
	}

	@Test void newDocumentThatCannotBeOpenedLosesItsWindow() throws Exception {
		Project open = open("open");
		var session = com.microproject.session.SessionFactory.getInstance();
		var previousQueue = session.getJobQueue();
		session.setJobQueue(new com.microproject.job.JobQueue("portfolio-attach", false));
		try {
			Step.SHARED_POOLS.fail(portfolio, true);
			var options = new com.microproject.session.CreateOptions();
			options.setLocal(true);
			options.setName("new");
			options.setSync(false);
			Project created = factory.createProject(options);
			for (long end = System.nanoTime() + 20_000_000_000L; events.isEmpty() && System.nanoTime() < end;) Thread.sleep(10);
			assertEquals(List.of("delete new"), List.copyOf(events), "its window was shown before it was registered");
			assertEquals(List.of(open), openProjects());
			assertFalse(offered.contains(created.getResourcePool()));
			Step.SHARED_POOLS.fail(portfolio, false);
		} finally {
			session.setJobQueue(previousQueue);
		}
	}

	@Test void childThatCannotBeOpenedLeavesItsMaster() {
		Project master = open("master");
		master.setInitialized(true);
		Project child = create("child");
		NormalTask row = child.createScriptedTask();
		var reference = new DefaultSubProj(master, child.getUniqueId());
		Node referenceNode = NodeFactory.getInstance().createNode(reference);
		master.addToDefaultOutline(null, referenceNode);
		var masterTasks = List.copyOf(master.getTasks());

		for (int attempt = 0; attempt < 2; attempt++) {
			Step.SHARED_POOLS.fail(portfolio, true);
			assertThrows(IllegalStateException.class, () -> factory.attachLoadedSubproject(master, referenceNode, false, child, false, null));
			assertEquals(List.of(master), openProjects());
			assertNull(reference.getSubproject());
			assertEquals(0, referenceNode.getChildCount());
			assertEquals(masterTasks, List.copyOf(master.getTasks()));
			assertSame(child, row.getProject());
			assertSame(child.getTaskOutline().getRoot(), child.getTaskOutline().search(row).getParent());
			assertFalse(child.isOpenedAsSubproject());
			assertNull(child.getContainingSubprojectTask());
			assertTrue(child.getReferringSubprojectTasks().isEmpty());
		}
		Step.SHARED_POOLS.fail(portfolio, false);
		factory.attachLoadedSubproject(master, referenceNode, false, child, false, null);
		assertSame(child, reference.getSubproject());
		assertEquals(SubProj.LoadStatus.OPEN, reference.getLoadStatus());
		assertEquals(1, referenceNode.getChildCount());
		assertEquals(List.of(reference), List.copyOf(child.getReferringSubprojectTasks()));
	}

	private List<Project> openProjects() {
		List<Project> open = new ArrayList<>();
		portfolio.forProjects(open::add);
		return open;
	}

	private Project open(String name) {
		Project project = create(name);
		assertTrue(portfolio.addProject(project, false, false));
		events.clear();
		return project;
	}

	private static Project create(String name) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePoolFactory.getInstance().createResourcePool(name, undo), undo);
		project.setName(name);
		project.setUniqueId(UUID.randomUUID().getMostSignificantBits() >>> 1);
		return project;
	}

	private static List<Long> starts(Project project) {
		return project.getTaskList().stream().map(Task::getStart).toList();
	}

	/** The link of a saved document whose predecessor is in a document that was closed when it was read. */
	private static Dependency linkToClosed(Project owner, NormalTask real, NormalTask successor) {
		NormalTask placeholder = new NormalTask(owner);
		placeholder.setExternal(true);
		placeholder.setProjectId(real.getProject().getUniqueId());
		placeholder.setUniqueId(real.getUniqueId());
		owner.connectTask(placeholder);
		Dependency link = Dependency.getInstance(placeholder, successor);
		placeholder.getSuccessorList().add(link);
		successor.getPredecessorList().add(link);
		DependencyService.getInstance().updateSentinels(link);
		owner.addExternalTask(placeholder);
		return link;
	}

	private static final class AgreeingPresenter implements AlertPresenter {
		@Override public void warn(Object message, Object parent) { }
		@Override public void error(Object message, Object parent) { }
		@Override public int confirmYesNo(Object message) { return Alert.YES_OPTION; }
		@Override public int confirm(Object message) { return Alert.YES_OPTION; }
		@Override public boolean okCancel(Object message) { return true; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
