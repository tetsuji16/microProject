/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.configuration.Configuration;
import com.microproject.document.DomainChangeSet;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

/** The inventory of project writers: none of them can reach a view without a committed revision (#409). */
class ProjectWriterInventoryTest {
	private static final long DAY = 8L * 60L * 60L * 1000L;
	private Project project;
	private DefaultNodeModel model;
	private NormalTask first;
	private NormalTask second;
	private NormalTask third;
	private Dependency link;
	private Assignment assignment;
	private ResourceImpl resource;
	private final List<Fact> facts = new ArrayList<>();

	private record Fact(String source, long revision, long committed, DomainChangeSet changeSet) { }

	@FunctionalInterface
	interface Write { void run(ProjectWriterInventoryTest test) throws Exception; }

	record Writer(String name, Write write) {
		@Override public String toString() { return name; }
	}

	@BeforeEach
	void createProject() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		project = Project.createProject(ResourcePool.createRourcePool("writers", undo), undo);
		project.initialize(false, false);
		model = (DefaultNodeModel) project.getTaskModel();
		first = task("First");
		second = task("Second");
		third = task("Third");
		link = DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, this);
		resource = project.getResourcePool().newResourceInstance();
		assignment = AssignmentService.getInstance().newAssignment(first, resource, 1.0D, 0L, this);
		project.getUndoController().clear();
		project.addObjectListener(event -> record(event.getObject(), event.getPublicationRevision(), event.getChangeSet()));
		project.addScheduleListener(event -> record(event.getType(), event.getPublicationRevision(), event.getChangeSet()));
	}

	private NormalTask task(String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(DAY);
		return task;
	}

	private void record(Object source, long revision, DomainChangeSet changeSet) {
		facts.add(new Fact(String.valueOf(source), revision, project.getMutationState().revision(), changeSet));
	}

	private Node node(NormalTask task) {
		return model.search(task);
	}

	private void field(NormalTask task, String field, Object value) throws Exception {
		model.setFieldValue(Configuration.getFieldFromId(field), node(task), this, value, null, NodeModel.NORMAL);
	}

	static Stream<Writer> writers() {
		return Stream.of(
			new Writer("task field through the sheet model", t -> t.field(t.first, "Field.name", "Renamed")),
			new Writer("schedule field through the sheet model", t -> t.field(t.first, "Field.duration", 3L * DAY)),
			new Writer("percent complete", t -> t.first.setPercentComplete(0.5D)),
			new Writer("actual start", t -> t.first.setActualStart(t.first.getStart())),
			new Writer("duration setter", t -> t.first.setDuration(4L * DAY)),
			new Writer("constraint", t -> {
				t.third.setScheduleConstraint(com.microproject.schedule.ConstraintType.SNET, t.project.getStart() + 7L * 3L * DAY);
				t.project.fireUpdateEvent(t, t.third);
			}),
			new Writer("project start", t -> t.project.setStartDate(t.project.getStart() + 7L * 24L * 60L * 60L * 1000L)),
			new Writer("project calendar", t -> Configuration.getFieldFromId("Field.baseCalendar")
				.setValue(t.project, t, CalendarService.getInstance().getStandardBasedInstance(), null)),
			new Writer("recalculation", t -> t.project.recalculate()),
			new Writer("schedule transaction", t -> {
				int id = t.project.fireMultipleTransaction(0, true);
				try { t.first.setDuration(5L * DAY); }
				finally { t.project.fireMultipleTransaction(id, false); }
			}),
			new Writer("baseline", t -> t.project.saveCurrentToSnapshot(Integer.valueOf(1), true, null)),
			new Writer("new link", t -> DependencyService.getInstance().newDependency(t.second, t.third, DependencyType.FS, 0L, t)),
			new Writer("link fields", t -> DependencyService.getInstance().setFields(t.link, DAY, DependencyType.SS, t)),
			new Writer("removed link", t -> DependencyService.getInstance().remove(t.link, t, true)),
			new Writer("new assignment", t -> AssignmentService.getInstance().newAssignment(t.second, t.resource, 1.0D, 0L, t)),
			new Writer("removed assignment", t -> AssignmentService.getInstance().remove(t.assignment, t, true)),
			new Writer("new row", t -> t.project.createLocalTaskNode(null)),
			new Writer("indent", t -> t.model.indent(List.of(t.node(t.second)), 1, NodeModel.NORMAL)),
			new Writer("relocate", t -> t.model.relocate(List.of(t.node(t.third)), (Node) t.model.getRoot(), 0, NodeModel.NORMAL)),
			new Writer("permanent sort", t -> t.model.sortOutlineBy(
				Comparator.comparing((Object row) -> String.valueOf(((Node) row).getImpl())).reversed(), NodeModel.NORMAL)),
			new Writer("cut", t -> t.model.cut(List.of(t.node(t.third)), NodeModel.NORMAL)),
			new Writer("paste", t -> t.model.paste((Node) t.model.getRoot(),
				t.model.copy(List.of(t.node(t.third)), NodeModel.NORMAL), 0, NodeModel.NORMAL)),
			new Writer("delete", t -> t.model.remove(t.node(t.second), NodeModel.NORMAL)));
	}

	@ParameterizedTest
	@MethodSource("writers")
	void everyWriterPublishesItsCommittedRevision(Writer writer) throws Exception {
		long before = project.getMutationState().revision();
		writer.write().run(this);
		assertPublished(before);
	}

	@ParameterizedTest
	@MethodSource("writers")
	void undoAndRedoOfEveryWriterPublishOneCommittedRevisionEach(Writer writer) throws Exception {
		writer.write().run(this);
		if (!project.getUndoController().canUndo()) return; // the writer keeps no history
		facts.clear();
		long before = project.getMutationState().revision();
		project.getUndoController().undo();
		assertPublished(before);
		assertEquals(before + 1L, project.getMutationState().revision(), "Undo is one change");

		facts.clear();
		project.getUndoController().redo();
		assertPublished(before + 1L);
		assertEquals(before + 2L, project.getMutationState().revision(), "Redo is one change");
	}

	private void assertPublished(long before) {
		assertTrue(project.getMutationState().revision() > before, "the change must commit a revision");
		assertFalse(facts.isEmpty(), "the change must be announced");
		long previous = before;
		DomainChangeSet changeSet = null;
		for (Fact fact : facts) {
			assertTrue(fact.revision() > before, fact::toString);
			assertTrue(fact.revision() >= previous, () -> "revisions must not go back: " + facts);
			assertTrue(fact.committed() >= fact.revision(), fact::toString);
			if (fact.revision() == previous && changeSet != null)
				assertSame(changeSet, fact.changeSet(), "one revision has one change set");
			previous = fact.revision();
			changeSet = fact.changeSet();
		}
		assertEquals(project.getMutationState().revision(), previous, "the last revision must be announced");
	}
}
