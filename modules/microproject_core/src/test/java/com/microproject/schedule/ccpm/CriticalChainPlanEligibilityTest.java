/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.undo.DataFactoryUndoController;

class CriticalChainPlanEligibilityTest {
	@Test
	void blankCheckLeavesSettingsBaselineAnalysisAndRevisionAlone() {
		Project project = project();
		long revision = project.getMutationState().revision();
		CriticalChainService service = new CriticalChainService();

		assertFalse(CriticalChainPlanEligibility.hasTasks(project));
		assertNull(service.findSettings(project));
		assertNull(service.findBaseline(project));
		assertNull(service.findAnalysis(project));
		assertEquals(revision, project.getMutationState().revision());
	}

	@Test
	void anUnassignedOrdinaryTaskIsEnoughEvenWhenAttachedDirectlyByCore() {
		Project project = project();
		project.connectTask(new NormalTask(project));
		assertFalse(project.getTaskOutlineIterator().hasNext(), "fixture exercises the core, not sheet, entry path");
		assertTrue(CriticalChainPlanEligibility.hasTasks(project));
	}

	@Test
	void anUnassignedCompletedZeroDurationMilestoneIsStillARealTask() {
		Project project = project();
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Milestone");
		task.setDuration(0L);
		task.setPercentComplete(1d);
		assertTrue(task.isMilestone());
		assertTrue(CriticalChainPlanEligibility.hasTasks(project));
	}

	@Test
	void ignoresUnresolvedExternalTaskAndSubprojectReferenceWithoutRealChildren() {
		Project master = project();
		NormalTask external = (NormalTask) master.createLocalTaskNode(null).getImpl();
		external.setExternal(true);
		master.addToDefaultOutline(null, referenceNode(master, null));

		assertEquals(1, master.getTaskList().size());
		assertTrue(master.getTaskOutlineIterator().hasNext());
		assertFalse(CriticalChainPlanEligibility.hasTasks(master));
	}

	@Test
	void ignoresSummaryButCountsARealDescendantRegardlessOfScheduleMode() {
		Project project = project();
		Node summaryNode = project.createLocalTaskNode(null);
		NormalTask leaf = (NormalTask) project.createLocalTaskNode(summaryNode).getImpl();
		leaf.setExternal(true);
		assertTrue(((NormalTask) summaryNode.getImpl()).isSummary());
		assertFalse(CriticalChainPlanEligibility.hasTasks(project));

		leaf.setExternal(false);
		leaf.setManuallyScheduled(true);
		assertTrue(CriticalChainPlanEligibility.hasTasks(project));
	}

	@Test
	void countsAttachedChildProjectLeafVisibleInTheMasterOutline() {
		Project master = project();
		Project child = project();
		NormalTask childLeaf = child.createScriptedTask();
		Node reference = referenceNode(master, child);
		master.addToDefaultOutline(null, reference);
		assertFalse(CriticalChainPlanEligibility.hasTasks(master), "an unloaded reference alone is not a CCPM task");

		master.getSubprojectHandler().addSubproject(child, reference, true, false);
		assertEquals(child, childLeaf.getOwningProject());
		assertTrue(CriticalChainPlanEligibility.hasTasks(master));
	}

	private static Project project() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("ccpm eligibility", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static Node referenceNode(Project master, Project child) {
		var reference = new DefaultSubProj(master, child == null ? Long.valueOf(91L) : Long.valueOf(child.getUniqueId()));
		reference.setSubprojectFile("child.mpo");
		return NodeFactory.getInstance().createNode(reference);
	}
}
