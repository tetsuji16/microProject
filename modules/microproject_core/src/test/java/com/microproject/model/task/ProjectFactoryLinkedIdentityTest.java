/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.OpenProjectFileIdentity;

class ProjectFactoryLinkedIdentityTest {
	private final ProjectFactory factory = ProjectFactory.getInstance();
	private Portfolio savedPortfolio;

	@BeforeEach
	void isolatePortfolio() {
		savedPortfolio = factory.getPortfolio();
		factory.portfolio = new Portfolio(factory);
	}

	@AfterEach
	void restorePortfolio() {
		factory.portfolio = savedPortfolio;
	}

	@Test
	void verifiedExternalReferenceDoesNotExposeOrRetargetAProjectWithTheSameNumericId(@TempDir Path directory)
			throws Exception {
		Path original = Files.writeString(directory.resolve("original.mpo"), "unmodified original bytes");
		Path copy = Files.writeString(directory.resolve("copy.mpo"), "unmodified copy bytes");
		Project liveCopy = project("Live copy");
		liveCopy.setUniqueId(42100L);
		liveCopy.setFileName(copy.toString());
		var copyIdentity = OpenProjectFileIdentity.capture(copy.toString());
		liveCopy.setOpenedFileIdentity(copyIdentity);
		var unsaved = liveCopy.createScriptedTask();
		unsaved.setName("unsaved copy task");
		liveCopy.setDirty(true);
		factory.addProject(liveCopy, false, false);
		Project master = project("Master");
		master.setFileName(directory.resolve("master.mpo").toString());
		Node referenceNode = externalReference(master, original, liveCopy.getUniqueId());
		var reference = (DefaultSubProj) referenceNode.getImpl();
		reference.setLoadStatus(SubProj.LoadStatus.OPEN); // stale state from an earlier session

		assertNull(reference.getSubproject(), "a persisted numeric slot is not an attached local child");
		assertEquals(SubProj.LoadStatus.NOT_LOADED, reference.getLoadStatus());
		assertNull(factory.openSubproject(master, referenceNode, false));
		assertEquals(SubProj.LoadStatus.UNAVAILABLE, reference.getLoadStatus());
		assertNull(reference.getSubproject(), "other code must not retrieve a different project through a rejected row");
		assertFalse(reference.isSubprojectOpen());
		assertEquals(0, referenceNode.getChildCount());
		assertSame(liveCopy, factory.findFromId(42100L));
		assertEquals(copy.toString(), liveCopy.getFileName());
		assertEquals(copyIdentity, liveCopy.getOpenedFileIdentity());
		assertFalse(liveCopy.isOpenedAsSubproject());
		assertTrue(liveCopy.needsSaving());
		assertEquals("unsaved copy task", unsaved.getName());
		assertEquals("unmodified original bytes", Files.readString(original));
		assertEquals("unmodified copy bytes", Files.readString(copy));
	}

	@Test
	void alreadyOpenVerifiedFileIsAttachedAndExposedAsTheActualReference(@TempDir Path directory)
			throws Exception {
		Path requested = Files.writeString(directory.resolve("intended.mpo"), "original bytes");
		Project child = project("Open intended child");
		child.setUniqueId(42101L);
		child.setFileName(requested.toString());
		child.setOpenedFileIdentity(OpenProjectFileIdentity.capture(requested.toString()));
		var task = child.createScriptedTask();
		task.setName("expected task");
		factory.addProject(child, false, false);
		Project master = project("Master");
		master.setFileName(directory.resolve("master.mpo").toString());
		Node referenceNode = externalReference(master, requested, child.getUniqueId());
		var reference = (DefaultSubProj) referenceNode.getImpl();

		assertSame(child, factory.openSubproject(master, referenceNode, false));
		assertEquals(SubProj.LoadStatus.OPEN, reference.getLoadStatus());
		assertSame(child, reference.getSubproject());
		assertTrue(reference.isSubprojectOpen());
		assertTrue(child.isOpenedAsSubproject());
		assertEquals(requested.toString(), child.getFileName());
		assertEquals("original bytes", Files.readString(requested));
		assertSame(task, ((Node) referenceNode.getChildAt(0)).getImpl());
	}

