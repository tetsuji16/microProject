package com.microproject.ui.privacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class PrivacyDisplayModeTest {
	@Test
	void masksAndUnmasksWithoutChangingProjectData() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("private project", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Customer Roadmap");
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Confidential milestone");
		Resource resource = pool.createScriptedResource();
		resource.setName("Alice");

		assertFalse(PrivacyDisplayMode.isMasked(project));
		assertTrue(PrivacyDisplayMode.toggle(project));
		assertTrue(PrivacyDisplayMode.isMasked(project));
		assertEquals("Task 01", PrivacyDisplayMode.taskName(task));
		assertEquals("Resource 01", PrivacyDisplayMode.resourceName(project, resource));
		assertEquals("Project 01", PrivacyDisplayMode.projectName(project));
		assertEquals("Resource 01", PrivacyDisplayMode.resourceNames(project, "Alice"));
		assertEquals("Task 01", PrivacyDisplayMode.annotationText(task, "Field.name", "Confidential milestone"));
		assertEquals("Resource 01", PrivacyDisplayMode.annotationText(task, "Field.resourceNames", "Alice"));
		assertEquals("8 hours", PrivacyDisplayMode.annotationText(task, "Field.work", "8 hours"));
		assertEquals("Confidential milestone", task.getName());

		assertFalse(PrivacyDisplayMode.toggle(project));
		assertFalse(PrivacyDisplayMode.isMasked(project));
		assertEquals("Confidential milestone", PrivacyDisplayMode.taskName(task));
		assertEquals("Confidential milestone", PrivacyDisplayMode.annotationText(task, "Field.name", "Confidential milestone"));
		assertEquals("Alice", PrivacyDisplayMode.resourceName(project, resource));
		assertEquals("Alice", PrivacyDisplayMode.annotationText(task, "Field.resourceNames", "Alice"));
	}
	@Test
	void sameNamedDocumentsKeepIndependentMaskStates() {
		Fixture a = fixture("Same name", "First task", "First resource");
		Fixture b = fixture("Same name", "Second task", "Second resource");
		try {
			assertTrue(PrivacyDisplayMode.toggle(a.project));
			assertTrue(PrivacyDisplayMode.isMasked(a.project));
			assertFalse(PrivacyDisplayMode.isMasked(b.project));
			assertEquals("Task 01", PrivacyDisplayMode.taskName(a.task));
			assertEquals("Second task", PrivacyDisplayMode.taskName(b.task));
			assertEquals("Resource 01", PrivacyDisplayMode.resourceName(a.resource));
			assertEquals("Second resource", PrivacyDisplayMode.resourceName(b.resource));

			assertTrue(PrivacyDisplayMode.toggle(b.project));
			assertTrue(PrivacyDisplayMode.isMasked(a.project));
			assertTrue(PrivacyDisplayMode.isMasked(b.project));
			assertFalse(PrivacyDisplayMode.toggle(a.project));
			assertFalse(PrivacyDisplayMode.isMasked(a.project));
			assertTrue(PrivacyDisplayMode.isMasked(b.project));
			assertEquals("First resource", PrivacyDisplayMode.resourceName(a.resource));
			assertEquals("Resource 01", PrivacyDisplayMode.resourceName(b.resource));
		} finally {
			a.project.dispose();
			b.project.dispose();
		}
	}

	@Test
	void renamingAMaskedDocumentKeepsItsMaskAndAllowsTurningItOff() {
		Fixture f = fixture("Before rename", "Private milestone", "Private resource");
		try {
			assertTrue(PrivacyDisplayMode.toggle(f.project));
			f.project.setName("After rename");
			assertTrue(PrivacyDisplayMode.isMasked(f.project));
			assertEquals("Task 01", PrivacyDisplayMode.taskName(f.task));
			assertEquals("Resource 01", PrivacyDisplayMode.resourceName(f.resource));
			assertFalse(PrivacyDisplayMode.toggle(f.project));
			assertEquals("After rename", PrivacyDisplayMode.projectName(f.project));
			assertEquals("Private milestone", PrivacyDisplayMode.taskName(f.task));
			assertEquals("Private resource", PrivacyDisplayMode.resourceName(f.resource));
		} finally {
			f.project.dispose();
		}
	}

	@Test
	void closingAMaskedDocumentClearsItsStateAndGlobalResourceProjection() {
		Fixture f = fixture("Closing document", "Private milestone", "Private resource");
		assertTrue(PrivacyDisplayMode.toggle(f.project));
		assertEquals("Resource 01", PrivacyDisplayMode.resourceName(f.resource));
		f.project.dispose();
		assertFalse(PrivacyDisplayMode.isMasked(f.project));
		assertEquals("Private milestone", PrivacyDisplayMode.taskName(f.task));
		assertEquals("Private resource", PrivacyDisplayMode.resourceName(f.resource));
		Fixture next = fixture("Closing document", "Reopened task", "Reopened resource");
		try {
			assertFalse(PrivacyDisplayMode.isMasked(next.project));
			assertEquals("Reopened resource", PrivacyDisplayMode.resourceName(next.resource));
		} finally {
			next.project.dispose();
		}
	}

	private static Fixture fixture(String projectName, String taskName, String resourceName) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool(projectName, undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName(projectName);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(taskName);
		Resource resource = pool.createScriptedResource();
		resource.setName(resourceName);
		return new Fixture(project, task, resource);
	}

	private record Fixture(Project project, NormalTask task, Resource resource) { }
}
