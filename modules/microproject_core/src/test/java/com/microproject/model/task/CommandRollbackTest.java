/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import javax.swing.undo.AbstractUndoableEdit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.configuration.Configuration;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.criticalpath.SchedulingAlgorithm;
import com.microproject.transaction.ModelMemento;
import com.microproject.undo.DataFactoryUndoController;

/** #410: an edit that fails after its first write leaves the document, its history and its views as they were. */
class CommandRollbackTest {
	private static final long DAY = 8L * 60L * 60L * 1000L;

	private static final List<String> ROW_FIELDS = List.of("name", "duration", "percent complete");

	private Project project;
	private DefaultNodeModel model;
	private NormalTask first;
	private NormalTask second;
	private NormalTask third;
	private Dependency link;
	private Resource resource;
	private Assignment assignment;
	private List<Node> copied;
	private int announced;

	@FunctionalInterface
	private interface Write { void run(CommandRollbackTest test) throws Exception; }

	private record Edit(String name, Write write) {
		@Override public String toString() { return name; }
	}

	@BeforeEach
	void createProject() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		project = Project.createProject(ResourcePool.createRourcePool("rollback", undo), undo);
		project.initialize(false, false);
		model = (DefaultNodeModel) project.getTaskModel();
		first = task("First");
		second = task("Second");
		third = task("Third");
		link = DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, this);
		resource = project.getResourcePool().newResourceInstance();
		assignment = AssignmentService.getInstance().newAssignment(first, resource, 1.0D, 0L, this);
		project.recalculate();
		first.setPercentComplete(0.25D);
		copied = model.copy(List.of(node(third)), NodeModel.NORMAL);
		project.setAllDirty();
		project.markSaved();
		project.getUndoController().clear();
		project.addObjectListener(event -> announced++);
		project.addScheduleListener(event -> announced++);
	}

	private NormalTask task(String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(DAY);
		return task;
	}

	private Node node(NormalTask task) { return model.search(task); }

	private void field(NormalTask task, String field, Object value) throws Exception {
		model.setFieldValue(Configuration.getFieldFromId(field), node(task), this, value, null, NodeModel.NORMAL);
	}

	static Stream<Edit> edits() {
		return Stream.of(
			new Edit("name", t -> t.field(t.first, "Field.name", "Renamed")),
			new Edit("duration", t -> t.field(t.first, "Field.duration", 3L * DAY)),
			new Edit("percent complete", t -> t.field(t.second, "Field.percentComplete", 0.5D)),
			new Edit("new link", t -> DependencyService.getInstance().newDependency(t.second, t.third, DependencyType.FS, 0L, t)),
			new Edit("link fields", t -> DependencyService.getInstance().setFields(t.link, DAY, DependencyType.SS, t)),
			new Edit("removed link", t -> DependencyService.getInstance().remove(t.link, t, true)),
			new Edit("new assignment", t -> AssignmentService.getInstance().newAssignment(t.second, t.resource, 1.0D, 0L, t)),
			new Edit("removed assignment", t -> AssignmentService.getInstance().remove(t.assignment, t, true)),
			new Edit("new row", t -> t.project.createLocalTaskNode(null)),
			new Edit("indent", t -> t.model.indent(List.of(t.node(t.second)), 1, NodeModel.NORMAL)),
			new Edit("relocate", t -> t.model.relocate(List.of(t.node(t.third)), (Node) t.model.getRoot(), 0, NodeModel.NORMAL)),
			new Edit("permanent sort", t -> t.model.sortOutlineBy(
				Comparator.comparing((Object row) -> String.valueOf(((Node) row).getImpl())).reversed(), NodeModel.NORMAL)),
			new Edit("cut", t -> t.model.cut(List.of(t.node(t.third)), NodeModel.NORMAL)),
			new Edit("paste", t -> t.model.paste((Node) t.model.getRoot(), t.copied, 0, NodeModel.NORMAL)),
			new Edit("delete", t -> t.model.remove(t.node(t.second), NodeModel.NORMAL)));
	}

	/** A new empty row is not calculated until it has a value. */
	static Stream<Edit> calculatedEdits() {
		return edits().filter(edit -> !edit.name().equals("new row"));
	}

	@ParameterizedTest
	@MethodSource("calculatedEdits")
	void anEditWhoseCalculationFailsChangesNothing(Edit edit) throws Exception {
		failCalculation();
		Before before = before();
		announced = 0;
		assertThrows(IllegalStateException.class, () -> edit.write().run(this));
		if (ROW_FIELDS.contains(edit.name())) assertSameState(before); // its schedules come back as equal copies
		else assertUnchanged(before);
	}

	@ParameterizedTest
	@MethodSource("rowEdits")
	void aRowCommandThatFailsAfterItsCalculationTakesDatesAndSlackBack(Edit edit) throws Exception {
		List<String> slack = slack();
		Before before = before();
		announced = 0;
		assertThrows(IllegalStateException.class, () -> project.runRowCommand(List.of(first, second), markApplied -> {
			markApplied.run();
			edit.write().run(this);
			throw new IllegalStateException("the next step of the command was refused");
		}, Boolean.TRUE::equals, unchanged -> Boolean.TRUE));
		assertSameState(before);
		assertEquals(slack, slack());
	}

	private static Stream<Edit> rowEdits() { return edits().filter(edit -> ROW_FIELDS.contains(edit.name())); }

	private List<String> slack() {
		List<String> slack = new ArrayList<>();
		for (NormalTask task : List.of(first, second, third))
			slack.add(task.getEarlyStart() + "|" + task.getLateStart() + "|" + task.getTotalSlack() + "|" + task.isCritical());
		return slack;
	}

	@ParameterizedTest
	@MethodSource("edits")
	void aCommandThatFailsAfterAnEditTakesTheEditBack(Edit edit) throws Exception {
		Before before = before();
		announced = 0;
		assertThrows(IllegalStateException.class, () -> project.runModelCommand(markApplied -> {
			markApplied.run();
			edit.write().run(this);
			throw new IllegalStateException("the next step of the command was refused");
		}, Boolean.TRUE::equals, unchanged -> Boolean.TRUE));
		assertUnchanged(before);
	}

	@ParameterizedTest
	@MethodSource("edits")
	void anUndoOrRedoThatFailsHalfwayStaysTheNextStep(Edit edit) throws Exception {
		boolean[] refuse = { false };
		project.runModelCommand(markApplied -> {
			markApplied.run();
			project.getUndoController().getEditSupport().postEdit(refusing(refuse));
			edit.write().run(this);
			project.getUndoController().getEditSupport().postEdit(refusing(refuse));
			return Boolean.TRUE;
		}, Boolean.TRUE::equals, unchanged -> Boolean.TRUE);
		Before done = before();
		refuse[0] = true;
		announced = 0;
		assertThrows(RuntimeException.class, () -> project.getUndoController().undo());
		assertUnchanged(done);

		refuse[0] = false;
		project.getUndoController().undo();
		Before undone = before();
		refuse[0] = true;
		announced = 0;
		assertThrows(RuntimeException.class, () -> project.getUndoController().redo());
		assertUnchanged(undone);
		refuse[0] = false;
		project.getUndoController().redo();
		assertTrue(project.getUndoController().canUndo());
		assertFalse(project.getUndoController().canRedo());
	}

	@ParameterizedTest
	@MethodSource("calculatedEdits")
	void anUndoOrRedoWhoseCalculationFailsStaysTheNextStep(Edit edit) throws Exception {
		edit.write().run(this);
		Before done = before();
		failTheCalculationOf(() -> project.getUndoController().undo());
		assertSameState(done);
		project.getUndoController().undo();
		Before undone = before();
		failTheCalculationOf(() -> project.getUndoController().redo());
		assertSameState(undone);
		project.getUndoController().redo();
		assertTrue(project.getUndoController().canUndo());
		assertFalse(project.getUndoController().canRedo());
	}

	private void failTheCalculationOf(Runnable step) {
		SchedulingAlgorithm original = failCalculation();
		announced = 0;
		try {
			assertThrows(IllegalStateException.class, step::run);
		} finally {
			project.setSchedulingAlgorithm(original);
		}
	}

	@Test
	void theDrawingsOfATaskComeBackWithIt() {
		project.getGanttDrawings().add(project, GanttDrawing.Kind.TEXT_BOX, second.getUniqueId(), GanttDrawing.AnchorSide.START,
			1, 1, 10, 10, 0, 0, "note");
		List<GanttDrawing> drawings = project.getGanttDrawings().getDrawings();
		failTheCalculationOf(() -> model.remove(node(second), NodeModel.NORMAL));
		assertTrue(project.getTasks().contains(second));
		assertEquals(drawings, project.getGanttDrawings().getDrawings());
	}

	@Test
	void aResourceFieldWhoseCalculationFailsChangesNothing() {
		project.getResourcePool().addProject(project);
		project.setGroupDirty(false);
		String name = resource.getName();
		NodeModel resources = project.getResourcePool().getResourceOutline();
		SchedulingAlgorithm original = failCalculation("calculate", "recalculate", "objectChanged");
		try {
			assertThrows(IllegalStateException.class, () -> resources.setFieldValue(Configuration.getFieldFromId("Field.name"),
				NodeFactory.getInstance().createNode(resource), this, "Renamed", null, NodeModel.NORMAL));
		} finally {
			project.setSchedulingAlgorithm(original);
		}
		assertEquals(name, resource.getName());
		assertFalse(project.needsSaving());
		assertFalse(project.getUndoController().getEditSupport().hasPendingHistory());
	}

	@Test
	void everyFailedPartOfACommandIsTakenBack() {
		project.runModelCommand(outer -> {
			for (NormalTask task : List.of(first, second))
				assertThrows(IllegalStateException.class, () -> project.runModelMutation(inner -> {
					inner.run();
					task.setName("half");
					throw new IllegalStateException("refused");
				}));
			return Boolean.FALSE;
		}, Boolean.TRUE::equals, unchanged -> unchanged);
		assertEquals(List.of("First", "Second"), List.of(first.getName(), second.getName()));
	}

	@Test
	void aRefusedPartThatWroteNothingKeepsWhatTheCommandAnnounced() {
		List<Object> resources = new ArrayList<>(), tasks = new ArrayList<>();
		project.getResourcePool().addObjectListener(event -> resources.add(event.getObject()));
		project.addObjectListener(event -> tasks.add(event.getObject()));
		project.runModelMutation(outer -> {
			outer.run();
			resource.setName("Renamed");
			project.getResourcePool().fireUpdateEvent(this, resource);
			first.setName("Renamed too");
			project.fireUpdateEvent(this, first);
			assertThrows(IllegalArgumentException.class, () -> project.runModelMutation(inner -> {
				throw new IllegalArgumentException("refused");
			}));
			return true;
		});
		assertEquals(List.of(resource), resources);
		assertTrue(tasks.contains(first));
	}

	@Test
	void aCommandThatWasTakenBackDoesNotReportSuccess() {
		assertThrows(IllegalStateException.class, () -> project.runModelCommand(outer -> {
			outer.run();
			first.setName("Accepted");
			assertThrows(IllegalStateException.class, () -> project.runModelMutation(inner -> {
				inner.run();
				throw new IllegalStateException("the second row was refused");
			}));
			return Boolean.TRUE;
		}, Boolean.TRUE::equals, unchanged -> Boolean.TRUE));
		assertEquals("First", first.getName());
	}


	/** #3696: one nonfatal failure must not prevent the remaining document captures from being restored. */
	@ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = { true, false })
	void aFailedRestoreStillAttemptsEveryOlderDocumentCapture(boolean errorFirst) throws Exception {
		var otherUndo = new DataFactoryUndoController();
		Project other = Project.createProject(ResourcePool.createRourcePool("other rollback", otherUndo), otherUndo);
		other.initialize(false, false);
		try {
			NormalTask otherTask = (NormalTask) other.createLocalTaskNode(null).getImpl();
			otherTask.setName("Other original");
			other.recalculate();
			other.markSaved();
			otherUndo.clear();
			var mainUndo = project.getUndoController();
			var mainDirty = project.captureDirtyState();
			var otherDirty = other.captureDirtyState();
			long mainRevision = project.getMutationState().revision();
			long otherRevision = other.getMutationState().revision();
			List<String> mainHistory = mainUndo.getEditNames(), otherHistory = otherUndo.getEditNames();
			var initial = new IllegalStateException("the edit failed");
			var brokenRestore = new AssertionError("bounded test restore failure");
			var additionalRestore = new IllegalArgumentException("another bounded restore failure");
			List<String> attempts = new ArrayList<>();
			announced = 0;
			Throwable failure = assertThrows(IllegalStateException.class, () -> project.runModelCommand(outer -> {
				outer.run();
				field(first, "Field.name", "Outer changed");
				other.runModelCommand(inner -> {
					inner.run();
					other.getTaskModel().setFieldValue(Configuration.getFieldFromId("Field.name"),
						other.getTaskModel().search(otherTask), this, "Inner changed", null, NodeModel.NORMAL);
					return Boolean.TRUE;
				}, Boolean.TRUE::equals, changed -> Boolean.TRUE);
				// Restore is LIFO. Repeat the same failure object to cover self-suppression.
				project.beforeRestore(() -> { attempts.add("oldest"); if (errorFirst) throw additionalRestore; throw brokenRestore; });
				project.beforeRestore(() -> { attempts.add("middle"); if (errorFirst) throw brokenRestore; throw additionalRestore; });
				project.beforeRestore(() -> { attempts.add("newest"); if (errorFirst) throw brokenRestore; throw additionalRestore; });
				throw initial;
			}, Boolean.TRUE::equals, changed -> Boolean.TRUE));
			assertTrue(failure == initial, "the original operation failure remains primary");
			assertEquals(List.of("newest", "middle", "oldest"), attempts);
			assertEquals(1, failure.getSuppressed().length);
			Throwable primaryRestore = errorFirst ? brokenRestore : additionalRestore;
			Throwable secondaryRestore = errorFirst ? additionalRestore : brokenRestore;
			assertTrue(failure.getSuppressed()[0] == primaryRestore);
			assertEquals(List.of(secondaryRestore), java.util.Arrays.asList(primaryRestore.getSuppressed()));
			assertEquals("First", first.getName());
			assertEquals("Other original", otherTask.getName());
			assertEquals(mainRevision, project.getMutationState().revision());
			assertEquals(otherRevision, other.getMutationState().revision());
			assertEquals(mainDirty, project.captureDirtyState());
			assertEquals(otherDirty, other.captureDirtyState());
			assertEquals(mainHistory, mainUndo.getEditNames());
			assertEquals(otherHistory, otherUndo.getEditNames());
			assertEquals(0, announced);
			assertTrue(project.isContentUncertain());
			assertTrue(other.isContentUncertain());
		} finally {
			other.dispose();
		}
	}

	@Test
	void aFailedEditOfASharedCalendarKeepsUndoInEveryProject() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project other = Project.createProject(ResourcePool.createRourcePool("other", undo), undo);
		other.initialize(false, false);
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		calendar.setName("shared by two projects");
		CalendarService.getInstance().add(calendar);
		project.setWorkCalendar(calendar);
		other.setWorkCalendar(calendar);
		SchedulingAlgorithm original = failCalculation();
		try {
			WorkingCalendar edited = CalendarService.getInstance().makeScratchCopy(calendar);
			edited.setName("shared by two projects, edited");
			assertThrows(IllegalStateException.class, () -> CalendarService.getInstance().commitCalendar(calendar, edited));
		} finally {
			project.setSchedulingAlgorithm(original);
		}
		for (Project one : List.of(project, other)) {
			one.getUndoController().clear();
			NormalTask task = (NormalTask) one.createLocalTaskNode(null).getImpl();
			NodeModel outline = one.getTaskModel();
			outline.setFieldValue(Configuration.getFieldFromId("Field.name"), outline.search(task), this, "Later", null, NodeModel.NORMAL);
			assertTrue(one.getUndoController().canUndo(), "Undo of " + one.getResourcePool().getName());
		}
	}

	/** The first and last part of a step; the one that Undo or Redo reaches last refuses. */
	private static AbstractUndoableEdit refusing(boolean[] refuse) {
		return new AbstractUndoableEdit() {
			@Override public void undo() { super.undo(); if (refuse[0]) fail(); }
			@Override public void redo() { super.redo(); if (refuse[0]) fail(); }
			private void fail() { throw new IllegalStateException("a part of the step failed"); }
		};
	}

	@Test
	void anEditAfterAFailedOneCommitsNormally() throws Exception {
		SchedulingAlgorithm original = failCalculation();
		try {
			assertThrows(IllegalStateException.class, () -> field(first, "Field.duration", 3L * DAY));
		} finally {
			project.setSchedulingAlgorithm(original);
		}
		long revision = project.getMutationState().revision();
		field(first, "Field.duration", 3L * DAY);
		assertEquals(3L * DAY, first.getDurationMillis());
		assertTrue(second.getStart() >= first.getEnd(), "the successor follows");
		assertEquals(revision + 1L, project.getMutationState().revision());
		assertEquals(1, project.getUndoController().getEditNames().size());
	}

	/** What a user can see, and every field of every model object behind it. */
	private record Before(List<String> state, ModelMemento model) { }

	private Before before() {
		return new Before(state(), ModelMemento.capture(List.of(project), 1024));
	}

	private void assertUnchanged(Before before) {
		assertSameState(before);
		assertEquals(List.of(), before.model().differences());
	}

	private void assertSameState(Before before) {
		assertEquals(String.join("\n", before.state()), String.join("\n", state()));
		assertEquals(0, announced, "a refused edit announces nothing");
	}

	private List<String> state() {
		List<String> state = new ArrayList<>();
		outline((Node) model.getRoot(), 0, state);
		for (Object resource : project.getResourcePool().getResourceList()) state.add("resource " + resource);
		state.add("revision " + project.getMutationState().revision());
		state.add("dirty " + project.needsSaving() + " " + project.isGroupDirty());
		state.add("undo " + project.getUndoController().canUndo() + " redo " + project.getUndoController().canRedo()
			+ " " + project.getUndoController().getEditNames());
		return state;
	}

	private void outline(Node parent, int depth, List<String> state) {
		for (int i = 0; i < parent.getChildCount(); i++) {
			Node child = (Node) parent.getChildAt(i);
			state.add(" ".repeat(depth) + describe(child.getImpl()));
			outline(child, depth + 1, state);
		}
	}

	private static String describe(Object row) {
		if (!(row instanceof NormalTask task)) return row.getClass().getSimpleName();
		List<String> links = new ArrayList<>();
		for (Object item : task.getPredecessorList()) {
			Dependency dependency = (Dependency) item;
			links.add(dependency.getPredecessorId() + "/" + dependency.getDependencyType() + "/" + dependency.getLag());
		}
		List<String> successors = new ArrayList<>();
		for (Object item : task.getSuccessorList()) successors.add(String.valueOf(((Dependency) item).getSuccessorId()));
		List<String> assignments = new ArrayList<>();
		for (Object item : task.getAssignments()) {
			Assignment one = (Assignment) item;
			assignments.add(one.getResource().getUniqueId() + "/" + one.getUnits() + "/" + one.getStart() + "/" + one.getEnd());
		}
		return task.getUniqueId() + "|" + task.getId() + "|" + task.getName() + "|" + task.getDuration() + "|" + task.getStart()
			+ "|" + task.getEnd() + "|" + task.getActualStart() + "|" + task.getActualDuration() + "|" + task.getManualStart()
			+ "|" + task.getConstraintType() + "|" + task.getConstraintDate()
			+ "|" + task.getPercentComplete() + "|" + task.isDirty() + "|" + links + "|" + successors
			+ "|" + assignments + "|" + (task.getWbsParentTask() == null ? "-" : task.getWbsParentTask().getUniqueId());
	}

	/** The project keeps its scheduler, except that taking in a change fails. */
	private SchedulingAlgorithm failCalculation() { return failCalculation("objectChanged", "scheduleChanged"); }

	private SchedulingAlgorithm failCalculation(String... methods) {
		SchedulingAlgorithm original = project.getSchedulingAlgorithm();
		InvocationHandler handler = (proxy, method, arguments) -> {
			if (List.of(methods).contains(method.getName()))
				throw new IllegalStateException("calculation failed");
			if (method.getName().equals("equals")) return proxy == arguments[0];
			try {
				return method.invoke(original, arguments);
			} catch (InvocationTargetException failure) {
				throw failure.getCause();
			}
		};
		project.setSchedulingAlgorithm((SchedulingAlgorithm) Proxy.newProxyInstance(getClass().getClassLoader(),
			new Class<?>[] { SchedulingAlgorithm.class }, handler));
		return original;
	}
}
