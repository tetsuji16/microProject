/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.ribbon;

import static com.microproject.ui.menu.testsupport.MenuDefinitionSupport.menuInternalBundle;
import static com.microproject.ui.menu.testsupport.MenuDefinitionSupport.ribbonBandIds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

import org.junit.jupiter.api.Test;

import com.microproject.ribbon.SwingRibbonModel.RibbonBand;

/** The Task tab keeps its primary task commands while a narrowing window sheds auxiliary ones first. */
class TaskRibbonNarrowPriorityTest {
	private static final List<String> PRIMARY_BANDS = List.of(
		"TaskTrackingRibbonBand", "TaskInsertRibbonBand", "TaskPropertiesRibbonBand", "TaskEditingRibbonBand");
	private static final List<String> AUXILIARY_BANDS = List.of(
		"TaskClipboardRibbonBand", "TaskFontRibbonBand", "TaskTasksRibbonBand");

	@Test
	void wideStateKeepsTheDefaultQuickAccessToolbarAndTabOrder() {
		ResourceBundle bundle = menuInternalBundle();
		assertEquals("RibbonTopBarSaveProject RibbonTopBarUndo RibbonTopBarRedo", bundle.getString("StandardRibbon.TaskBar"));
		assertEquals(List.of("TaskViewRibbonBand", "TaskClipboardRibbonBand", "TaskFontRibbonBand",
			"TaskTrackingRibbonBand", "TaskTasksRibbonBand", "TaskInsertRibbonBand", "TaskPropertiesRibbonBand",
			"TaskEditingRibbonBand"), ribbonBandIds("TaskRibbonTask"));
		List<String> fileTokens = List.of(bundle.getString("FileRibbonBand").split("\\s+"));
		assertEquals("RibbonNewProject.TOP", fileTokens.get(0));
		assertTrue(fileTokens.indexOf("RibbonOpenProject.TOP") <= 2, "Open stays at the front of the File group");
	}

	@Test
	void primaryTaskGroupsOutlastAuxiliaryGroupsWhenTheRibbonNarrows() {
		List<String> bandIds = ribbonBandIds("TaskRibbonTask");
		List<RibbonBand> bands = new ArrayList<>();
		for (String id : bandIds) bands.add(new RibbonBand(id, id, List.of()).withKeepRank(keepRank(id)));
		List<Integer> order = RibbonBandLayoutPolicy.collapseOrder(bands);

		int lastAuxiliary = -1;
		int firstPrimary = Integer.MAX_VALUE;
		for (int position = 0; position < order.size(); position++) {
			String id = bandIds.get(order.get(position));
			if (AUXILIARY_BANDS.contains(id)) lastAuxiliary = position;
			if (PRIMARY_BANDS.contains(id)) firstPrimary = Math.min(firstPrimary, position);
		}
		assertTrue(lastAuxiliary < firstPrimary, "auxiliary groups collapse before any primary group: " + order);
		// The first group (views) is the last one before the kept primary groups.
		assertEquals("TaskViewRibbonBand", bandIds.get(order.get(AUXILIARY_BANDS.size())));
	}

	@Test
	void linkOutranksTheStandardProgressShortcutsInsideTheirGroup() {
		ResourceBundle bundle = menuInternalBundle();
		int link = Integer.parseInt(bundle.getString("RibbonLink.collapsePriority"));
		for (String id : List.of("RibbonPercentComplete0", "RibbonPercentComplete25", "RibbonPercentComplete50",
			"RibbonPercentComplete75", "RibbonPercentComplete100")) {
			int shortcut = bundle.containsKey(id + ".collapsePriority")
				? Integer.parseInt(bundle.getString(id + ".collapsePriority")) : 50;
			assertTrue(link > shortcut, "Link must stay direct longer than " + id);
		}
		// Insert and Task Information already declare the highest priority; Go to Task is a .TOP token.
		for (String id : List.of("RibbonInsert", "RibbonTaskInformation"))
			assertEquals("100", bundle.getString(id + ".collapsePriority"), id);
	}

	private static int keepRank(String bandId) {
		ResourceBundle bundle = menuInternalBundle();
		return bundle.containsKey(bandId + ".keepRank") ? Integer.parseInt(bundle.getString(bandId + ".keepRank")) : 0;
	}
}
