/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import java.awt.event.ActionEvent;
import java.util.List;

import javax.swing.Action;
import javax.swing.Icon;

import com.formdev.flatlaf.extras.FlatSVGIcon;

import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.view.IconManager;

/**
 * The views a user can switch to with one click, shared by every surface that offers
 * them outside the ribbon. Which view is active is {@link DocumentFrame#activeViewIds()}.
 */
public final class ViewCatalog {
	/**
	 * @param viewId the value {@link DocumentFrame#activeViewIds()} reports for the view
	 * @param actionId the {@link MenuActionConstants} id of the Action that shows it
	 * @param ribbonCommandId the ribbon command that shows the view
	 * @param iconId the images.properties key of the glyph; all entries share one drawing style
	 * @param textKey the menu bundle key of the view name
	 */
	public record Entry(String viewId, String actionId, String ribbonCommandId, String iconId,
			String textKey) {
		public String name() {
			return MenuManager.getMenuString(textKey);
		}

		/** The glyph, read on every paint so that it follows the theme. */
		public Icon icon(int size, boolean enabled) {
			return new Icon() {
				@Override public void paintIcon(java.awt.Component component, java.awt.Graphics graphics, int x, int y) {
					Icon icon = enabled ? IconManager.getRibbonIcon(iconId, size, size)
							: IconManager.getRibbonIconDisabled(iconId, size, size);
					if (icon != null) icon.paintIcon(component, graphics, x, y);
				}

				@Override public int getIconWidth() {
					return size;
				}

				@Override public int getIconHeight() {
					return size;
				}
			};
		}

		/** The glyph in one colour, for a filled background; {@code ink} is read on every paint. */
		public Icon icon(int size, java.util.function.Supplier<java.awt.Color> ink) {
			FlatSVGIcon icon = new FlatSVGIcon(IconManager.getURL(iconId)).derive(size, size);
			icon.setColorFilter(new FlatSVGIcon.ColorFilter(source -> ink.get()));
			return icon;
		}

		/** The same Action object the ribbon command runs. */
		public Action action(MenuManager menus) {
			return menus.getActionFromId(actionId);
		}

		/** Shows the view in {@code frame}, making it the current document first. */
		public void show(DocumentFrame frame, Object source) {
			GraphicManager manager = frame.getGraphicManager();
			if (manager.getCurrentFrame() != frame)
				manager.setCurrentFrame(frame);
			Action action = action(frame.getMenuManager());
			if (action != null && action.isEnabled())
				action.actionPerformed(new ActionEvent(source, ActionEvent.ACTION_PERFORMED, ribbonCommandId));
		}
	}

	private static final List<Entry> VIEW_BAR = List.of(
		new Entry(MenuActionConstants.ACTION_GANTT, MenuActionConstants.ACTION_GANTT,
			"RibbonGantt", "viewBar.gantt", "RibbonGantt.text"),
		new Entry(MenuActionConstants.ACTION_TRACKING_GANTT, MenuActionConstants.ACTION_TRACKING_GANTT,
			"RibbonTrackingGantt", "view.trackingGantt", "RibbonTrackingGantt.text"),
		new Entry(MenuActionConstants.ACTION_TASK_USAGE_DETAIL, MenuActionConstants.ACTION_TASK_USAGE_DETAIL,
			"RibbonTaskUsageDetail", "viewBar.taskUsage", "RibbonTaskUsageDetail.text"),
		new Entry(MenuActionConstants.ACTION_NETWORK, MenuActionConstants.ACTION_NETWORK,
			"RibbonNetwork", "view.network", "RibbonNetwork.text"),
		new Entry(MenuActionConstants.ACTION_CALENDAR_VIEW, MenuActionConstants.ACTION_CALENDAR_VIEW,
			"RibbonCalendarView", "view.taskCalendar", "RibbonCalendarView.text"),
		new Entry(MenuActionConstants.ACTION_RESOURCES, MenuActionConstants.ACTION_RESOURCES,
			"RibbonResources", "viewBar.resourceSheet", "RibbonResourceViews.text"),
		new Entry(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL, MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL,
			"RibbonResourceUsageDetail", "viewBar.resourceUsage", "RibbonResourceUsageDetail.text"),
		new Entry(MenuActionConstants.ACTION_HISTOGRAM, MenuActionConstants.ACTION_HISTOGRAM,
			"RibbonHistogram", "viewBar.resourceGraph", "ViewBarResourceGraph.text"),
		new Entry(MenuActionConstants.ACTION_DELEGATE_TASKS, MenuActionConstants.ACTION_TEAM_PLANNER,
			"RibbonTeamPlanner", "view.teamPlanner", "RibbonTeamPlanner.text"));

	private static final List<Entry> STATUS_BAR = List.of(
		entry(MenuActionConstants.ACTION_GANTT),
		entry(MenuActionConstants.ACTION_TASK_USAGE_DETAIL),
		entry(MenuActionConstants.ACTION_DELEGATE_TASKS),
		entry(MenuActionConstants.ACTION_RESOURCES),
		new Entry(MenuActionConstants.ACTION_REPORT, MenuActionConstants.ACTION_REPORT,
			"RibbonReport", "statusBar.report", "RibbonReport.text"));

	private static Entry entry(String viewId) {
		return VIEW_BAR.stream().filter(entry -> entry.viewId().equals(viewId)).findFirst().orElseThrow();
	}

	private ViewCatalog() {
	}

	/** The View Bar entries in their fixed order. */
	public static List<Entry> viewBar() {
		return VIEW_BAR;
	}

	/** The views offered at the right end of the status bar, in their fixed order. */
	public static List<Entry> statusBar() {
		return STATUS_BAR;
	}
}
