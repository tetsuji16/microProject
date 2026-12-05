/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import javax.swing.JPanel;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.DockableProjectToolView;

/** Closing a document cleans up and drops every hosted view (#1928). */
class DocumentFrameCloseTest {

	/** View fields of DocumentFrame, other than the active-view pointers. */
	private static List<Field> hostedViewFields() {
		List<Field> fields = new ArrayList<>();
		for (Field field : DocumentFrame.class.getDeclaredFields()) {
			if (Modifier.isStatic(field.getModifiers()) || !BaseView.class.isAssignableFrom(field.getType()))
				continue;
			if (field.getName().equals("activeTopView") || field.getName().equals("activeBottomView"))
				continue;
			field.setAccessible(true);
			fields.add(field);
		}
		return fields;
	}

	@Test
	void everyViewFieldIsInTheHostedViewList() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				fillToolViews(fx);
				Set<Object> listed = Collections.newSetFromMap(new IdentityHashMap<>());
				listed.addAll(fx.frame.hostedViews());
				List<Field> fields = hostedViewFields();
				assertEquals(fields.size(), fx.frame.hostedViews().size(),
					"hostedViewSlots() must list each view field once");
				for (Field field : fields) {
					Object view = field.get(fx.frame);
					if (view != null)
						assertTrue(listed.contains(view), field.getName() + " is missing from hostedViewSlots()");
				}
			});
		}
	}

	@Test
	void cleanUpCleansAndDropsEveryHostedView() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				List<DockableProjectToolView> tools = fillToolViews(fx);
				assertNotNull(fx.frame.getGanttView());
				for (DockableProjectToolView tool : tools)
					assertEquals(1, tool.getComponentCount());

				fx.frame.cleanUp();

				for (DockableProjectToolView tool : tools)
					assertEquals(0, tool.getComponentCount(), "cleanUp() was not called on " + tool.getViewName());
				for (Field field : hostedViewFields())
					assertNull(field.get(fx.frame), field.getName() + " survives close");
				assertNull(fx.frame.getActiveTopView());
				assertNull(fx.frame.getActiveBottomView());
				assertTrue(fx.frame.hostedViews().stream().allMatch(view -> view == null));
			});
		}
	}

	/** Tool views need a window owner in production; headless tests host a plain panel. */
	private static List<DockableProjectToolView> fillToolViews(HeadlessDocumentFixture fx) {
		DocumentFrame frame = fx.frame;
		frame.timelineView = tool(fx, MenuActionConstants.ACTION_TIMELINE);
		frame.calendarView = tool(fx, MenuActionConstants.ACTION_CALENDAR_VIEW);
		frame.teamPlannerView = tool(fx, MenuActionConstants.ACTION_TEAM_PLANNER);
		frame.criticalChainNetworkView = tool(fx, MenuActionConstants.ACTION_TIMELINE);
		return List.of(frame.timelineView, frame.calendarView, frame.teamPlannerView, frame.criticalChainNetworkView);
	}

	private static DockableProjectToolView tool(HeadlessDocumentFixture fx, String name) {
		return new DockableProjectToolView(fx.project, name, new JPanel());
	}
}
