package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.session.SaveOptions;

class ProjectFactorySubprojectReplacementTest {
	@Test
	void openingRegisteredSubprojectPublishesAfterRevisionedAttachment() {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		factory.portfolio = new Portfolio(factory);
		Project[] fixtureProjects = new Project[2];
		try {
			Project master = fixtureProjects[0] = newProject("registered master");
			Project child = fixtureProjects[1] = newProject("registered child");
			NormalTask childTask = child.createScriptedTask();
			DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
			Node referenceNode = NodeFactory.getInstance().createNode(reference);
			master.addToDefaultOutline(null, referenceNode);
			factory.getPortfolio().addProject(master, false, false);
			factory.getPortfolio().addProject(child, false, false);
			master.setInitialized(true);
			long initialRevision = master.getMutationState().revision();
			AtomicInteger notifications = new AtomicInteger();
			AtomicLong callbackRevision = new AtomicLong(-1);
			AtomicBoolean callbackAttached = new AtomicBoolean();
			master.addObjectListener(event -> {
				notifications.incrementAndGet();
				callbackRevision.set(event.getPublicationRevision());
				callbackAttached.set(reference.isSubprojectOpen()
						&& referenceNode.getChildCount() == 1
						&& ((Node) referenceNode.getChildAt(0)).getImpl() == childTask
						&& master.getTaskOutline().search(childTask).getParent() == referenceNode);
			});
			assertSame(child, factory.openSubproject(master, referenceNode, false));
			assertEquals(1, notifications.get());
			assertEquals(initialRevision + 1, callbackRevision.get());
			assertTrue(callbackAttached.get(), "listener must observe the attached OPEN child");
			assertEquals(initialRevision + 1, master.getMutationState().revision());
		} finally {
			factory.portfolio = originalPortfolio;
			for (Project project : fixtureProjects)
				if (project != null) project.getResourcePool().removeProject(project);
		}
	}