	@Test
	void passiveOutsideLinkDoesNotReadUntilAnExplicitRetryIsApproved(@TempDir Path directory) throws Exception {
		Path outside = Files.writeString(directory.resolve("outside.mpo"), "outside child");
		Path masterPath = Files.createDirectory(directory.resolve("master folder")).resolve("master.mpo");
		Project child = project("Outside child");
		child.setUniqueId(42102L);
		child.setFileName(outside.toString());
		child.setOpenedFileIdentity(OpenProjectFileIdentity.capture(outside.toString()));
		factory.addProject(child, false, false);
		Project master = project("Master");
		master.setFileName(masterPath.toString());
		Node node = externalReference(master, outside, child.getUniqueId());
		var reference = (DefaultSubProj) node.getImpl();
		var presenter = new LinkConsent();
		boolean wasClient = Environment.isClientSide(), wasBatch = Environment.isBatchMode();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(presenter);
		try {
			assertNull(factory.openSubproject(master, node, false));
			assertNull(factory.openSubproject(master, node, false));
			assertEquals(0, presenter.prompts);
			assertEquals(SubProj.LoadStatus.UNAVAILABLE, reference.getLoadStatus());
			assertNull(reference.getSubproject());
			assertFalse(child.isOpenedAsSubproject());

			assertNull(factory.openLinkedSubprojectFromUser(master, node, false));
			assertEquals(1, presenter.prompts);
			assertNull(reference.getSubproject(), "declining the persisted link leaves it unattached");
			presenter.choice = Alert.YES_OPTION;
			assertSame(child, factory.openLinkedSubprojectFromUser(master, node, false));
			assertEquals(2, presenter.prompts);
			assertSame(child, reference.getSubproject());
			assertEquals(SubProj.LoadStatus.OPEN, reference.getLoadStatus());
			assertEquals("outside child", Files.readString(outside));
		} finally {
			Alert.setPresenter(null);
			Environment.setClientSide(wasClient);
			Environment.setBatchMode(wasBatch);
		}
	}

	/** The master shows a child as soon as it is attached; a child that the portfolio did not own would lose its edits. */
	@Test
	void anAttachedChildIsRegisteredBesideAnOpenProjectOfItsNameThatStays() throws Exception {
		boolean wasClient = Environment.isClientSide(), wasBatch = Environment.isBatchMode();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		var attach = java.util.Arrays.stream(ProjectFactory.class.getDeclaredMethods())
			.filter(method -> method.getName().equals("attachLoadedSubproject")).findFirst().orElseThrow();
		attach.setAccessible(true);
		try {
			// "No" to the replacement, then "Yes" with "Cancel" at the save prompt.
			for (var answers : List.of(List.of(Alert.NO_OPTION), List.of(Alert.YES_OPTION, Alert.CANCEL_OPTION))) {
				factory.portfolio = new Portfolio(factory);
				Project master = project("Master");
				Project open = project("Child");
				Project child = project("Child");
				factory.addProject(master, false, false);
				factory.addProject(open, false, false);
				open.setGroupDirty(true);
				var reference = new DefaultSubProj(master, child.getUniqueId());
				Node node = NodeFactory.getInstance().createNode(reference);
				master.addToDefaultOutline(null, node);
				var presenter = new LinkConsent();
				presenter.confirmations.addAll(answers);
				Alert.setPresenter(presenter);

				attach.invoke(factory, master, node, false, child, false, null);

				assertEquals(List.of(), List.copyOf(presenter.confirmations), "every question was asked");
				assertSame(child, reference.getSubproject());
				assertSame(child, factory.findFromId(child.getUniqueId()), "the portfolio must own the attached child");
				assertSame(open, factory.findFromId(open.getUniqueId()));
				assertFalse(factory.hasPendingClose(open));
			}
		} finally {
			Alert.setPresenter(null);
			Environment.setClientSide(wasClient);
			Environment.setBatchMode(wasBatch);
		}
	}

	@Test
	void attachingANewlyLoadedChildNeverOffersToReplaceItsUnsavedMasterOrAncestor() throws Exception {
		boolean wasClient = Environment.isClientSide(), wasBatch = Environment.isBatchMode();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		try {
			Project master = project("Plan");
			Project parent = project("Intermediate");
			Project child = project("Plan");
			factory.addProject(master, false, false);
			attachNewlyLoaded(master, parent);
			var presenter = new LinkConsent();
			// A refusal makes the old erroneous prompt safe to observe without scheduling a close.
			presenter.confirmations.add(Alert.NO_OPTION);
			Alert.setPresenter(presenter);
			attachNewlyLoaded(parent, child);
			assertEquals(List.of(Alert.NO_OPTION), List.copyOf(presenter.confirmations),
				"the ancestor must not reach the same-name replacement question");
			assertSame(master, factory.findFromId(master.getUniqueId()));
			assertSame(parent, factory.findFromId(parent.getUniqueId()));
			assertSame(child, factory.findFromId(child.getUniqueId()));
			assertFalse(factory.hasPendingClose(master));
			assertFalse(factory.hasPendingClose(parent));
		} finally {
			Alert.setPresenter(null);
			Environment.setClientSide(wasClient);
			Environment.setBatchMode(wasBatch);
		}
	}

