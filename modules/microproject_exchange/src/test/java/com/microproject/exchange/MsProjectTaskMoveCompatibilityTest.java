/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.options.CalendarOption;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

public class MsProjectTaskMoveCompatibilityTest {
	@Test
	public void xmlExportUsesNewIdsButPreservesUniqueIdsAndLinksAfterMove() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("ms-project-move", undo), undo);
		project.initialize(false, false);
		Node firstNode = project.createLocalTaskNode(null);
		Node secondNode = project.createLocalTaskNode(null);
		Node thirdNode = project.createLocalTaskNode(null);
		NormalTask first = (NormalTask)firstNode.getImpl(); first.setName("First");
		NormalTask second = (NormalTask)secondNode.getImpl(); second.setName("Second");
		NormalTask third = (NormalTask)thirdNode.getImpl(); third.setName("Third");
		DependencyService.getInstance().newDependency(second, third, DependencyType.FS, 0L, this);
		long firstUid = first.getUniqueId();
		long secondUid = second.getUniqueId();
		long thirdUid = third.getUniqueId();
		assertTrue(project.getTaskModel().moveSelectedNodes(Collections.singletonList(secondNode), -1, NodeModel.NORMAL));

		MicrosoftImporter exporter = new MicrosoftImporter();
		exporter.setFileName("task-move.xml");
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		assertTrue(exporter.saveProject(project, output));

		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(false);
		org.w3c.dom.Document xml = factory.newDocumentBuilder().parse(new ByteArrayInputStream(output.toByteArray()));
		NodeList tasks = xml.getElementsByTagName("Task");
		assertEquals(3, tasks.getLength());
		assertTask((Element)tasks.item(0), "Second", second.getId(), secondUid, "1");
		assertTask((Element)tasks.item(1), "First", first.getId(), firstUid, "2");
		assertTaskIdentity((Element)tasks.item(2), "Third", thirdUid, "3");
		Element predecessor = (Element)((Element)tasks.item(2)).getElementsByTagName("PredecessorLink").item(0);
		assertEquals(childText((Element)tasks.item(0), "UID"), childText(predecessor, "PredecessorUID"));
	}

	@Test
	public void xmlExportPreservesAllMicrosoftDependencyTypesAndDayLag() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("dependency-export", undo), undo);
		project.initialize(false, false);
		NormalTask predecessor = task(project, "Predecessor");
		int[] types = { DependencyType.FS, DependencyType.SS, DependencyType.FF, DependencyType.SF };
		for (int type : types) {
			NormalTask successor = task(project, "Successor-" + type);
			DependencyService.getInstance().newDependency(predecessor, successor, type,
					CalendarOption.getInstance().getMillisPerDay(), this);
		}

		ByteArrayOutputStream output = new ByteArrayOutputStream();
		MicrosoftImporter exporter = new MicrosoftImporter();
		exporter.setFileName("dependency-export.xml");
		assertTrue(exporter.saveProject(project, output));
		org.w3c.dom.Document xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
				.parse(new ByteArrayInputStream(output.toByteArray()));
		NodeList tasks = xml.getElementsByTagName("Task");
		Element exportedPredecessor = taskByName(tasks, "Predecessor");
		String exportedPredecessorUid = childText(exportedPredecessor, "UID");
		for (int type : types) {
			Element successor = taskByName(tasks, "Successor-" + type);
			Element link = (Element) successor.getElementsByTagName("PredecessorLink").item(0);
			assertEquals(String.valueOf(type), childText(link, "Type"));
			// MSPDI remaps negative native IDs to positive UIDs; compare against
			// the predecessor's UID in the emitted document, not the native ID.
			assertEquals(exportedPredecessorUid, childText(link, "PredecessorUID"));
			// MSPDI LinkLag is expressed in tenths of a working minute: one
			// standard eight-hour working day is 8 * 60 * 10 = 4800.
			assertEquals("4800", childText(link, "LinkLag"));
		}
	}

	@Test
	public void fileExportReplacesContentsWithReadablePlanAndLeavesNoTemporarySibling(@TempDir Path directory) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("temp-lifecycle", undo), undo);
		project.initialize(false, false);
		task(project, "Exported task");
		Path target = directory.resolve("plan.xml");
		Files.writeString(target, "old contents");
		try {
			MicrosoftImporter exporter = new MicrosoftImporter();
			exporter.setFileName(target.toString());
			exporter.setProject(project);
			exporter.exportFile();

			var factory = DocumentBuilderFactory.newInstance();
			factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			var xml = factory.newDocumentBuilder().parse(target.toFile());
			NodeList tasks = xml.getElementsByTagName("Task");
			assertEquals(1, tasks.getLength(), "replacement must contain the exported task");
			assertEquals("Exported task", childText((Element) tasks.item(0), "Name"));
			try (var siblings = Files.list(directory)) {
				assertEquals(List.of(target), siblings.toList(), "the export must leave only the target file");
			}
		} finally {
			project.dispose();
		}
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		return task;
	}

	private static Element taskByName(NodeList tasks, String name) {
		for (int i = 0; i < tasks.getLength(); i++) {
			Element task = (Element) tasks.item(i);
			if (name.equals(childText(task, "Name"))) return task;
		}
		throw new AssertionError("Missing task: " + name);
	}

	private static void assertTask(Element task,String name,long id,long uid,String outlineNumber) {
		assertEquals(String.valueOf(id), childText(task, "ID"));
		assertTaskIdentity(task, name, uid, outlineNumber);
	}

	private static void assertTaskIdentity(Element task,String name,long uid,String outlineNumber) {
		assertEquals(name, childText(task, "Name"));
		long exportedUid = Long.parseLong(childText(task, "UID"));
		// MSPDI UID is a positive integer. Native POD projects may use negative
		// generated IDs, which are deterministically remapped by the exporter.
		if (uid > 0L) assertEquals(String.valueOf(uid), String.valueOf(exportedUid));
		else assertTrue(exportedUid > 0L);
		assertEquals(outlineNumber, childText(task, "OutlineNumber"));
	}

	private static String childText(Element parent,String name) {
		return parent.getElementsByTagName(name).item(0).getTextContent();
	}
}