	@Test
	void restoresSharedPoolResolutionWhenLinkedReplacementFailsAfterResolution() {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory poolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(poolFactory.getResourcePools());
		List<Project> projects = new ArrayList<>();
		factory.portfolio = new Portfolio(factory);
		try {
			Project master = newProject("master"); projects.add(master);
			Project previous = newProject("previous"); projects.add(previous);
			NormalTask oldTask = previous.createScriptedTask();
			Project replacement = newProject("replacement"); projects.add(replacement);
			NormalTask replacementTask = replacement.createScriptedTask(); replacementTask.setUniqueId(oldTask.getUniqueId());
			Project pool = Project.createProject(ResourcePool.createRourcePool("pool", new DataFactoryUndoController()), new DataFactoryUndoController());
			projects.add(pool); pool.setFileName("C:/plans/shared-pool.mpo");
			Resource poolResource = pool.getResourcePool().newResourceInstance(); poolResource.setName("Alex"); poolResource.setUniqueId(501L);
			Resource replacementResource = replacement.getResourcePool().newResourceInstance(); replacementResource.setName("Alex"); replacementResource.setUniqueId(501L);
			Assignment replacementAssignment = AssignmentService.getInstance().newAssignment(replacementTask, replacementResource, 1.0D, 0L, this, false);
			replacement.setSharedResourcePoolFile(pool.getFileName()); replacement.setSharedResourcePoolProjectId(pool.getUniqueId());
			Project linked = newProject("linked"); projects.add(linked);
			NormalTask external = new NormalTask(linked); external.setExternal(true);
			external.setProjectId(previous.getUniqueId()); external.setUniqueId(oldTask.getUniqueId());
			NormalTask successor = linked.createScriptedTask(); linked.connectTask(external);
			Dependency externalDependency = Dependency.getInstance(external, successor);
			external.getSuccessorList().add(externalDependency); successor.getPredecessorList().add(externalDependency);
			DependencyService.getInstance().updateSentinels(externalDependency);
			DefaultSubProj reference = new DefaultSubProj(master, previous.getUniqueId());
			Node referenceNode = NodeFactory.getInstance().createNode(reference); master.addToDefaultOutline(null, referenceNode);
			for (Project project : List.of(master, previous, pool, linked)) factory.getPortfolio().addProject(project, false, false);
			linked.addExternalTask(external);
			master.getSubprojectHandler().addSubproject(previous, referenceNode, true, false); master.setInitialized(true);
			long[] revisions = projects.stream().mapToLong(p -> p.getMutationState().revision()).toArray();
			long poolRevision = pool.getResourcePool().getCoordinationRevision();
			AtomicInteger notifications = new AtomicInteger();
			for (Project project : projects) project.addObjectListener(e -> notifications.incrementAndGet());
			factory.getPortfolio().addObjectListener(e -> notifications.incrementAndGet());
			RuntimeException expected = new RuntimeException("after shared pool resolution");
			factory.getPortfolio().setAfterSharedResourcePoolResolution(() -> { throw expected; });
			RuntimeException actual;
			try { actual = assertThrows(RuntimeException.class, () -> factory.replaceOpenSubproject(master, reference, replacement)); }
			finally { factory.getPortfolio().setAfterSharedResourcePoolResolution(null); }
			assertSame(expected, actual);
			assertSame(previous, reference.getSubproject()); assertEquals(SubProj.LoadStatus.OPEN, reference.getLoadStatus());
			assertSame(previous, factory.getPortfolio().findByUniqueId(previous.getUniqueId()));
			assertSame(referenceNode, previous.getTaskOutline().search(oldTask).getParent());
			assertSame(replacement.getTaskOutline().getRoot(), replacement.getTaskOutline().search(replacementTask).getParent());
			assertSame(replacementResource, replacement.getResourcePool().getResourceList().get(0));
			assertSame(replacementResource, replacementAssignment.getResource());
			assertSame(external, externalDependency.getPredecessor()); assertTrue(external.isExternal());
			assertFalse(replacement.getResourcePool().getProjects().contains(replacement));
			assertEquals(List.of(pool), pool.getResourcePool().getProjects());
			assertSame(replacement.getResourcePool(), ((ResourceImpl) replacementResource).getGlobalResource().getResourcePool());
			assertEquals(pool.getFileName(), replacement.getSharedResourcePoolFile());
			assertTrue(replacement.isSharedResourcePoolUnresolved());
			assertEquals(poolRevision, pool.getResourcePool().getCoordinationRevision());
			assertEquals(0, notifications.get());
			for (int i = 0; i < projects.size(); i++) assertEquals(revisions[i], projects.get(i).getMutationState().revision());
			for (Project project : projects) assertFalse(((DataFactoryUndoController) project.getUndoController()).canUndo());
		} finally {
			factory.getPortfolio().setAfterSharedResourcePoolResolution(null);
			factory.portfolio = originalPortfolio;
			for (Project project : projects) project.getResourcePool().removeProject(project);
			poolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}
	@Test
	void replacesLinkedChildProjectionAndPortfolioMembershipOnSuccess() {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory resourcePoolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(resourcePoolFactory.getResourcePools());
		List<Project> fixtureProjects = new ArrayList<>();
		factory.portfolio = new Portfolio(factory);
		try {
			Project master = newProject("master");
			fixtureProjects.add(master);
			Project previous = newProject("previous");
			fixtureProjects.add(previous);
			NormalTask oldTask = previous.createScriptedTask();
			oldTask.setName("old child task");
			Project replacement = newProject("replacement");
			fixtureProjects.add(replacement);
			NormalTask replacementTask = replacement.createScriptedTask();
			replacementTask.setName("replacement child task");
			replacementTask.setUniqueId(oldTask.getUniqueId());
			Project linked = newProject("linked");
			fixtureProjects.add(linked);
			NormalTask placeholder = new NormalTask(linked);
			placeholder.setExternal(true);
			placeholder.setProjectId(previous.getUniqueId());
			placeholder.setUniqueId(oldTask.getUniqueId());
			NormalTask successor = linked.createScriptedTask();
			linked.connectTask(placeholder);
			Dependency externalLink = Dependency.getInstance(placeholder, successor);
			placeholder.getSuccessorList().add(externalLink);
			successor.getPredecessorList().add(externalLink);
			DependencyService.getInstance().updateSentinels(externalLink);
			DefaultSubProj reference = new DefaultSubProj(master, previous.getUniqueId());
			reference.setLoadStatus(SubProj.LoadStatus.INVALID);
			Node referenceNode = NodeFactory.getInstance().createNode(reference);
			master.addToDefaultOutline(null, referenceNode);
			factory.getPortfolio().addProject(master, false, false);
			factory.getPortfolio().addProject(previous, false, false);
			factory.getPortfolio().addProject(linked, false, false);
			linked.addExternalTask(placeholder);
			master.getSubprojectHandler().addSubproject(previous, referenceNode, true, false);
			reference.setLoadStatus(SubProj.LoadStatus.INVALID);
			master.setInitialized(true);

			long masterRevision = master.getMutationState().revision();
			long previousRevision = previous.getMutationState().revision();
			long replacementRevision = replacement.getMutationState().revision();
			AtomicInteger masterNotifications = new AtomicInteger();
			AtomicInteger portfolioNotifications = new AtomicInteger();
			master.addObjectListener(event -> masterNotifications.incrementAndGet());
			factory.getPortfolio().addObjectListener(event -> portfolioNotifications.incrementAndGet());

			assertTrue(factory.replaceOpenSubproject(master, reference, replacement));

			assertSame(replacement, reference.getSubproject());
			assertEquals(SubProj.LoadStatus.OPEN, reference.getLoadStatus());
			assertEquals(1, referenceNode.getChildCount());
			assertSame(replacementTask, ((Node) referenceNode.getChildAt(0)).getImpl());
			assertSame(replacementTask, master.getTaskOutline().search(replacementTask).getImpl());
			assertSame(replacement, replacementTask.getOwningProject());
			assertSame(master, replacementTask.getProject());
			assertTrue(replacementTask.isInSubproject());
			assertTrue(master.getTasks().contains(replacementTask));
			assertFalse(master.getTasks().contains(oldTask));
			assertSame(previous.getTaskOutline().getRoot(), previous.getTaskOutline().search(oldTask).getParent());
			assertSame(replacement, factory.getPortfolio().findByUniqueId(previous.getUniqueId()));
			assertFalse(previous.getResourcePool().getProjects().contains(previous));
			assertTrue(replacement.getResourcePool().getProjects().contains(replacement));
			assertSame(replacementTask, externalLink.getPredecessor());
			assertFalse(placeholder.isExternal());
			assertEquals(0, linked.retainedExternalTaskResolutionCount(), "committed replacement must discard inverse snapshots");
			assertTrue(masterNotifications.get() > 0);
			assertTrue(portfolioNotifications.get() > 0);
			assertTrue(master.getMutationState().revision() > masterRevision);
			assertTrue(previous.getMutationState().revision() > previousRevision);
			assertTrue(replacement.getMutationState().revision() > replacementRevision);
		} finally {
			factory.portfolio = originalPortfolio;
			for (Project project : fixtureProjects)
				project.getResourcePool().removeProject(project);
			resourcePoolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}

	@Test
	void ordinaryExternalTaskResolutionDoesNotRetainRollbackSnapshots() {
		Project owner = newProject("ordinary-external-owner");
		Project target = newProject("ordinary-external-target");
		NormalTask placeholder = new NormalTask(owner);
		placeholder.setExternal(true);
		NormalTask realTask = target.createScriptedTask();
		placeholder.setProjectId(target.getUniqueId());
		placeholder.setUniqueId(realTask.getUniqueId());
		NormalTask successor = owner.createScriptedTask();
		owner.connectTask(placeholder);
		Dependency dependency = Dependency.getInstance(placeholder, successor);
		placeholder.getSuccessorList().add(dependency);
		successor.getPredecessorList().add(dependency);
		DependencyService.getInstance().updateSentinels(dependency);
		owner.initialize(false, false);
		target.initialize(false, false);
		owner.addExternalTask(placeholder);

		owner.handleExternalTasks(target, true, false);

		assertSame(realTask, dependency.getPredecessor());
		assertFalse(placeholder.isExternal());
		assertFalse(owner.getTaskList().contains(placeholder));
		assertEquals(0, owner.retainedExternalTaskResolutionCount());
	}

	/** #4305: actually attach the target document, not just rewrite endpoint references. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({
		"true,VALID", "false,VALID", "true,CYCLE", "false,CYCLE", "true,DUPLICATE", "false,DUPLICATE"
	})
	void externalLinkAdmissionValidatesOtherEdgesButNotItself(boolean externalPredecessor, String scenario) {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory poolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(poolFactory.getResourcePools());
		factory.portfolio = new Portfolio(factory);
		Project owner = newProject("external-link-owner");
		Project target = newProject("external-link-target");
		try {
			owner.setFileName("C:/plans/link-owner.mpo");
			target.setFileName("C:/plans/link-target.mpo");
			NormalTask local = owner.createScriptedTask();
			local.setName("local");
			NormalTask real = target.createScriptedTask();
			real.setName("real");
			NormalTask placeholder = new NormalTask(owner);
			placeholder.setExternal(true);
			placeholder.setProjectId(target.getUniqueId());
			placeholder.setUniqueId(real.getUniqueId());
			placeholder.setExternalProjectFile(target.getFileName());
			owner.connectTask(placeholder);
			owner.addToDefaultOutline(null, NodeFactory.getInstance().createNode(placeholder));
			Task predecessor = externalPredecessor ? real : local;
			Task successor = externalPredecessor ? local : real;
			long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
			predecessor.setDuration(3L * day);
			successor.setDuration(day);
			Dependency edge = externalPredecessor ? Dependency.getInstance(placeholder, local)
				: Dependency.getInstance(local, placeholder);
			addExternalFixtureEdge(edge);
			Dependency other = null;
			if (scenario.equals("CYCLE")) {
				other = Dependency.getInstance(successor, predecessor);
				addExternalFixtureEdge(other);
			} else if (scenario.equals("DUPLICATE")) {
				other = Dependency.getInstance(predecessor, successor);
				addExternalFixtureEdge(other);
				if (!externalPredecessor) {
					assertSame(edge, predecessor.getSuccessorList().getFirst(), "self is first; true duplicate follows it");
					assertSame(other, predecessor.getSuccessorList().getLast());
				}
			}
			owner.initialize(false, false);
			target.initialize(false, false);
			owner.addExternalTask(placeholder);
			DependencyService.getInstance().updateSentinels(edge);
			if (other != null) DependencyService.getInstance().updateSentinels(other);
			assertTrue(factory.addProject(owner, false, false));
			owner.recalculate();
			target.recalculate();
			long oldStart = successor.getStart();
			long oldPredecessorEnd = predecessor.getEnd();
			if (scenario.equals("VALID"))
				assertTrue(oldStart < oldPredecessorEnd, "fixture: unresolved successor starts before real predecessor finishes");
			assertFalse(edge.isDisabled(), "fixture: saved placeholder edge starts enabled");
			assertTrue(factory.addProject(target, false, false));
			assertSame(real, externalPredecessor ? edge.getPredecessor() : edge.getSuccessor());
			assertFalse(placeholder.isExternal());
			assertEquals(0, owner.retainedExternalTaskResolutionCount());
			if (scenario.equals("VALID")) {
				assertFalse(edge.isDisabled(), "an ordinary external link is not a duplicate of itself");
				owner.recalculate();
				target.recalculate();
				owner.recalculate();
				assertTrue(successor.getStart() >= predecessor.getEnd(), "active finish-start dependency constrains dates");
				assertTrue(successor.getStart() > oldStart, "true opened predecessor changes the successor's schedule");
			} else {
				assertTrue(edge.isDisabled(), "a genuine " + scenario + " must be disabled");
				assertFalse(other.isDisabled(), "the previously real edge remains enabled");
			}
		} finally {
			factory.portfolio = originalPortfolio;
			owner.getResourcePool().removeProject(owner);
			target.getResourcePool().removeProject(target);
			poolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}

	private static void addExternalFixtureEdge(Dependency dependency) {
		Task predecessor = (Task) dependency.getPredecessor();
		Task successor = (Task) dependency.getSuccessor();
		predecessor.getSuccessorList().add(dependency);
		successor.getPredecessorList().add(dependency);
	}

	@Test
	void restoresProjectionWhenFailureOccursBeforePortfolioReplacement() {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory resourcePoolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(resourcePoolFactory.getResourcePools());
		List<Project> fixtureProjects = new ArrayList<>();
		factory.portfolio = new Portfolio(factory);
		try {
			assertRestorationAfterProjectionFailure(factory, fixtureProjects, false);
		} finally {
			factory.setAfterSubprojectProjection(null);
			factory.getPortfolio().setAfterProjectMembershipReplacement(null);
			factory.portfolio = originalPortfolio;
			for (Project project : fixtureProjects)
				project.getResourcePool().removeProject(project);
			resourcePoolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}

	@Test
	void restoresPortfolioAndProjectionWhenFailureOccursAfterPortfolioMembershipChanges() {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory resourcePoolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(resourcePoolFactory.getResourcePools());
		List<Project> fixtureProjects = new ArrayList<>();
		factory.portfolio = new Portfolio(factory);
		try {
			assertRestorationAfterProjectionFailure(factory, fixtureProjects, true);
		} finally {
			factory.setAfterSubprojectProjection(null);
			factory.getPortfolio().setAfterProjectMembershipReplacement(null);
			factory.portfolio = originalPortfolio;
			for (Project project : fixtureProjects)
				project.getResourcePool().removeProject(project);
			resourcePoolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}

	@Test
	void restoresExternalLinksWhenReplacementFailsAfterRebindingBeforeSharedPoolResolution() {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory resourcePoolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(resourcePoolFactory.getResourcePools());
		List<Project> fixtureProjects = new ArrayList<>();
		factory.portfolio = new Portfolio(factory);
		try {
			Project master = newProject("master"); fixtureProjects.add(master);
			Project previous = newProject("previous"); fixtureProjects.add(previous);
			NormalTask oldTask = previous.createScriptedTask();
			Project replacement = newProject("replacement"); fixtureProjects.add(replacement);
			NormalTask replacementTask = replacement.createScriptedTask();
			replacementTask.setUniqueId(oldTask.getUniqueId());
			Project linked = newProject("linked"); fixtureProjects.add(linked);
			NormalTask placeholder = new NormalTask(linked);
			placeholder.setExternal(true);
			placeholder.setProjectId(previous.getUniqueId());
			placeholder.setUniqueId(oldTask.getUniqueId());
			NormalTask successor = linked.createScriptedTask();
			linked.connectTask(placeholder);
			Dependency dependency = Dependency.getInstance(placeholder, successor);
			placeholder.getSuccessorList().add(dependency);
			successor.getPredecessorList().add(dependency);
			DependencyService.getInstance().updateSentinels(dependency);
			DefaultSubProj reference = new DefaultSubProj(master, previous.getUniqueId());
			Node referenceNode = NodeFactory.getInstance().createNode(reference);
			master.addToDefaultOutline(null, referenceNode);
			for (Project project : List.of(master, previous, linked)) factory.getPortfolio().addProject(project, false, false);
			linked.addExternalTask(placeholder);
			master.getSubprojectHandler().addSubproject(previous, referenceNode, true, false);
			master.setInitialized(true);

			List<Dependency> placeholderSuccessors = new ArrayList<>();
			for (Object item : placeholder.getSuccessorList()) placeholderSuccessors.add((Dependency) item);
			List<Dependency> successorPredecessors = new ArrayList<>();
			for (Object item : successor.getPredecessorList()) successorPredecessors.add((Dependency) item);
			long[] revisions = fixtureProjects.stream().mapToLong(project -> project.getMutationState().revision()).toArray();
			AtomicInteger notifications = new AtomicInteger();
			for (Project project : fixtureProjects) project.addObjectListener(event -> notifications.incrementAndGet());
			factory.getPortfolio().addObjectListener(event -> notifications.incrementAndGet());
			DataFactoryUndoController undo = (DataFactoryUndoController) master.getUndoController();
			RuntimeException expected = new RuntimeException("injected after external task rebinding");
			factory.getPortfolio().setAfterExternalTaskRebinding(() -> { throw expected; });
			RuntimeException actual;
			try {
				actual = assertThrows(RuntimeException.class, () -> factory.replaceOpenSubproject(master, reference, replacement));
			} finally {
				factory.getPortfolio().setAfterExternalTaskRebinding(null);
			}

			assertSame(expected, actual);
			assertEquals(0, linked.retainedExternalTaskResolutionCount(), "rolled-back snapshots must be discarded");
			assertSame(placeholder, dependency.getPredecessor());
			assertSame(successor, dependency.getSuccessor());
			assertEquals(placeholderSuccessors, list(placeholder.getSuccessorList()));
			assertEquals(successorPredecessors, list(successor.getPredecessorList()));
			assertTrue(placeholder.isExternal());
			assertTrue(linked.getTaskList().contains(placeholder));
			assertSame(previous, reference.getSubproject());
			assertSame(previous, factory.getPortfolio().findByUniqueId(previous.getUniqueId()));
			assertSame(referenceNode, master.getTaskOutline().search(oldTask).getParent());
			assertSame(replacement.getTaskOutline().getRoot(), replacement.getTaskOutline().search(replacementTask).getParent());
			assertTrue(previous.getResourcePool().getProjects().contains(previous));
			assertFalse(replacement.getResourcePool().getProjects().contains(replacement));
			assertFalse(undo.canUndo());
			for (Project project : fixtureProjects) assertFalse(((DataFactoryUndoController) project.getUndoController()).canUndo());
			assertEquals(0, notifications.get());
			for (int i = 0; i < fixtureProjects.size(); i++) assertEquals(revisions[i], fixtureProjects.get(i).getMutationState().revision());
		} finally {
			factory.getPortfolio().setAfterExternalTaskRebinding(null);
			factory.portfolio = originalPortfolio;
			for (Project project : fixtureProjects) project.getResourcePool().removeProject(project);
			resourcePoolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}

	private static List<Dependency> list(Iterable<?> dependencies) {
		List<Dependency> result = new ArrayList<>();
		for (Object dependency : dependencies) result.add((Dependency) dependency);
		return result;
	}

	/** Issue #3578: projects compare by name, but each linked file is a document of its own. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void replacingOneOfTwoChildrenWithOneNameLeavesTheOtherOpen(boolean fail) {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory resourcePoolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(resourcePoolFactory.getResourcePools());
		List<Project> fixtureProjects = new ArrayList<>();
		factory.portfolio = new Portfolio(factory);
		try {
			Project master = newProject("Master");
			Project first = newProject("Plan");
			Project second = newProject("Plan");
			Project replacement = newProject("Plan");
			fixtureProjects.addAll(List.of(master, first, second, replacement));
			factory.getPortfolio().addProject(master, false, false);
			List<DefaultSubProj> references = new ArrayList<>();
			for (Project child : List.of(first, second)) {
				child.createScriptedTask();
				DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
				Node referenceNode = NodeFactory.getInstance().createNode(reference);
				master.addToDefaultOutline(null, referenceNode);
				factory.getPortfolio().addProject(child, false, false);
				master.getSubprojectHandler().addSubproject(child, referenceNode, true, false);
				references.add(reference);
			}
			// A real model change in the other document must survive both paths.
			assertEquals(first, second, "the two projects intentionally compare equal by name");
			assertNotSame(first, second);
			List<Project> before = new ArrayList<>();
			factory.getPortfolio().forProjects(before::add);
			assertEquals(3, before.size());
			for (Project expected : List.of(master, first, second))
				assertEquals(1, before.stream().filter(project -> project == expected).count());
			NormalTask firstTask = (NormalTask) ((Node) master.getTaskOutline().search(references.get(0)).getChildAt(0)).getImpl();
			firstTask.setName("unsaved first child edit");
			first.setGroupDirty(true);
			RuntimeException injected = new RuntimeException("injected");
			if (fail) {
				factory.getPortfolio().setAfterProjectMembershipReplacement(() -> { throw injected; });
				try {
					assertSame(injected, assertThrows(RuntimeException.class,
						() -> factory.replaceOpenSubproject(master, references.get(1), replacement)));
				} finally {
					factory.getPortfolio().setAfterProjectMembershipReplacement(null);
				}
			} else {
				assertTrue(factory.replaceOpenSubproject(master, references.get(1), replacement));
			}

			Project expectedSecond = fail ? second : replacement;
			List<Project> open = new ArrayList<>();
			factory.getPortfolio().forProjects(open::add);
			assertEquals(3, open.size());
			for (Project expected : List.of(master, first, expectedSecond))
				assertEquals(1, open.stream().filter(project -> project == expected).count(),
					"one open document for each child");
			assertSame(first, references.get(0).getSubproject());
			assertSame(expectedSecond, references.get(1).getSubproject());
			assertTrue(first.needsSaving());
			assertEquals("unsaved first child edit", firstTask.getName());
			assertSame(firstTask, ((Node) master.getTaskOutline().search(references.get(0)).getChildAt(0)).getImpl());
			assertEquals(0, open.stream().filter(project -> project == (fail ? replacement : second)).count());
			assertEquals(1, factory.collectProjectsForSave(master, new SaveOptions()).stream()
				.filter(project -> project == first).count(), "the other child is still part of the master save");
			assertTrue(first.getResourcePool().getProjects().stream().anyMatch(project -> project == first));
		} finally {
			factory.portfolio = originalPortfolio;
			for (Project project : fixtureProjects)
				project.getResourcePool().removeProject(project);
			resourcePoolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}

	private static void assertRestorationAfterProjectionFailure(ProjectFactory factory, List<Project> fixtureProjects, boolean failAfterPortfolioMembership) {
		RuntimeException expected = new RuntimeException(failAfterPortfolioMembership
				? "injected after portfolio membership" : "injected after projection");
		Project master = newProject("master");
		fixtureProjects.add(master);
		Project previous = newProject("previous");
		fixtureProjects.add(previous);
		NormalTask oldTask = previous.createScriptedTask();
		oldTask.setName("old child task");
		Project replacement = newProject("replacement");
		fixtureProjects.add(replacement);
		NormalTask replacementTask = replacement.createScriptedTask();
		DefaultSubProj reference = new DefaultSubProj(master, previous.getUniqueId());
		Node referenceNode = NodeFactory.getInstance().createNode(reference);
		master.addToDefaultOutline(null, referenceNode);
		factory.getPortfolio().addProject(master, false, false);
		factory.getPortfolio().addProject(previous, false, false);
		master.getSubprojectHandler().addSubproject(previous, referenceNode, true, false);
		Object oldTaskParent = master.getTaskOutline().search(oldTask).getParent();
		assertSame(referenceNode, oldTaskParent);

		long masterRevision = master.getMutationState().revision();
		long childRevision = previous.getMutationState().revision();
		long replacementRevision = replacement.getMutationState().revision();
		AtomicInteger notifications = new AtomicInteger();
		master.addObjectListener(event -> notifications.incrementAndGet());
		previous.addObjectListener(event -> notifications.incrementAndGet());
		replacement.addObjectListener(event -> notifications.incrementAndGet());
		factory.getPortfolio().addObjectListener(event -> notifications.incrementAndGet());
		DataFactoryUndoController undo = (DataFactoryUndoController) master.getUndoController();

		if (failAfterPortfolioMembership)
			factory.getPortfolio().setAfterProjectMembershipReplacement(() -> { throw expected; });
		else
			factory.setAfterSubprojectProjection(() -> { throw expected; });
		RuntimeException actual;
		try {
			actual = assertThrows(RuntimeException.class,
				() -> factory.replaceOpenSubproject(master, reference, replacement));
		} finally {
			factory.setAfterSubprojectProjection(null);
			factory.getPortfolio().setAfterProjectMembershipReplacement(null);
		}

		assertSame(expected, actual);
		assertSame(oldTaskParent, master.getTaskOutline().search(oldTask).getParent());
		assertEquals(1, referenceNode.getChildCount());
		assertSame(oldTask, ((Node) referenceNode.getChildAt(0)).getImpl());
		assertSame(previous, oldTask.getOwningProject());
		assertSame(master, oldTask.getProject());
		assertTrue(oldTask.isInSubproject());
		assertEquals("previous", oldTask.getSourceProject());
		assertTrue(master.getTasks().contains(oldTask));
		assertFalse(master.getTasks().contains(replacementTask));
		assertSame(replacement.getTaskOutline().getRoot(), replacement.getTaskOutline().search(replacementTask).getParent());
		assertSame(replacement, replacementTask.getOwningProject());
		assertFalse(replacementTask.isInSubproject());
		assertSame(previous, reference.getSubproject());
		assertSame(previous, factory.getPortfolio().findByUniqueId(previous.getUniqueId()));
		assertSame(previous, factory.getPortfolio().getNodeModel().search(previous, Portfolio.comparator).getImpl());
		assertNull(factory.getPortfolio().getNodeModel().search(replacement, Portfolio.comparator));
		assertTrue(previous.getResourcePool().getProjects().contains(previous));
		assertFalse(replacement.getResourcePool().getProjects().contains(replacement));
		assertTrue(ResourcePoolFactory.getInstance().getResourcePools().contains(previous.getResourcePool()));
		assertFalse(ResourcePoolFactory.getInstance().getResourcePools().contains(replacement.getResourcePool()));
		assertEquals(SubProj.LoadStatus.OPEN, reference.getLoadStatus());
		assertFalse(undo.canUndo());
		assertFalse(((DataFactoryUndoController) previous.getUndoController()).canUndo());
		assertFalse(((DataFactoryUndoController) replacement.getUndoController()).canUndo());
		assertEquals(0, notifications.get());
		assertEquals(masterRevision, master.getMutationState().revision());
		assertEquals(childRevision, previous.getMutationState().revision());
		assertEquals(replacementRevision, replacement.getMutationState().revision());
	}

	private static Project newProject(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.setName(name);
		return project;
	}

	@Test
	void recoverySaveRefusesLinkedBranchesBeforeCreatingAnExportJob(@TempDir java.nio.file.Path tempDirectory) {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory poolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(poolFactory.getResourcePools());
		factory.portfolio = new Portfolio(factory);
		try {
			Project master = newProject("recovery master");
			Project child = newProject("recovery child");
			child.createScriptedTask();
			DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
			Node referenceNode = NodeFactory.getInstance().createNode(reference);
			master.addToDefaultOutline(null, referenceNode);
			factory.getPortfolio().addProject(master, false, false);
			factory.getPortfolio().addProject(child, false, false);
			master.getSubprojectHandler().addSubproject(child, referenceNode, true, false);

			SaveOptions options = new SaveOptions();
			options.setSaveAs(true);
			options.setRecoverySnapshot(true);
			options.setImporter(com.microproject.session.LocalSession.MPO_PROJECT_IMPORTER);
			options.setFileName(tempDirectory.resolve("recovery-master.mpo").toString());

			IllegalStateException failure = assertThrows(IllegalStateException.class,
				() -> factory.getSaveProjectJob(master, options));
			assertEquals("Recovery snapshot skipped: linked project branches are not supported yet",
				failure.getMessage());
			assertNull(master.getFileName(), "recovery rejection must not change source file associations");
			assertNull(child.getFileName(), "recovery rejection must not change linked source associations");
			assertFalse(java.nio.file.Files.exists(java.nio.file.Path.of(options.getFileName())),
				"rejected recovery must not create an export target");
		} finally {
			factory.portfolio = originalPortfolio;
			poolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}

	@Test
	void recoveryRejectsUnresolvedLinksAndSharedPoolsWithoutTouchingFiles(@TempDir java.nio.file.Path directory) throws Exception {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory poolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(poolFactory.getResourcePools());
		factory.portfolio = new Portfolio(factory);
		try {
			java.nio.file.Path original = directory.resolve("original.mpo");
			java.nio.file.Path linked = directory.resolve("linked.mpo");
			java.nio.file.Files.writeString(original, "original bytes");
			java.nio.file.Files.writeString(linked, "linked bytes");
			for (int referenceType = 0; referenceType < 3; referenceType++) {
				Project project = newProject("recovery");
				project.setFileName(original.toString());
				if (referenceType == 1) project.setSharedResourcePoolFile(linked.toString());
				else if (referenceType == 2) project.createScriptedTask().setExternalProjectFile(linked.toString());
				else {
					DefaultSubProj reference = new DefaultSubProj(project, 123L);
					reference.setSubprojectFile(linked.toString());
					project.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));
				}
				factory.getPortfolio().addProject(project, false, false);
				SaveOptions options = new SaveOptions();
				options.setSaveAs(true);
				options.setRecoverySnapshot(true);
				options.setImporter(com.microproject.session.LocalSession.MPO_PROJECT_IMPORTER);
				options.setFileName(directory.resolve("recovery.mpo").toString());
				java.util.concurrent.atomic.AtomicBoolean completed = new java.util.concurrent.atomic.AtomicBoolean();
				options.setPostSaving(ignored -> completed.set(true));
				assertThrows(IllegalStateException.class, () -> factory.getSaveProjectJob(project, options));
				assertFalse(completed.get());
				assertFalse(java.nio.file.Files.exists(java.nio.file.Path.of(options.getFileName())));
				assertEquals("original bytes", java.nio.file.Files.readString(original));
				assertEquals("linked bytes", java.nio.file.Files.readString(linked));
			}
		} finally {
			factory.portfolio = originalPortfolio;
			poolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}

	@Test
	void duplicatePortfolioNodesForOneChildDoNotLeakTheMutationCoordinator() throws Exception {
		ProjectFactory factory = ProjectFactory.getInstance();
		Portfolio originalPortfolio = factory.portfolio;
		ResourcePoolFactory poolFactory = ResourcePoolFactory.getInstance();
		List<ResourcePool> originalPools = new ArrayList<>(poolFactory.getResourcePools());
		factory.portfolio = new Portfolio(factory);
		try {
			Project master = newProject("master");
			Project previous = newProject("previous");
			previous.createScriptedTask();
			Project replacement = newProject("replacement");
			replacement.createScriptedTask();
			DefaultSubProj reference = new DefaultSubProj(master, previous.getUniqueId());
			Node referenceNode = NodeFactory.getInstance().createNode(reference);
			master.addToDefaultOutline(null, referenceNode);
			factory.getPortfolio().addProject(master, false, false);
			// Unverified adds do not de-duplicate; the same child is reachable twice.
			factory.getPortfolio().addProject(previous, false, false);
			factory.getPortfolio().addProject(previous, false, false);
			master.getSubprojectHandler().addSubproject(previous, referenceNode, true, false);

			assertTrue(factory.replaceOpenSubproject(master, reference, replacement));

			assertSame(replacement, reference.getSubproject());
			assertFalse(master.getMutationState().isHeldByCurrentThread(),
				"a duplicate portfolio node must not leave a mutation scope open");
			java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
			try {
				assertTrue(worker.submit(() -> com.microproject.transaction.ProjectMutationState.coordinated(() -> Boolean.TRUE))
					.get(2, java.util.concurrent.TimeUnit.SECONDS), "another thread must acquire the coordinator after replacement");
			} finally {
				worker.shutdownNow();
			}
		} finally {
			factory.portfolio = originalPortfolio;
			poolFactory.getResourcePools().removeIf(pool -> !originalPools.contains(pool));
		}
	}
}