	@Test
	void attachingANewlyLoadedChildWithItsMastersNameKeepsTheMasterOpen() throws Exception {
		boolean wasClient = Environment.isClientSide(), wasBatch = Environment.isBatchMode();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		try {
			Project master = project("Plan");
			Project child = project("Plan");
			factory.addProject(master, false, false);
			var presenter = new LinkConsent();
			presenter.confirmations.add(Alert.NO_OPTION);
			Alert.setPresenter(presenter);
			attachNewlyLoaded(master,child);
			assertEquals(List.of(Alert.NO_OPTION), List.copyOf(presenter.confirmations),
				"the owner must not reach the same-name replacement question");
			assertSame(master, factory.findFromId(master.getUniqueId()));
			assertSame(child, factory.findFromId(child.getUniqueId()));
			assertFalse(factory.hasPendingClose(master));
		} finally {
			Alert.setPresenter(null);
			Environment.setClientSide(wasClient);
			Environment.setBatchMode(wasBatch);
		}
	}

	@Test
	void excludingTheMasterDoesNotSuppressTheQuestionForAnotherOpenDocumentOfThatName() throws Exception {
		boolean wasClient = Environment.isClientSide(), wasBatch = Environment.isBatchMode();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		try {
			Project master = project("Plan");
			Project other = project("Plan");
			Project child = project("Plan");
			factory.addProject(master, false, false);
			factory.addProject(other, false, false);
			var presenter = new LinkConsent();
			presenter.confirmations.add(Alert.YES_OPTION);
			Alert.setPresenter(presenter);
			var offered = new java.util.ArrayList<Project>();
			factory.getPortfolio().addReplacementGuard(new Portfolio.ReplacementGuard() {
				@Override public boolean mayReplace(Project project) {
					offered.add(project);
					return false;
				}
				@Override public ProjectFactory.CloseView closeView(Project project) { return null; }
			});
			attachNewlyLoaded(master, child);
			assertEquals(1, offered.size());
			assertSame(other, offered.getFirst(), "the unrelated document keeps the ordinary replacement rule");
			assertSame(master, factory.findFromId(master.getUniqueId()));
			assertSame(other, factory.findFromId(other.getUniqueId()));
			assertSame(child, factory.findFromId(child.getUniqueId()));
		} finally {
			Alert.setPresenter(null);
			Environment.setClientSide(wasClient);
			Environment.setBatchMode(wasBatch);
		}
	}

	/** A projected field is still persisted by the child, not just the master scheduling its task. */
	@Test
	void projectedTaskFieldEditMarksItsPersistedOwnerOnlyAfterCommandSucceeds() throws Exception {
		Project master = project("Master");
		Project child = project("Child");
		var task = child.createScriptedTask();
		task.setName("Before");
		factory.addProject(master, false, false);
		attachNewlyLoaded(master,child);
		var outline = master.getTaskOutline();
		var node = outline.search(task);
		assertSame(task,node.getImpl());
		assertSame(child,task.getOwningProject());
		assertSame(master,task.getProject());
		var name = com.microproject.configuration.Configuration.getFieldFromId("Field.name");
		master.getUndoController().discardAllEdits();
		markSaved(master,child);
		long masterBefore = master.getMutationState().revision();
		long childBefore = child.getMutationState().revision();
		name.setValue(node,outline,this,"Before",null);
		assertFalse(master.needsSaving());
		assertFalse(child.needsSaving());
		assertEquals(masterBefore,master.getMutationState().revision());
		assertEquals(childBefore,child.getMutationState().revision());

		child.setReadOnly(true);
		name.setValue(node,outline,this,"Blocked",null);
		assertEquals("Before",task.getName());
		assertFalse(child.needsSaving());
		assertEquals(childBefore,child.getMutationState().revision());
		child.setReadOnly(false);
		markSaved(master,child);
		masterBefore = master.getMutationState().revision();
		childBefore = child.getMutationState().revision();

		org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> master.runModelMutation(mark -> {
			mark.run();
			try {
				outline.setFieldValue(name,node,this,"Rolled back",null,com.microproject.node.model.NodeModel.NORMAL);
			} catch (com.microproject.field.FieldParseException failure) {
				throw new AssertionError(failure);
			}
			throw new IllegalStateException("outer edit rejected");
		}));
		assertEquals("Before",task.getName());
		assertFalse(master.needsSaving());
		assertFalse(child.needsSaving());
		assertEquals(masterBefore,master.getMutationState().revision());
		assertEquals(childBefore,child.getMutationState().revision());
		assertFalse(master.getUndoController().canUndo());

