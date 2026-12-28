/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.reports.adapter;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.transform.filtering.PredicatedNodeFilterIterator;
import com.microproject.undo.DataFactoryUndoController;

/** Characterizes the actual ordinary report adapter, independently of its renderer. */
class ReportDataSourceTypedFieldTest {
	private static Project project() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("report fields", undo), undo);
		project.initialize(false, false);
		project.setName("計画 report");
		project.setDurationDefaults(new DurationDefaults(360.0D, 1800.0D, 20.0D,
			TimeUnit.HOURS, TimeUnit.MINUTES));
		return project;
	}

	@Test
	void ordinaryProjectAndTaskRowsRetainEncodedAdapterValues() throws Exception {
		Project project = project();
		Node node = project.createLocalTaskNode(null);
		NormalTask task = (NormalTask) node.getImpl();
		task.setName("作業 task");
		task.setDuration(Duration.getInstance(1.0D, TimeUnit.DAYS, project.getDurationDefaults()));

		DataSource oldProject = new DataSource();
		oldProject.setProject(project);
		oldProject.setIterator(List.of(project).iterator());
		ReportDataSource typedProject = DataSourceProvider.createProjectDataSource(project, false);
		assertTrue(oldProject.next());
		assertTrue(typedProject.next());
		compare(oldProject, typedProject, List.of("name", "start", "finish", "duration", "work", "cost", "notes"));

		DataSource oldTask = new DataSource();
		oldTask.setProject(project);
		oldTask.setIterator(List.of(node).iterator());
		oldTask.setNodeBased(true);
		oldTask.setNodeModel(project.getTaskModel());
		ReportDataSource typedTask = DataSourceProvider.createDataSource(DataSourceProvider.TASKS_TREE, project,
			new SingleNodeIterator(node), project.getTaskModel(), false);
		assertTrue(oldTask.next());
		assertTrue(typedTask.next());
		compare(oldTask, typedTask, List.of("name", "start", "finish", "duration", "work", "cost", "percentComplete", "notes"));
		assertEquals("作業 task", typedTask.value(field("name"), true));
		assertEquals("作業 task", typedTask.rawValue(field("name")));
		assertFalse(oldTask.next());
		assertFalse(typedTask.next());
	}

	private static void compare(DataSource encoded, ReportDataSource typed, List<String> ids) {
		for (String id : ids) {
			Field field = field(id);
			assertEquals(encoded.getFieldValue("MODTextFIELD" + id), typed.value(field, true), id + " formatted");
			assertEquals(encoded.getFieldValue("FIELD" + id), typed.value(field, false), id + " primitive");
			assertEquals(encoded.getRawFieldValue(field), typed.rawValue(field), id + " raw");
		}
	}

	@Test
	void typedFieldPresentationDoesNotGetReplacedByItsDictionaryId() {
		Project project = project();
		Field canonical = field("name");
		Field selected = (Field) canonical.clone();
		selected.setPassword(true);
		assertEquals(canonical.getId(), selected.getId());
		assertNotSame(canonical, selected);

		ReportDataSource source = DataSourceProvider.createProjectDataSource(project, false);
		var rows = source.rows(List.of(canonical, selected), true, null);
		assertEquals(1, rows.size());
		assertEquals(List.of("計画 report", "********"), rows.getFirst().values());
		assertEquals(List.of("計画 report", "計画 report"), rows.getFirst().rawValues());
		assertEquals("計画 report", canonical.getText(project, null));
	}

	private static Field field(String id) {
		Field field = Configuration.getFieldFromId("Field." + id);
		assertNotNull(field, id);
		return field;
	}

	private static final class SingleNodeIterator implements PredicatedNodeFilterIterator {
		private final Iterator<Node> nodes;
		private final Node node;
		private Predicate<Object> predicate = ignored -> true;
		private boolean nodeBased;

		SingleNodeIterator(Node node) {
			this.node = node;
			this.nodes = List.of(node).iterator();
		}
		@Override public boolean hasNext() { return nodes.hasNext() && predicate.test(node.getImpl()); }
		@Override public Object next() {
			Node next = nodes.next();
			return nodeBased ? next : next.getImpl();
		}
		@Override public void setPredicate(Predicate<Object> predicate) { this.predicate = predicate; }
		@Override public void setNodeBased(boolean nodeBased) { this.nodeBased = nodeBased; }
	}
}
