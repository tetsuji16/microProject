/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.node.model.NodeModel;

class CcpmRelatedNavigationTest {
	@Test
	void revealFilteredCollapsedSameNameTaskThenRestoreSelectionAndProjectionWithoutModelChange() throws Exception {
		try (var fx = new HeadlessDocumentFixture("Anchor", "Summary", "Same", "Same")) {
			var target = fx.task(3);
			var parent = fx.project.getTaskModel().search(fx.task(1));
			var node = fx.project.getTaskModel().search(target);
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.getTaskModel().relocate(List.of(node), parent, 0, NodeModel.NORMAL);
				var sheet = fx.frame.getTopSpreadSheet();
				var cache = (ViewNodeModelCache)sheet.getCache();
				var graphic = (GraphicNode)cache.getGraphicNode(parent);
				cache.expandNodes(List.of(graphic), false);
				var transformer = (NodeCacheTransformer)cache.getVisibleNodes().getTransformer();
				transformer.setCcpmTaskFilter(value -> value.getImpl() != target);
				cache.update();
				assertEquals(-1, sheet.taskNodeToViewRow(node));
				fx.select(fx.task(0));
				var selectedBefore = fx.frame.selectedTaskUniqueIds();
				var rowCount = sheet.getRowCount();
				var revision = fx.project.getMutationState().revision();
				var dirty = fx.project.needsSaving();
				var undo = fx.project.getUndoController().canUndo();
				long start = target.getStart();
				assertTrue(fx.frame.revealCcpmTask(target));
				assertTrue(sheet.taskNodeToViewRow(node) >= 0);
				assertSame(target, sheet.singleSelectedNode().getImpl());
				assertTrue(graphic.isCollapsed(), "collapse flag belongs to normal view, not temporary reveal");
				fx.frame.endCcpmNavigation();
				assertEquals(-1, sheet.taskNodeToViewRow(node));
				assertEquals(rowCount, sheet.getRowCount());
				assertEquals(selectedBefore, fx.frame.selectedTaskUniqueIds());
				assertEquals(revision, fx.project.getMutationState().revision());
				assertEquals(dirty, fx.project.needsSaving());
				assertEquals(undo, fx.project.getUndoController().canUndo());
				assertEquals(start, target.getStart());
			});
		}
	}

	@Test
	void taskBoardUidJumpRefusesAmbiguousIdentityBeforeChangingSelectionOrView() throws Exception {
		try (var fx = new HeadlessDocumentFixture("Same", "Same")) {
			HeadlessDocumentFixture.onEdt(() -> {
				fx.select(fx.task(1));
				long id = fx.task(0).getUniqueId();
				assertTrue(fx.frame.showTaskInGantt(id));
				assertSame(fx.task(0), fx.frame.getTopSpreadSheet().singleSelectedNode().getImpl());
				fx.select(fx.task(1));
				fx.task(1).setUniqueId(id);
				boolean dirty = fx.project.needsSaving();
				long rev = fx.project.getMutationState().revision();
				boolean undo = fx.project.getUndoController().canUndo();
				assertFalse(fx.frame.showTaskInGantt(id));
				assertSame(fx.task(1), fx.frame.getTopSpreadSheet().singleSelectedNode().getImpl());
				assertTrue(fx.frame.isStandardGanttViewActive());
				assertEquals(dirty, fx.project.needsSaving());
				assertEquals(rev, fx.project.getMutationState().revision());
				assertEquals(undo, fx.project.getUndoController().canUndo());
			});
		}
	}

	@Test
	void restoringTemporaryRevealNeverSelectsAReplacementWithTheDeletedTasksUid() throws Exception {
		try (var fx = new HeadlessDocumentFixture("Original", "Target", "Replacement")) {
			HeadlessDocumentFixture.onEdt(() -> {
				fx.select(fx.task(0));
				var sheet = fx.frame.getTopSpreadSheet();
				long id = fx.task(0).getUniqueId();
				assertTrue(fx.frame.revealCcpmTask(fx.task(1)));
				fx.project.getTaskModel().remove(fx.project.getTaskModel().search(fx.task(0)), NodeModel.NORMAL);
				var replacement = fx.task(2);
				replacement.setUniqueId(id);
				((ViewNodeModelCache)sheet.getCache()).update();
				assertTrue(sheet.taskNodeToViewRow(fx.project.getTaskModel().search(replacement)) >= 0);
				fx.frame.endCcpmNavigation();
				assertEquals(0, sheet.getSelectedRowCount());
				assertEquals(-1, sheet.getSelection().getActiveRow());
			});
		}
	}

	@Test
	void readOnlyNavigationDoesNotEditScheduleAndRejectsDetachedTask() throws Exception {
		try (var fx = new HeadlessDocumentFixture("A", "B")) {
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setReadOnly(true);
				var before = fx.project.getMutationState().revision();
				var extra = new com.microproject.model.task.NormalTask(fx.project);
				assertFalse(fx.frame.revealCcpmTask(extra));
				assertTrue(fx.frame.revealCcpmTask(fx.task(1)));
				assertSame(fx.task(1), fx.frame.getTopSpreadSheet().singleSelectedNode().getImpl());
				fx.frame.endCcpmNavigation();
				assertEquals(before, fx.project.getMutationState().revision());
			});
		}
	}
}