		outline.setFieldValue(name,node,this,"Renamed child",null,com.microproject.node.model.NodeModel.NORMAL);
		assertEquals("Renamed child",task.getName());
		assertTrue(master.needsSaving(), "existing display document semantics");
		assertTrue(child.needsSaving(), "the persisted owner must be saveable independently");
		assertEquals(masterBefore+1,master.getMutationState().revision());
		assertEquals(childBefore+1,child.getMutationState().revision());
		assertSameProjects(List.of(master,child),factory.collectProjectsForSave(master,new SaveOptions()));
		master.markSaved();
		child.markSaved();
		master.getUndoController().undo();
		assertEquals("Before",task.getName());
		assertTrue(child.needsSaving());
		assertEquals(childBefore+2,child.getMutationState().revision());
		master.getUndoController().redo();
		assertEquals("Renamed child",task.getName());
		assertEquals(childBefore+3,child.getMutationState().revision());
	}

	@Test
	void failedProjectedRowRestoreBlocksTheMasterAndExactPersistedOwner(@TempDir Path directory) throws Exception {
		Project master = project("Master");
		Project child = project("Child");
		Project unrelated = project("Unrelated");
		Path childFile = Files.writeString(directory.resolve("child.mpo"), "last good child bytes");
		child.setFileName(childFile.toString());
		var task = child.createScriptedTask();
		task.setName("Before");
		factory.addProject(master, false, false);
		factory.addProject(unrelated, false, false);
		attachNewlyLoaded(master, child);
		var outline = master.getTaskOutline();
		var node = outline.search(task);
		assertSame(child, task.getOwningProject());
		markSaved(master, child, unrelated);
		var field = com.microproject.configuration.Configuration.getFieldFromId("Field.name");
		var initial = new IllegalStateException("operation fails after the real projected edit");
		var restore = new IllegalStateException("incomplete restore");
		var failure = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
			() -> master.runRowCommand(List.of(task), mark -> {
				mark.run();
				outline.setFieldValue(field, node, this, "Changed", null, com.microproject.node.model.NodeModel.NORMAL);
				assertEquals("Changed", task.getName());
				master.beforeRestore(() -> { throw restore; });
				throw initial;
			}, Boolean.TRUE::equals, changed -> Boolean.TRUE));
		assertSame(initial, failure);
		assertTrue(List.of(failure.getSuppressed()).contains(restore));
		assertTrue(master.isContentUncertain());
		assertTrue(child.isContentUncertain(), "the actual persisted owner participated in the uncertain restore");
		assertTrue(child.isReadOnly());
		assertTrue(child.keepsLastGoodState(childFile.toString()));
		org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
			() -> child.requireLastGoodFileKept(childFile.toFile()));
		assertEquals("last good child bytes", Files.readString(childFile));
		assertFalse(unrelated.isContentUncertain());
		assertFalse(unrelated.isReadOnly());
	}

	@Test
	void multipleProjectedOwnersCommitOnceAndAnAlreadyParticipatingChildDoesNotAdvanceTwice() throws Exception {
		Project master = project("Master");
		Project first = project("First child");
		Project second = project("Second child");
		var a = first.createScriptedTask();
		var b = second.createScriptedTask();
		a.setName("Before A"); b.setName("Before B");
		factory.addProject(master, false, false);
		attachNewlyLoaded(master, first);
		attachNewlyLoaded(master, second);
		var outline = master.getTaskOutline();
		var aNode = outline.search(a); var bNode = outline.search(b);
		var field = com.microproject.configuration.Configuration.getFieldFromId("Field.name");
		assertSame(first, a.getOwningProject()); assertSame(second, b.getOwningProject());
		markSaved(master, first, second);
		long m = master.getMutationState().revision(), x = first.getMutationState().revision(), y = second.getMutationState().revision();
		master.runRowCommand(List.of(a,b), mark -> {
			mark.run();
			outline.setFieldValue(field, aNode, this, "First edit", null, com.microproject.node.model.NodeModel.NORMAL);
			outline.setFieldValue(field, aNode, this, "Second edit", null, com.microproject.node.model.NodeModel.NORMAL);
			outline.setFieldValue(field, bNode, this, "Other edit", null, com.microproject.node.model.NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, changed -> Boolean.TRUE);
		assertEquals(m+1, master.getMutationState().revision());
		assertEquals(x+1, first.getMutationState().revision());
		assertEquals(y+1, second.getMutationState().revision());
		assertTrue(first.needsSaving()); assertTrue(second.needsSaving());
		assertEquals("Second edit", a.getName()); assertEquals("Other edit", b.getName());
		markSaved(master, first, second);
		long firstRevision = first.getMutationState().revision();
		master.runRowCommand(List.of(a), mark -> {
			mark.run();
			first.runModelMutation(childMark -> {
				childMark.run();
				first.setName("Edited owner name");
				return true;
			});
			outline.setFieldValue(field, aNode, this, "Third edit", null, com.microproject.node.model.NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, changed -> Boolean.TRUE);
		assertEquals("Edited owner name", first.getName());
		assertEquals("Third edit", a.getName());
		assertTrue(first.needsSaving());
		assertEquals(firstRevision+1, first.getMutationState().revision(), "the same outer command already advanced this owner");
		assertEquals(y+1, second.getMutationState().revision());
		assertFalse(second.needsSaving());
	}

	@Test
	void caughtInnerRowFailureDoesNotPublishTheRestoredChild() throws Exception {
		Project master = project("Master");
		Project first = project("First child");
		Project second = project("Second child");
		var a = first.createScriptedTask(); var b = second.createScriptedTask();
		a.setName("Before A"); b.setName("Before B");
		factory.addProject(master, false, false);
		attachNewlyLoaded(master, first); attachNewlyLoaded(master, second);
		var outline = master.getTaskOutline();
		var aNode = outline.search(a); var bNode = outline.search(b);
		var field = com.microproject.configuration.Configuration.getFieldFromId("Field.name");
		markSaved(master, first, second);
		long m = master.getMutationState().revision(), x = first.getMutationState().revision(), y = second.getMutationState().revision();
		var rejected = new IllegalStateException("inner row rejected");
		master.runRowCommand(List.of(a), mark -> {
			mark.run();
			outline.setFieldValue(field, aNode, this, "Accepted A", null, com.microproject.node.model.NodeModel.NORMAL);
			var caught = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
				() -> master.runRowCommand(List.of(b), innerMark -> {
					innerMark.run();
					outline.setFieldValue(field, bNode, this, "Rejected B", null, com.microproject.node.model.NodeModel.NORMAL);
					throw rejected;
				}, Boolean.TRUE::equals, changed -> Boolean.TRUE));
			assertSame(rejected, caught);
			assertEquals("Before B", b.getName());
			return true;
		}, Boolean.TRUE::equals, changed -> Boolean.TRUE);
		assertEquals("Accepted A", a.getName());
		assertEquals("Before B", b.getName());
		assertEquals(m+1, master.getMutationState().revision());
		assertEquals(x+1, first.getMutationState().revision());
		assertEquals(y, second.getMutationState().revision());
		assertTrue(first.needsSaving());
		assertFalse(second.needsSaving());
		assertFalse(second.isContentUncertain());
	}

	private void attachNewlyLoaded(Project master, Project child) throws Exception {
		var reference = new DefaultSubProj(master, child.getUniqueId());
		Node node = NodeFactory.getInstance().createNode(reference);
		master.connectTask(reference);
		master.addToDefaultOutline(null,node);
		var attach = java.util.Arrays.stream(ProjectFactory.class.getDeclaredMethods())
			.filter(method -> method.getName().equals("attachLoadedSubproject")).findFirst().orElseThrow();
		attach.setAccessible(true);
		attach.invoke(factory, master, node, false, child, false, null);
		assertSame(child,reference.getSubproject());
		assertEquals(SubProj.LoadStatus.OPEN, reference.getLoadStatus());
	}

	/** Issue #3542: projects compare by name, but each linked file is a document of its own. */
	@Test
	void everyChildOfAMasterIsSavedAlsoWhenTheChildrenShareTheirName(@TempDir Path directory) throws Exception {
		Project master = project("Master");
		master.setFileName(directory.resolve("master.mpo").toString());
		Project first = openedChild(directory, "first", "Plan", 42201L);
		Project second = openedChild(directory, "second", "Plan", 42202L);
		factory.addProject(master, false, false);
		link(master, first);
		link(master, second);
		markSaved(master, first, second);

		second.setGroupDirty(true);
		assertSameProjects(List.of(second), factory.collectProjectsForSave(master, new SaveOptions()));
		first.setGroupDirty(true);
		assertSameProjects(List.of(first, second), factory.collectProjectsForSave(master, new SaveOptions()));
		assertSameProjects(List.of(master, first, second), factory.collectProjectsForSave(master, ordinarySave()));
	}

	@Test
	void aChildWithTheNameOfItsMasterIsSaved(@TempDir Path directory) throws Exception {
		Project master = project("Plan");
		master.setFileName(directory.resolve("master.mpo").toString());
		Project child = openedChild(directory, "child", "Plan", 42203L);
		factory.addProject(master, false, false);
		link(master, child);
		markSaved(master, child);

		child.setGroupDirty(true);
		assertSameProjects(List.of(child), factory.collectProjectsForSave(master, new SaveOptions()));
		master.setGroupDirty(true);
		assertSameProjects(List.of(master, child), factory.collectProjectsForSave(master, new SaveOptions()));
	}

	@Test
	void aChildLinkedTwiceIsSavedOnce(@TempDir Path directory) throws Exception {
		Project master = project("Master");
		master.setFileName(directory.resolve("master.mpo").toString());
		Project child = openedChild(directory, "child", "Plan", 42204L);
		factory.addProject(master, false, false);
		link(master, child);
		link(master, child);
		markSaved(master, child);

		child.setGroupDirty(true);
		assertSameProjects(List.of(child), factory.collectProjectsForSave(master, new SaveOptions()));
		// The same document can also stand below its master in the portfolio.
		factory.getPortfolio().addSubproject(child, master, master);
		assertSameProjects(List.of(child), factory.collectProjectsForSave(master, new SaveOptions()));
	}

	private Project openedChild(Path directory, String folder, String name, long id) throws Exception {
		Path file = Files.writeString(Files.createDirectory(directory.resolve(folder)).resolve("plan.mpo"), folder);
		Project child = project(name);
		child.setUniqueId(id);
		child.setFileName(file.toString());
		child.setOpenedFileIdentity(OpenProjectFileIdentity.capture(file.toString()));
		factory.addProject(child, false, false);
		return child;
	}

	private void link(Project master, Project child) {
		Node node = externalReference(master, Path.of(child.getFileName()), child.getUniqueId());
		assertSame(child, factory.openSubproject(master, node, false));
		assertSame(child, ((SubProj) node.getImpl()).getSubproject());
	}

	private static void markSaved(Project... projects) {
		for (Project project : projects) {
			project.markSaved();
			assertFalse(project.needsSaving());
		}
	}

	private static SaveOptions ordinarySave() {
		var options = new SaveOptions();
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		return options;
	}

	/** {@code assertEquals} would call two projects of one name equal. */
	private static void assertSameProjects(List<Project> expected, List<Project> actual) {
		assertEquals(expected.size(), actual.size(), actual::toString);
		for (int index = 0; index < expected.size(); index++)
			assertSame(expected.get(index), actual.get(index), "document " + index);
	}

	private static final class LinkConsent implements AlertPresenter {
		private int prompts;
		private int choice = Alert.NO_OPTION;
		private final java.util.ArrayDeque<Integer> confirmations = new java.util.ArrayDeque<>();
		@Override public int confirmYesNo(Object message) { prompts++; return choice; }
		@Override public int confirm(Object message) { return confirmations.isEmpty() ? choice : confirmations.removeFirst(); }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public void warn(Object message, Object parent) { }
		@Override public void error(Object message, Object parent) { }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}

	private static Project project(String name) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.setLocal(true);
		return project;
	}

	private static Node externalReference(Project master, Path child, long id) {
		var reference = new DefaultSubProj(master, id);
		reference.setName("External link");
		reference.setSubprojectFile(child.toString());
		master.connectTask(reference);
		Node node = NodeFactory.getInstance().createNode(reference);
		master.addToDefaultOutline(null, node);
		return node;
	}
}
