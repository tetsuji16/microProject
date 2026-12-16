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
package com.microproject.schedule.criticalpath;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.criticalpath.PredecessorTaskList.TaskReference;
import com.microproject.undo.DataFactoryUndoController;

class PredecessorTaskListTraversalTest {
	@Test
	void taskPositionsMatchListEncounterOrder() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask first = new NormalTask(project);
		NormalTask second = new NormalTask(project);
		project.connectTask(first);
		project.connectTask(second);
		PredecessorTaskList predecessorTasks = new PredecessorTaskList(project.getSchedulingAlgorithm());
		predecessorTasks.addAll(List.of(first, second));

		for (int index = 0; index < predecessorTasks.getList().size(); index++) {
			NormalTask task = (NormalTask) predecessorTasks.getList().get(index).getTask();
			assertArrayEquals(new int[] { index }, predecessorTasks.findTaskPosition(task));
		}
	}

	@Test
	void validOrderDeduplicatesFirstReferenceAndIgnoresDisabledOrOutOfListPredecessors() {
		Project project = newProject();
		NormalTask first = new NormalTask(project);
		NormalTask second = new NormalTask(project);
		NormalTask absent = new NormalTask(project);
		link(second, first).setDisabled(true);
		link(absent, first);
		link(first, second);
		TaskReference firstReference = new TaskReference(first);
		TaskReference secondReference = new TaskReference(second);
		var input = new LinkedList<>(List.of(firstReference, new TaskReference(first), secondReference));

		assertEquals(List.of(firstReference, secondReference), PredecessorTaskList.repairOrder(input));
		assertEquals(3, input.size());
	}

	@Test
	void backwardEdgeUsesStableRepairAndCyclePreservesEvenDuplicateInput() {
		Project project = newProject();
		NormalTask first = new NormalTask(project);
		NormalTask unrelated = new NormalTask(project);
		NormalTask last = new NormalTask(project);
		TaskReference firstReference = new TaskReference(first);
		TaskReference unrelatedReference = new TaskReference(unrelated);
		TaskReference lastReference = new TaskReference(last);
		TaskReference duplicateFirst = new TaskReference(first);
		var input = new LinkedList<>(List.of(firstReference, duplicateFirst, unrelatedReference, lastReference));
		link(last, first);
		assertEquals(List.of(unrelatedReference, lastReference, firstReference), PredecessorTaskList.repairOrder(input));

		link(first, last);
		assertEquals(List.of(firstReference, duplicateFirst, unrelatedReference, lastReference),
			PredecessorTaskList.repairOrder(input));
	}

	@Test
	void summaryBeginAndEndStillEncloseTheChild() {
		Project project = newProject();
		var summaryNode = project.createLocalTaskNode(null);
		var summary = (NormalTask) summaryNode.getImpl();
		var child = (NormalTask) project.createLocalTaskNode(summaryNode).getImpl();
		TaskReference begin = new TaskReference(summary);
		begin.setParentBegin();
		TaskReference end = new TaskReference(summary);
		end.setParentEnd();
		TaskReference member = new TaskReference(child);
		assertEquals(List.of(begin, member, end),
			PredecessorTaskList.repairOrder(new LinkedList<>(List.of(member, end, begin))));
	}

	private static Project newProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("repair", undoController), undoController);
		project.initialize(false, false);
		return project;
	}

	// The graph repair also opens legacy cyclic graphs; deliberately avoid the public cycle-rejecting API here.
	private static Dependency link(NormalTask predecessor, NormalTask successor) {
		Dependency dependency = Dependency.getInstance(predecessor, successor, DependencyType.Kind.FS, 0L);
		successor.getPredecessorList().getList().add(dependency);
		return dependency;
	}
}
