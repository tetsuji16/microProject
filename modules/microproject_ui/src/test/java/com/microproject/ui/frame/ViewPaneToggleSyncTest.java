/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import javax.swing.Action;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.theme.ThemeManager;

/** The Timeline and Details check boxes follow the visibility of their panes. */
class ViewPaneToggleSyncTest {
	private static boolean pressed(HeadlessDocumentFixture fx, String actionId) {
		Action action = fx.frame.getMenuManager().getActionFromId(actionId);
		return Boolean.TRUE.equals(action.getValue(Action.SELECTED_KEY));
	}

	@Test
	void timelineCheckBoxShowsAndHidesTheTimelinePane() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			// The real timeline panel needs a window owner, which a headless run cannot create.
			HeadlessDocumentFixture.onEdt(() -> fx.frame.timelineView = new com.microproject.ui.view.views.DockableProjectToolView(fx.project,
				MenuActionConstants.ACTION_TIMELINE, new javax.swing.JPanel()));
			var originalTop = fx.frame.getActiveTopView();
			assertEquals(false, fx.frame.isTimelineVisible());
			assertEquals(false, pressed(fx, MenuActionConstants.ACTION_TIMELINE));
			assertEquals(true, pressed(fx, MenuActionConstants.ACTION_GANTT));
			HeadlessDocumentFixture.onEdt(fx.frame::toggleTimelineView);
			assertEquals(true, pressed(fx, MenuActionConstants.ACTION_TIMELINE));
			assertEquals(true, fx.frame.isTimelineVisible());
			assertEquals(MenuActionConstants.ACTION_GANTT, fx.frame.getTopViewId());
			assertSame(originalTop, fx.frame.getActiveTopView());
			assertEquals(true, pressed(fx, MenuActionConstants.ACTION_GANTT));

			HeadlessDocumentFixture.onEdt(fx.frame::toggleTimelineView);
			assertEquals(false, pressed(fx, MenuActionConstants.ACTION_TIMELINE));
			assertEquals(true, pressed(fx, MenuActionConstants.ACTION_GANTT));
			assertEquals(MenuActionConstants.ACTION_GANTT, fx.frame.getTopViewId());
			assertEquals(false, fx.frame.isTimelineVisible());
			assertSame(originalTop, fx.frame.getActiveTopView());
		}
	}

	@Test
	void timelineShownAgainAfterAThemeSwitchHasTheNewTheme() throws Exception {
		boolean originalDark = ThemeManager.isDark();
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			ThemeManager.applyTheme(true);
			var tree = new javax.swing.JTree[1];
			HeadlessDocumentFixture.onEdt(() -> {
				tree[0] = new javax.swing.JTree();
				fx.frame.timelineView = new com.microproject.ui.view.views.DockableProjectToolView(fx.project,
					MenuActionConstants.ACTION_TIMELINE, tree[0]);
				fx.frame.toggleTimelineView();
				fx.frame.toggleTimelineView();
			});
			ThemeManager.applyTheme(false);
			HeadlessDocumentFixture.onEdt(() -> {
				fx.frame.toggleTimelineView();
				assertEquals(new javax.swing.JTree().getBackground(), tree[0].getBackground());
			});
		} finally {
			ThemeManager.applyTheme(originalDark);
		}
	}

	@Test
	void calendarViewIsAnExclusiveTopViewLikeGantt() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			// The real calendar panel needs a window owner, which a headless run cannot create.
			HeadlessDocumentFixture.onEdt(() -> fx.frame.calendarView = new com.microproject.ui.view.views.DockableProjectToolView(
				fx.project, MenuActionConstants.ACTION_CALENDAR_VIEW, new javax.swing.JPanel()));
			assertEquals(true, pressed(fx, MenuActionConstants.ACTION_GANTT));
			assertEquals(false, pressed(fx, MenuActionConstants.ACTION_CALENDAR_VIEW));

			HeadlessDocumentFixture.onEdt(() -> fx.frame.activateView(MenuActionConstants.ACTION_CALENDAR_VIEW));
			assertEquals(true, pressed(fx, MenuActionConstants.ACTION_CALENDAR_VIEW));
			assertEquals(false, pressed(fx, MenuActionConstants.ACTION_GANTT));
			assertEquals(MenuActionConstants.ACTION_CALENDAR_VIEW, fx.frame.getTopViewId());

			// Selecting the view that is already shown keeps it shown.
			HeadlessDocumentFixture.onEdt(() -> fx.frame.activateView(MenuActionConstants.ACTION_CALENDAR_VIEW));
			assertEquals(true, pressed(fx, MenuActionConstants.ACTION_CALENDAR_VIEW));

			HeadlessDocumentFixture.onEdt(() -> fx.frame.activateView(MenuActionConstants.ACTION_GANTT));
			assertEquals(false, pressed(fx, MenuActionConstants.ACTION_CALENDAR_VIEW));
			assertEquals(true, pressed(fx, MenuActionConstants.ACTION_GANTT));
		}
	}

	@Test
	void detailsCheckBoxFollowsTheBottomPane() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			assertEquals(false, pressed(fx, MenuActionConstants.ACTION_DETAILS));
			HeadlessDocumentFixture.onEdt(() -> fx.frame.activateView(MenuActionConstants.ACTION_DETAILS));
			assertEquals(true, pressed(fx, MenuActionConstants.ACTION_DETAILS));
			HeadlessDocumentFixture.onEdt(() -> fx.frame.activateView(MenuActionConstants.ACTION_DETAILS));
			assertEquals(false, pressed(fx, MenuActionConstants.ACTION_DETAILS));
		}
	}

	@Test
	void privacyMaskButtonFollowsTheDocumentsMaskState() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			String id = MenuActionConstants.ACTION_TOGGLE_PRIVACY_MASK;
			assertEquals(false, pressed(fx, id));
			// The mask state belongs to the document; the button only mirrors it.
			assertEquals(true, com.microproject.ui.privacy.PrivacyDisplayMode.toggle(fx.project));
			assertEquals(false, pressed(fx, id));
			HeadlessDocumentFixture.onEdt(fx.frame::syncPrivacyMaskToggle);
			assertEquals(true, pressed(fx, id));

			// Re-activating the document re-reads its state instead of keeping a stale press.
			com.microproject.ui.privacy.PrivacyDisplayMode.toggle(fx.project);
			HeadlessDocumentFixture.onEdt(() -> fx.frame.refreshViewButtons(true));
			assertEquals(false, pressed(fx, id));
		}
	}
}
