/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.IllegalComponentStateException;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.Preferences;

import javax.accessibility.AccessibleState;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JFrame;
import javax.swing.JComponent;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.MenuElement;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.application.RecentProjectStore;
import com.microproject.ui.dialog.PreferencesDialogBox;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ribbon.RibbonControlKind;
import com.microproject.ui.menu.ProjectMenuActionMap;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ribbon.CommandId;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiPhysicalRouteAdapter;
import com.microproject.ui.testsupport.InMemoryPreferencesFactory;
import com.microproject.ui.testsupport.RibbonGuiEnvironment;
import com.microproject.ui.shell.MicroProjectShell;
import com.microproject.util.Environment;
import com.microproject.ui.util.FlatUiSupport;

/** Non-headless coverage for a real mouse click on a responsive ribbon tab. */
class RibbonTabGuiAcceptanceTest {
	/** The narrowest main window (#3132). */
	private static final int MINIMUM_WIDTH = com.microproject.ui.frame.MainRibbonFrame.MINIMUM_SIZE.width;
	/** The built-in tabs fit the minimum width; custom tabs do not. These extra tabs stand in for them. */
	private static final Set<String> OVERFLOWING_TABS = Set.of("FormatRibbonTask", "NetworkFormatRibbonTask",
		"CalendarFormatRibbonTask", "TimelineFormatRibbonTask", "TeamPlannerFormatRibbonTask");

	private JFrame frame;
	private boolean previousNewLook;
	private RibbonDisplayMode previousShellDisplayMode;
	private Path recentProjectFixture;

	@BeforeEach
	void configureRibbonEnvironment() {
		previousNewLook = Environment.isNewLook();
		RibbonGuiEnvironment.initialize();
	}

	@AfterEach
	void closeWindow() throws Exception {
		try {
			if (frame != null) {
				SwingUtilities.invokeAndWait(() -> {
					frame.dispose();
					frame = null;
				});
			}
		} finally {
			try {
				if (recentProjectFixture != null) {
					Path fixture = recentProjectFixture;
					try {
						new RecentProjectStore().remove(fixture);
					} finally {
						try {
							Files.deleteIfExists(fixture);
						} finally {
							recentProjectFixture = null;
						}
					}
				}
			} finally {
				try {
					if (previousShellDisplayMode != null) {
						RibbonDisplayPreferences.save(previousShellDisplayMode);
						previousShellDisplayMode = null;
					}
				} finally {
					Environment.setNewLook(previousNewLook);
				}
			}
		}
	}

	@Test
	void directRecentReportsDismissAndReopenWithMouseAndKeyboard() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			frame = fixture.window;
			JPanel host = fixture.window.getRibbonPanel();
			ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
			SwingUtilities.invokeAndWait(() -> {
				ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
				var usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
				frame.setSize(Math.min(1500, usable.width), Math.min(700, usable.height));
			});
			fixture.activateWindow();
			Robot robot = fixture.robot;
			clickRibbonTab(robot, host, "ReportRibbonTask");
			AbstractButton report = findAttachedButtonByCommand(frame, "RibbonReport");
			assertNotNull(report, "Report trigger must be visible to seed the history");
			clickCommand(robot, report);
			GuiAcceptanceSupport.await(() -> com.microproject.ui.menu.MenuActionConstants.ACTION_REPORT
				.equals(fixture.manager.getTopViewId()), "Report did not become the active view");
			clickRibbonTab(robot, host, "ReportRibbonTask");
			AbstractButton trigger = findAttachedButtonByCommand(frame, "RibbonReportRecent");
			assertNotNull(trigger, "direct Recent Reports trigger");
			clickCommand(robot, trigger);
			GuiAcceptanceSupport.await(() -> liveRecentReportsShowing(trigger), "Recent Reports did not open");
			clickCommand(robot, trigger);
			robot.waitForIdle();
			boolean repeatClosed = onEdt(() -> !liveRecentReportsShowing(trigger));
			if (!repeatClosed) {
				pressEscape(robot);
				GuiAcceptanceSupport.await(() -> !liveRecentReportsShowing(trigger), "Esc could not recover from a repeated-click failure");
			}
			clickCommand(robot, trigger);
			GuiAcceptanceSupport.await(() -> liveRecentReportsShowing(trigger), "Recent Reports did not reopen");
			pressEscape(robot);
			GuiAcceptanceSupport.await(() -> !liveRecentReportsShowing(trigger), "Escape did not dismiss Recent Reports");
			assertTrue(onEdt(() -> javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length == 0),
				"Escape must clear the menu's keyboard selection path");
			clickCommand(robot, trigger);
			GuiAcceptanceSupport.await(() -> liveRecentReportsShowing(trigger), "Recent Reports did not reopen after Escape");
			Point outside = onEdt(frame::getLocationOnScreen);
			outside.translate(frame.getWidth() - 40, frame.getHeight() - 120);
			robot.mouseMove(outside.x, outside.y);
			robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.await(() -> !liveRecentReportsShowing(trigger), "outside click did not dismiss Recent Reports");
			assertEquals(com.microproject.ui.menu.MenuActionConstants.ACTION_REPORT, onEdt(fixture.manager::getTopViewId),
				"dismissal must not run a recent report or change the active view");
			assertTrue(repeatClosed, "second click left a visible popup or reopened one");

			// Selecting a real item must close the popup, change the document's view,
			// and allow reopening without reusing a stale reference across ribbon layouts.
			fixture.restoreGanttView();
			clickRibbonTab(robot, host, "ReportRibbonTask");
			AbstractButton mouseTrigger = findAttachedButtonByCommand(frame, "RibbonReportRecent");
			assertNotNull(mouseTrigger);
			clickCommand(robot, mouseTrigger);
			GuiAcceptanceSupport.await(() -> recentState(() -> showingRecentPopup(mouseTrigger) != null),
				"Recent Reports did not reopen from Gantt");
			javax.swing.JMenuItem item = onEdt(() -> recentReportItem(showingRecentPopup(mouseTrigger)));
			assertNotNull(item, "Recent Reports must offer the actual seeded report");
			clickCommand(robot, item);
			GuiAcceptanceSupport.await(() -> recentState(() -> showingRecentPopup(mouseTrigger) == null
				&& "Report".equals(fixture.manager.getTopViewId())), "mouse selection did not close Recent and activate Report");

			fixture.restoreGanttView();
			clickRibbonTab(robot, host, "ReportRibbonTask");
			AbstractButton keyboardTrigger = findAttachedButtonByCommand(frame, "RibbonReportRecent");
			assertNotNull(keyboardTrigger);
			assertTrue(onEdt(keyboardTrigger::isFocusable), "direct Recent Reports has no keyboard focus route");
			for (int step = 0; step < 90 && !onEdt(keyboardTrigger::isFocusOwner); step++) tapRecentKey(robot, KeyEvent.VK_TAB);
			assertTrue(onEdt(keyboardTrigger::isFocusOwner), "physical Tab could not reach Recent Reports");
			tapRecentKey(robot, KeyEvent.VK_SPACE);
			GuiAcceptanceSupport.await(() -> recentState(() -> showingRecentPopup(keyboardTrigger) != null),
				"Space did not open Recent Reports");
			pressEscape(robot);
			GuiAcceptanceSupport.await(() -> recentState(() -> showingRecentPopup(keyboardTrigger) == null
				&& keyboardTrigger.isFocusOwner() && MenuSelectionManager.defaultManager().getSelectedPath().length == 0),
				"Escape did not return focus to the same live Recent Reports opener");
			assertEquals("Gantt", onEdt(fixture.manager::getTopViewId), "Escape must not activate a report");
			tapRecentKey(robot, KeyEvent.VK_SPACE);
			GuiAcceptanceSupport.await(() -> recentState(() -> showingRecentPopup(keyboardTrigger) != null),
				"Space did not reopen after Escape");
			tapRecentKey(robot, KeyEvent.VK_DOWN);
			GuiAcceptanceSupport.await(() -> recentState(() -> java.util.Arrays.asList(MenuSelectionManager.defaultManager().getSelectedPath())
				.contains(recentReportItem(showingRecentPopup(keyboardTrigger)))), "Down did not select the actual report item");
			tapRecentKey(robot, KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> recentState(() -> showingRecentPopup(keyboardTrigger) == null
				&& "Report".equals(fixture.manager.getTopViewId())), "Enter did not close Recent and activate Report");
		}
	}

	private static boolean recentState(java.util.concurrent.Callable<Boolean> read) {
		try { return onEdt(read); } catch (Exception error) { throw new AssertionError(error); }
	}

	private static void tapRecentKey(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	private static JPopupMenu showingRecentPopup(AbstractButton trigger) {
		if (trigger.getClientProperty(RibbonControlPopups.POPUP_PROPERTY) instanceof JPopupMenu popup && popup.isShowing())
			return popup;
		for (var selected : MenuSelectionManager.defaultManager().getSelectedPath())
			if (selected instanceof JPopupMenu popup && popup.isShowing() && popup.getInvoker() == trigger)
				return popup;
		return null;
	}

	private static javax.swing.JMenuItem recentReportItem(JPopupMenu popup) {
		if (popup == null) return null;
		String text = java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("RibbonReport.text");
		for (var component : popup.getComponents())
			if (component instanceof javax.swing.JMenuItem item && text.equals(item.getText())) return item;
		return null;
	}

	/** Exercise the actual split body vs its arrow, then shrink the same ribbon to a command overflow. */
	@Test
	void splitAndCommandDisclosuresDoNotDispatchOnDismissal() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Physical menu gestures need a desktop.");
		RecordingActionMap actions = new RecordingActionMap();
		MenuManager manager = MenuManager.getInstance(actions);
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		show(host, 1200, false);
		javax.swing.JTextField outside = new javax.swing.JTextField();
		SwingUtilities.invokeAndWait(() -> {
			frame.add(outside, BorderLayout.SOUTH);
			frame.validate();
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		// Below about 1000 px the Task groups with split buttons collapse; the View tab still shows some directly.
		String splitTab = onEdt(frame::getWidth) < 1000 ? "ViewRibbonTask" : "TaskRibbonTask";
		clickRibbonTab(robot, host, splitTab);
		// The groups are laid out once more after the tab is shown, so wait for the button itself.
		AbstractButton[] found = new AbstractButton[1];
		GuiAcceptanceSupport.await(() -> {
			try {
				found[0] = onEdt(() -> directSplitButton(host));
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
			return found[0] != null;
		}, splitTab + " must expose a direct split button");
		AbstractButton body = found[0];
		AbstractButton arrow = (AbstractButton) body.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY);
		assertNotNull(arrow, "the split button must have a separate disclosure target");
		JPopupMenu split = (JPopupMenu) body.getClientProperty(RibbonControlPopups.POPUP_PROPERTY);
		String action = manager.getToolBarFactory().getActionStringFromId(body.getActionCommand());
		assertNotNull(action, "the chosen split button must map to a primary command");
		int before = onEdt(() -> actions.count(action));
		checkDisclosure(robot, arrow, body, split);
		assertEquals(before, onEdt(() -> actions.count(action)).intValue(), "disclosure must not execute the primary command");
		com.microproject.ui.testsupport.RibbonGuiSupport.clickSplitPrimary(robot, body);
		GuiAcceptanceSupport.await(() -> actions.count(action) == before + 1, "the split body must still execute the primary command once");
		assertTrue(onEdt(() -> !split.isShowing()), "the split body opened its menu");

		AbstractButton overflow = null;
		for (String tab : List.of("ViewRibbonTask", "TaskRibbonTask")) {
			clickRibbonTab(robot, host, tab);
			for (int width : new int[] {950, 800, 720, 640, 560, 480, 400}) {
				resizeWindow(width);
				robot.waitForIdle();
				overflow = onEdt(() -> UiComponentWalker.flatten(host).stream()
					.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
					.filter(button -> button.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu
						&& !Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY)))
					.filter(this::isInsideTestWindow)
					.filter(button -> button.getVisibleRect().contains(button.getWidth() / 2, button.getHeight() / 2))
					.findFirst().orElse(null));
				if (overflow != null) break;
			}
			if (overflow != null) break;
		}
		assertNotNull(overflow, "did not find a physical command overflow; a collapsed group is not equivalent");
		AbstractButton trigger = overflow;
		onEdt(() -> {
			var group = (RibbonBandPanel) SwingUtilities.getAncestorOfClass(RibbonBandPanel.class, trigger);
			assertNotNull(group);
			var captionRow = ((BorderLayout) group.getLayout()).getLayoutComponent(BorderLayout.SOUTH);
			String caption = captionRow instanceof JLabel label ? label.getText()
				: UiComponentWalker.flatten(captionRow).stream().filter(JLabel.class::isInstance)
					.map(JLabel.class::cast).map(JLabel::getText).filter(t -> t != null && !t.isBlank())
					.findFirst().orElseThrow();
			assertEquals(caption, trigger.getAccessibleContext().getAccessibleName());
			String expected = java.text.MessageFormat.format(UsabilityStrings.text("chrome.ribbonShowGroupCommands"), caption);
			assertEquals(expected, trigger.getAccessibleContext().getAccessibleDescription());
			return null;
		});
		JPopupMenu menu = (JPopupMenu) trigger.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY);
		assertTrue(onEdt(() -> menu.getComponentCount() > 0), "the command overflow must contain real commands");
		checkDisclosure(robot, trigger, trigger, menu);
		clickCommand(robot, trigger);
		GuiAcceptanceSupport.await(menu::isShowing, "command overflow did not reopen after Escape");
		Rectangle field = onEdt(() -> new Rectangle(outside.getLocationOnScreen(), outside.getSize()));
		robot.mouseMove(field.x + 5, field.y + field.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> !menu.isShowing() && outside.isFocusOwner(),
			"outside click must dismiss without stealing the destination's focus");
	}

	private static void checkDisclosure(Robot robot, AbstractButton trigger, AbstractButton anchor, JPopupMenu popup) throws Exception {
		clickCommand(robot, trigger);
		GuiAcceptanceSupport.await(() -> popup.isShowing() && popup.getInvoker() == anchor, "wrong or missing anchored menu");
		clickCommand(robot, trigger);
		robot.waitForIdle();
		assertTrue(onEdt(() -> !popup.isShowing() && MenuSelectionManager.defaultManager().getSelectedPath().length == 0),
			"second click reopened a popup or left the menu path active");
		clickCommand(robot, trigger);
		GuiAcceptanceSupport.await(() -> popup.isShowing() && popup.getInvoker() == anchor, "third click did not reopen the same menu");
		pressEscape(robot);
		GuiAcceptanceSupport.await(() -> !popup.isShowing() && trigger.isFocusOwner(),
			"Escape must return keyboard control to the visible disclosure");
		robot.keyPress(KeyEvent.VK_SPACE);
		robot.keyRelease(KeyEvent.VK_SPACE);
		GuiAcceptanceSupport.await(() -> popup.isShowing() && popup.getInvoker() == anchor,
			"Space must reopen the same disclosure immediately after Escape without clicking");
		pressEscape(robot);
		GuiAcceptanceSupport.await(() -> !popup.isShowing() && trigger.isFocusOwner(), "second keyboard dismissal failed");
	}

	private static void pressEscape(Robot robot) {
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		robot.waitForIdle();
	}

	private static boolean liveRecentReportsShowing(AbstractButton trigger) {
		for (var selected : javax.swing.MenuSelectionManager.defaultManager().getSelectedPath()) {
			if (selected instanceof JPopupMenu popup && popup.isShowing())
				return true;
		}
		return trigger.getClientProperty(RibbonControlPopups.POPUP_PROPERTY) instanceof JPopupMenu popup
			&& popup.isShowing();
	}

	@Test
	void rightClickTabCollapsesAndRestoresRibbonCommands() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		show(host, 1200, false);
		AbstractButton taskTab = findButton(host,
			MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("TaskRibbonTask.title"));
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		rightClick(robot, taskTab);
		JPopupMenu firstPopup = awaitDisplayModePopup();
		clickCommand(robot, firstPopupMenuItem(firstPopup));
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.TABS_ONLY,
			"physical tab popup did not collapse the ribbon");
		assertTrue(taskTab.isShowing(), "tabs-only mode must leave the tab row reachable");
		assertTrue(!ribbon.isCommandSurfaceVisible(), "tabs-only mode left command bands visible");

		rightClick(robot, taskTab);
		JPopupMenu secondPopup = awaitDisplayModePopup();
		clickCommand(robot, firstPopupMenuItem(secondPopup));
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.ALWAYS_SHOW,
			"physical tab popup did not restore the ribbon");
		assertTrue(ribbon.isCommandSurfaceVisible());

		doubleClick(robot, taskTab);
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.TABS_ONLY,
			"physical double-click on a tab did not collapse the ribbon");
		assertTrue(taskTab.isShowing());
		assertTrue(!ribbon.isCommandSurfaceVisible());
		captureVisibleRibbon(robot, "ribbon-double-click-collapsed.png");

		doubleClick(robot, taskTab);
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.ALWAYS_SHOW,
			"physical double-click on a tab did not restore the ribbon");
		assertTrue(ribbon.isCommandSurfaceVisible());
	}

	@Test
	void mouseClickSelectsEveryRibbonTabExactlyOnceAndKeepsTheCommandSurfaceVisible() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		ribbon.setVisibleContextualTabs(Set.of("FormatRibbonTask", "NetworkFormatRibbonTask", "CalendarFormatRibbonTask", "TimelineFormatRibbonTask", "TeamPlannerFormatRibbonTask"));
		show(host);
		List<AbstractButton> tabs = new ArrayList<>();
		for (String tabId : MenuDefinitionSupport.ribbonTaskIds()) {
			String title = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString(tabId + ".title");
			tabs.add(findButton(host, title));
		}
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		for (int index = 0; index < MenuDefinitionSupport.ribbonTaskIds().size(); index++) {
			String tabId = MenuDefinitionSupport.ribbonTaskIds().get(index);
			// Simulate the active view for each contextual tab instead of leaving
			// newer tabs permanently hidden in the isolated ribbon fixture.
			SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(Set.of(tabId)));
			robot.delay(700); // Successive contextual tabs occupy the same screen position.
			AbstractButton tab = clickRibbonTab(robot, host, tabId);
			GuiAcceptanceSupport.await(tab::isSelected, "Robot click did not select ribbon tab " + tab.getText());
			captureVisibleRibbon(robot, "ribbon-tab-" + index + ".png");

			SwingUtilities.invokeAndWait(() -> {
				assertEquals(1, tabs.stream().filter(AbstractButton::isSelected).count(), "exactly one ribbon tab must be selected");
				assertTrue(tab.isSelected());
				assertEquals(FlatUiSupport.tabSelectedForeground(), tab.getForeground());
				Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
				Rectangle hostBounds = null;
				if (host.isShowing()) {
					try {
						hostBounds = new Rectangle(host.getLocationOnScreen(), host.getSize());
					} catch (IllegalComponentStateException ignored) {
						// A native host can stop showing between the visibility check and screen lookup.
					}
				}
				assertTrue(frame.isShowing() && usable.contains(frame.getBounds())
						&& host.isShowing() && hostBounds != null && usable.contains(hostBounds)
						&& host.getHeight() > 100 && host.getHeight() < 250,
					"ribbon must fit the usable viewport and retain its command-surface height after selecting "
						+ tab.getText() + ": frame=" + frame.getBounds()
						+ ", hostShowing=" + host.isShowing()
						+ (host.isShowing() ? ", host=" + hostBounds : ", host=not-showing")
						+ ", usable=" + usable + ", height=" + host.getHeight());
			});
		}
	}

	/**
	 * Wiring-only sweep.  Production command semantics are covered separately by
	 * RibbonExternalCommandGuiAcceptanceTest, which uses a real GraphicManager
	 * instead of this recording ActionMap.
	 */
	@Test
	@org.junit.jupiter.api.Timeout(300)
	void robotClicksEveryStandardRibbonCommandOnce() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Assumptions.assumeTrue(uiScale() <= 1.0d,
			"Direct command sweep requires a full-width desktop; high-DPI layout is covered by the dedicated visual matrix.");
		assertEquals(InMemoryPreferencesFactory.class.getName() + "$MemoryNode",
			Preferences.userRoot().getClass().getName(), "GUI acceptance must use process-local preferences");
		RecentProjectStore recentProjects = new RecentProjectStore();
		recentProjectFixture = Files.createTempFile("microproject-ribbon-recent-", ".mpo");
		recentProjects.recordOpened(recentProjectFixture.toString());
		assertTrue(recentProjects.entries().stream()
			.anyMatch(entry -> entry.path().equals(recentProjectFixture.toAbsolutePath())),
			"the command sweep must register its own recent project");
		RecordingActionMap actions = new RecordingActionMap();
		MenuManager manager = MenuManager.getInstance(actions);
		MainRibbonFrame applicationFrame = new MainRibbonFrame("Ribbon command GUI acceptance", "");
		MicroProjectShell.installRibbonShell(applicationFrame, manager, null);
		frame = applicationFrame;
		JPanel host = applicationFrame.getRibbonPanel();
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		previousShellDisplayMode = ribbon.getRibbonDisplayMode();
		ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
		assertTrue(ribbon.isCommandSurfaceVisible(),
			"the production shell fixture must expose command bands for direct physical routing");
		ribbon.setVisibleContextualTabs(Set.of("FormatRibbonTask"));
		// Use the production Office shell so File commands are exercised in their
		// Backstage host, while document commands remain attached to the ribbon.
		// Use the current desktop work area without changing its resolution. Commands
		// that collapse at this width are dispatched through their responsive group
		// proxies below, so the sweep remains complete on smaller CI desktops.
		SwingUtilities.invokeAndWait(() -> {
			Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			frame.setSize(usable.width, Math.min(700, usable.height));
			frame.setLocation(usable.x, usable.y);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
			frame.toFront();
			frame.requestFocus();
		});
		GuiAcceptanceSupport.await(frame::isShowing, "production ribbon shell did not become visible");

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		EnumSet<CommandId> physicalTaskCommands = EnumSet.noneOf(CommandId.class);
		for (String tabId : MenuDefinitionSupport.ribbonTaskIds()) {
			boolean contextual = isContextualTab(tabId);
			if (contextual) {
				// In this wiring fixture, publish each contextual surface as its view
				// becomes active. Production view-to-tab transitions are covered by
				// the dedicated contextual route journeys.
				SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(Set.of(tabId)));
				robot.delay(700);
			} else {
				SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(Set.of()));
			}
			String title = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString(tabId + ".title");
			if (!"FileRibbonTask".equals(tabId)) {
				assertTrue(findShowingComponent(frame, "officeBackstageOverlay") == null,
					"Backstage unexpectedly covers the ribbon before tab " + tabId);
			}
			AbstractButton tab = findButton(host, title);
			click(robot, tab);
			GuiAcceptanceSupport.await(tab::isSelected, "Robot click did not select ribbon tab " + title);
			SwingUtilities.invokeAndWait(() -> { });
			for (String bandId : MenuDefinitionSupport.ribbonBandIds(tabId)) {
				for (String buttonId : MenuDefinitionSupport.ribbonButtonIds(bandId)) {
					if (!"FileRibbonTask".equals(tabId)) {
						assertTrue(findShowingComponent(frame, "officeBackstageOverlay") == null,
							"Backstage unexpectedly covers " + tabId + " before " + buttonId);
					}
					AbstractButton button;
					if ("FileRibbonTask".equals(tabId)) {
						button = openFileCommandDestination(robot, frame, tab, buttonId);
					} else {
						try {
							GuiAcceptanceSupport.await(() -> hasPhysicalButtonForCommand(frame, buttonId),
								"Selected ribbon tab " + tabId + " did not expose command or responsive group proxy " + buttonId);
						} catch (AssertionError failure) {
							throw new AssertionError(failure.getMessage() + "; "
								+ ribbonCommandDiagnostic(frame, buttonId), failure);
						}
						button = findAttachedButtonByCommand(frame, buttonId);
					}
					AbstractButton proxy = button == null || SwingUtilities.getAncestorOfClass(JPopupMenu.class, button) != null
						? findCollapsedProxyForCommand(frame, buttonId) : null;
					assertTrue(button != null || proxy != null, () -> buttonId + " has no physical route in " + tabId);
					assertTrue(button == null || button.isEnabled(), () -> buttonId + " is disabled in " + bandId);
					exerciseRibbonControl(robot, manager, actions, buttonId, button, proxy,
						physicalTaskCommands, bandId);
					if (!"FileRibbonTask".equals(tabId)) {
						assertTrue(findShowingComponent(frame, "officeBackstageOverlay") == null,
							"Backstage unexpectedly opened after " + tabId + "/" + buttonId);
					}
				}
			}
			if ("FileRibbonTask".equals(tabId)
					&& findShowingComponent(frame, "officeBackstageOverlay") != null) {
				Component back = findShowingComponent(frame, "officeBackstageBack");
				assertTrue(back instanceof AbstractButton,
					"File command sweep left Backstage open without its physical Back control");
				clickCommand(robot, (AbstractButton) back);
				GuiAcceptanceSupport.await(
					() -> findShowingComponent(frame, "officeBackstageOverlay") == null,
					"Backstage remained open after the File command sweep");
			}
		}

		EnumSet<CommandId> expectedRibbonCommands = EnumSet.allOf(CommandId.class);
		expectedRibbonCommands.remove(CommandId.PASTE_INSERT);
		assertTrue(physicalTaskCommands.containsAll(expectedRibbonCommands),
				"every routed CommandId except popup-only PasteInsert must have a physical ribbon click: "
						+ physicalTaskCommands);
	}

	private static boolean isContextualTab(String tabId) {
		var internal = MenuDefinitionSupport.menuInternalBundle();
		return internal.containsKey(tabId + ".contextual")
			&& Boolean.parseBoolean(internal.getString(tabId + ".contextual"));
	}

	/** Exercises a ribbon control according to its declared physical control kind. */
	private static void exerciseRibbonControl(Robot robot, MenuManager manager, RecordingActionMap actions,
		String commandId, AbstractButton button, AbstractButton proxy,
		Set<CommandId> physicalCommands, String bandId) throws Exception {
		if ("RibbonRecentProjects".equals(commandId)) {
			assertTrue(button != null, "Recent Projects must be a direct Open-page location");
			Component backstageRoot = button.getTopLevelAncestor();
			clickCommand(robot, button);
			GuiAcceptanceSupport.await(() -> {
				Component list = findShowingComponent(backstageRoot, "officeBackstageOpenRecentList");
				return list instanceof JList<?> recentList && recentList.isFocusOwner();
			}, "Recent Projects must focus the Open-page list without leaving Backstage");
			assertNotNull(findShowingComponent(backstageRoot, "officeBackstageOverlay"),
				"Recent Projects navigation must keep the same Backstage open");
			return;
		}
		if (proxy != null) {
			JPopupMenu collapsed = (JPopupMenu) proxy.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY);
			if (!collapsed.isVisible()) clickCommand(robot, proxy);
			GuiAcceptanceSupport.await(collapsed::isVisible,
				"responsive group proxy did not open for " + commandId);
			button = findPopupCommand(collapsed, commandId);
			assertTrue(button != null, () -> commandId + " is absent from responsive group " + bandId);
			assertTrue(button.isEnabled(), () -> commandId + " is disabled in responsive popup " + bandId);
		}
		RibbonControlKind kind = button.getClientProperty(RibbonControlPopups.CONTROL_KIND_PROPERTY)
			instanceof RibbonControlKind declared ? declared : RibbonControlKind.BUTTON;
		if (kind.invokesOnClick()) {
			String actionId = manager.getToolBarFactory().getActionStringFromId(commandId);
			assertTrue(actionId != null, () -> commandId + " has no mapped action");
			int before = actions.count(actionId);
			Point clickPoint = kind == RibbonControlKind.SPLIT_BUTTON
				? com.microproject.ui.testsupport.RibbonGuiSupport.clickSplitPrimary(robot, button) : clickCommand(robot, button);
			GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1,
				"Robot click did not dispatch " + commandId + " (" + actionId + ") at " + clickPoint);
			recordPhysicalCommand(physicalCommands, actionId, commandId);
		}
		if (!kind.hasPopup()) return;
		if (proxy != null && !button.isShowing()) {
			JPopupMenu collapsed = (JPopupMenu) proxy.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY);
			clickCommand(robot, proxy);
			GuiAcceptanceSupport.await(collapsed::isVisible, "responsive group did not reopen for " + commandId);
			button = findPopupCommand(collapsed, commandId);
			assertTrue(button != null && button.isShowing(), "responsive command did not reappear: " + commandId);
		}
		JPopupMenu popup = (JPopupMenu) button.getClientProperty(RibbonControlPopups.POPUP_PROPERTY);
		assertTrue(popup != null, () -> commandId + " declares a popup but has none");
		List<String> popupCommands = popupActionCommands(popup, manager);
		if (kind == RibbonControlKind.SPLIT_BUTTON) {
			AbstractButton arrow = (AbstractButton) button.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY);
			assertTrue(arrow != null, () -> commandId + " split button has no physical arrow route");
			clickCommand(robot, arrow);
		} else {
			clickCommand(robot, button);
		}
		GuiAcceptanceSupport.await(popup::isVisible, commandId + " popup did not open");
		if (popupCommands.isEmpty() && RibbonControlPopups.DYNAMIC_ENTRY_COMMANDS.contains(commandId)) {
			assertEquals(0, popup.getComponentCount(), commandId + " empty-state popup should contain no report history entries");
			return;
		}
		assertTrue(!popupCommands.isEmpty(), () -> commandId + " popup has no actionable command items");
		for (String popupCommand : popupCommands) {
			if (!popup.isVisible()) {
				if (proxy != null && !button.isShowing()) {
					JPopupMenu collapsed = (JPopupMenu) proxy.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY);
					clickCommand(robot, proxy);
					GuiAcceptanceSupport.await(collapsed::isVisible, "responsive group did not reopen for " + commandId);
					button = findPopupCommand(collapsed, commandId);
					assertTrue(button != null && button.isShowing(), "responsive command did not reappear: " + commandId);
					popup = (JPopupMenu) button.getClientProperty(RibbonControlPopups.POPUP_PROPERTY);
					assertTrue(popup != null, "responsive command lost its popup: " + commandId);
				}
				if (kind == RibbonControlKind.SPLIT_BUTTON) {
					AbstractButton arrow = (AbstractButton) button.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY);
					assertTrue(arrow.isShowing(), "split arrow not showing: command=" + commandId
						+ ", sourceShowing=" + button.isShowing() + ", sourceParent=" + button.getParent()
						+ ", arrowParent=" + arrow.getParent() + ", proxy=" + proxy
						+ ", selectedPath=" + java.util.Arrays.toString(javax.swing.MenuSelectionManager.defaultManager().getSelectedPath()));
					clickCommand(robot, arrow);
				} else {
					clickCommand(robot, button);
				}
				GuiAcceptanceSupport.await(popup::isVisible, commandId + " popup did not reopen");
			}
			AbstractButton item = findPopupCommand(popup, popupCommand);
			GuiAcceptanceSupport.await(() -> item != null && item.isShowing() && item.isEnabled(),
				commandId + " popup item is not physically actionable: " + popupCommand);
			String actionId = manager.getToolBarFactory().getActionStringFromId(popupCommand);
			int before = actions.count(actionId);
			Point clickPoint = clickCommand(robot, item);
			GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1,
				"Robot popup selection did not dispatch " + popupCommand + " (" + actionId + ") at " + clickPoint);
			if (proxy != null) {
				JPopupMenu collapsed = (JPopupMenu) proxy.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY);
				GuiAcceptanceSupport.await(() -> !collapsed.isVisible(),
					"responsive group did not close after selecting " + popupCommand);
			}
			recordPhysicalCommand(physicalCommands, actionId, popupCommand);
		}
	}

	private static List<String> popupActionCommands(JPopupMenu popup, MenuManager manager) {
		return UiComponentWalker.flatten(popup).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.map(AbstractButton::getActionCommand).filter(command -> command != null && !command.isBlank())
			.filter(command -> manager.getToolBarFactory().getActionStringFromId(command) != null)
			.distinct().toList();
	}

	private static void recordPhysicalCommand(Set<CommandId> physicalCommands, String actionId, String routeId) {
		try {
			physicalCommands.add(CommandId.fromActionId(actionId));
		} catch (RuntimeException ignoredAction) {
			try {
				String route = routeId.replaceFirst("^Ribbon", "");
				physicalCommands.add(CommandId.fromActionId("Insert".equals(route) ? "InsertTask" : route));
			} catch (RuntimeException ignoredRoute) {
				// Ribbon routes outside the stable command catalog still get dispatch assertions.
			}
		}
	}

	@Test
	void highDpiRibbonCommandFamiliesRemainContainedAndNonOverlapping() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for visual matrix coverage.");
		Assumptions.assumeTrue(uiScale() > 1.0d,
			"This visual-matrix case is the high-DPI counterpart of the 100% command sweep.");
		MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		// Keep the window within a normal desktop at 125/150%; commands that do
		// not fit are intentionally represented by the responsive popup route.
		show(host, 1000, false);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		for (String tabId : MenuDefinitionSupport.ribbonTaskIds()) {
			// Each contextual tab is available only while its corresponding view is active.
			SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(
				isContextualTab(tabId) ? Set.of(tabId) : Set.of()));
			if (isContextualTab(tabId)) robot.delay(700);
			AbstractButton tab = clickRibbonTab(robot, host, tabId);
			GuiAcceptanceSupport.await(tab::isSelected, "high-DPI tab was not selected: " + tabId);
			SwingUtilities.invokeAndWait(() -> assertVisibleRibbonControlsFit(host, tab));
			captureVisibleRibbon(robot, "ribbon-high-dpi-" + tabId + ".png", 600);
		}
	}

	/**
	 * #561: Network and Calendar are view-contextual surfaces, not separate
	 * mutation command families.  The contextual tabs must be physically
	 * reachable after the view transition, while their unprovided popup and
	 * shortcut routes must remain absent (rather than silently dispatching a
	 * similarly named legacy action).
	 */
	@Test
	void networkAndCalendarContextualTabsHaveExplicitRouteMatrix() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
			"A desktop session is required for contextual route coverage.");
		MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host
			.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		show(host, 1200, false);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);

		List<String> contextualTabs = List.of("NetworkFormatRibbonTask", "CalendarFormatRibbonTask", "TimelineFormatRibbonTask", "TeamPlannerFormatRibbonTask");
		for (String tabId : contextualTabs) {
			// Simulate the active-view transition: a contextual tab is hidden until
			// the corresponding view publishes its descriptor, then becomes visible.
			SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(Set.of()));
			AbstractButton tab = findButton(host,
				MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString(tabId + ".title"));
			assertTrue(!tab.isShowing(), () -> tabId + " must be absent outside its active view");

			SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(Set.of(tabId)));
			GuiPhysicalRouteAdapter.awaitVisible(tab::isShowing,
				"contextual tab did not become visible after view transition: " + tabId);
			// Successive contextual tabs share one screen position; wait out the double-click interval so the click selects the tab instead of collapsing the ribbon.
			robot.delay(700);
			click(robot, tab);
			GuiAcceptanceSupport.await(tab::isSelected,
				"Robot click did not select contextual tab " + tabId);
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(ribbon.isContextualTabVisible(tabId));
				assertTrue(host.isShowing());
			});

			Set<String> contextualButtons = MenuDefinitionSupport.ribbonButtonIdsForTask(tabId);
			assertTrue(!contextualButtons.isEmpty(), tabId + " must expose a non-empty format surface");
			for (String buttonId : contextualButtons) {
				AbstractButton button = GuiPhysicalRouteAdapter.visibleButton(robot, host, buttonId);
				assertTrue(button.isEnabled(), () -> tabId + " command is unexpectedly disabled: " + buttonId);
				String actionId = manager.getToolBarFactory().getActionStringFromId(buttonId);
				assertTrue(actionId != null && !actionId.isBlank(),
					() -> tabId + " command has no legacy action mapping: " + buttonId);
				// NetworkAction and CalendarViewAction are view selectors on the
				// standard View tab.  They must not leak into contextual format tabs.
				assertTrue(!Set.of("NetworkAction", "CalendarViewAction").contains(actionId),
					() -> tabId + " contextual command leaked a view selector: " + actionId);
			}
			captureVisibleRibbon(robot, "ribbon-contextual-" + tabId + ".png");
		}

		// Explicit absence contract: no contextual tab registers a popup or
		// root-pane shortcut for the view selectors; the standard View route owns
		// those actions.  This prevents duplicate/ambiguous command ownership.
		SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(Set.of()));
		for (String tabId : contextualTabs) {
			AbstractButton tab = findButton(host,
				MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString(tabId + ".title"));
			assertTrue(!tab.isShowing(), () -> tabId + " remained visible after leaving its view");
		}
	}

	@Test
	void narrowRibbonExposesCollapsedCommandsThroughMousePopup() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		RecordingActionMap actions = new RecordingActionMap();
		MenuManager manager = MenuManager.getInstance(actions);
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		ribbon.setVisibleContextualTabs(OVERFLOWING_TABS);
		show(host, MINIMUM_WIDTH, true);

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		AbstractButton tab = findButton(host, MenuDefinitionSupport.menuBundle(Locale.getDefault())
				.getString("TaskRibbonTask.title"));
		click(robot, tab);
		GuiAcceptanceSupport.await(tab::isSelected, "Task ribbon tab was not selected at narrow width");
		SwingUtilities.invokeAndWait(() -> { });

		AbstractButton overflow = UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(this::isInsideTestWindow)
			.filter(button -> button.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu popup
					&& popup.getComponentCount() > 0
					&& Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY))
					&& UiComponentWalker.flatten(popup).stream()
						.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
						.anyMatch(command -> "RibbonPaste".equals(command.getActionCommand())))
			.findFirst()
			.orElseThrow(() -> new AssertionError("narrow ribbon did not expose an overflow popup"));
		JPopupMenu popup = (JPopupMenu) overflow.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY);
		assertEquals("\u25BC", overflow.getText(), "collapsed group must visibly advertise its disclosure menu");
		assertTrue(overflow.getToolTipText() != null && !overflow.getToolTipText().isBlank(),
			"collapsed group must explain that it contains commands");
		assertEquals(overflow.getToolTipText(), overflow.getAccessibleContext().getAccessibleDescription(),
			"screen readers must receive the same group-menu instruction");
		assertTrue(overflow.isFocusable(), "collapsed group must be reachable by keyboard focus");
		assertTrue(overflow.isFocusPainted(), "keyboard focus must have a visible indication");
		SwingUtilities.invokeAndWait(() -> {
			frame.toFront();
			frame.requestFocusInWindow();
			overflow.requestFocusInWindow();
		});
		robot.delay(150);
		GuiAcceptanceSupport.await(overflow::isFocusOwner, "collapsed group did not receive keyboard focus");
		captureVisibleRibbon(robot, "ribbon-task-narrow-focused-proxy.png", 0);
		checkDisclosure(robot, overflow, overflow, popup);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(popup::isShowing, "Enter did not open the focused group menu");
		pressEscape(robot);
		GuiAcceptanceSupport.await(() -> !popup.isShowing() && overflow.isFocusOwner(), "Escape lost group-popup focus after Enter");
		AbstractButton tabOverflow = onEdt(() -> UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_PROPERTY)))
			.filter(this::isInsideTestWindow).findFirst().orElse(null));
		assertNotNull(tabOverflow, "narrow ribbon must expose a separate tab overflow opener");
		clickCommand(robot, overflow);
		GuiAcceptanceSupport.await(popup::isShowing, "collapsed group did not reopen");
		clickCommand(robot, tabOverflow);
		robot.waitForIdle();
		assertTrue(onEdt(() -> !popup.isShowing()
			&& tabOverflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY) instanceof JPopupMenu tabs
			&& tabs.isShowing() && tabs.getInvoker() == tabOverflow),
			"one click on tab overflow must replace the open collapsed group");
		pressEscape(robot);
		clickCommand(robot, overflow);
		GuiAcceptanceSupport.await(popup::isShowing, "group did not reopen after closing the tab menu");
		AbstractButton hiddenCommand = UiComponentWalker.flatten(popup).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> "RibbonPaste".equals(button.getActionCommand()))
			.findFirst()
			.orElseThrow(() -> new AssertionError("collapsed band popup did not retain RibbonPaste"));
		AbstractButton nestedArrow = onEdt(() -> (AbstractButton) hiddenCommand
			.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY));
		assertNotNull(nestedArrow, "responsive Paste must retain its split arrow");
		JPopupMenu nested = onEdt(() -> (JPopupMenu) hiddenCommand
			.getClientProperty(RibbonControlPopups.POPUP_PROPERTY));
		String actionId = manager.getToolBarFactory().getActionStringFromId(hiddenCommand.getActionCommand());
		int before = actions.count(actionId);
		clickCommand(robot, nestedArrow);
		GuiAcceptanceSupport.await(nested::isShowing, "nested arrow must open its submenu");
		clickCommand(robot, nestedArrow);
		robot.waitForIdle();
		assertTrue(onEdt(() -> popup.isShowing() && !nested.isShowing()),
			"second physical nested split arrow click must close only its submenu");
		clickCommand(robot, nestedArrow);
		GuiAcceptanceSupport.await(nested::isShowing, "third nested arrow click must reopen the submenu");
		clickCommand(robot, nestedArrow);
		robot.waitForIdle();
		assertTrue(onEdt(() -> popup.isShowing() && !nested.isShowing()));
		assertEquals(before, onEdt(() -> actions.count(actionId)).intValue(), "nested arrow must not dispatch the split body");
		com.microproject.ui.testsupport.RibbonGuiSupport.clickSplitPrimary(robot, hiddenCommand);
		GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1 && !popup.isShowing(),
			"collapsed Paste must dispatch exactly once and close the enclosing popup");

		for (int attempt = 0; attempt < 4; attempt++) {
			// Put focus on the competing opener through real input. A fast group
			// click must not let the nested Escape restore that unrelated opener.
			clickCommand(robot, tabOverflow);
			GuiAcceptanceSupport.await(() -> tabOverflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY)
				instanceof JPopupMenu tabs && tabs.isShowing(), "tab overflow did not open in the nested Escape control");
			pressEscape(robot);
			GuiAcceptanceSupport.await(tabOverflow::isFocusOwner, "tab overflow did not own the preceding focus");
			Point groupCenter = onEdt(overflow::getLocationOnScreen);
			groupCenter.translate(overflow.getWidth() / 2, overflow.getHeight() / 2);
			robot.mouseMove(groupCenter.x, groupCenter.y);
			int delay = robot.getAutoDelay();
			robot.setAutoDelay(0);
			try {
				robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
				robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			} finally {
				robot.setAutoDelay(delay);
			}
			GuiAcceptanceSupport.await(() -> popup.isShowing() && nestedArrow.isShowing(), "fast group click did not open");
			clickCommand(robot, nestedArrow);
			GuiAcceptanceSupport.await(nested::isShowing, "nested Paste menu did not open after fast group click");
			pressEscape(robot);
			GuiAcceptanceSupport.await(() -> !nested.isShowing() && !popup.isShowing() && overflow.isFocusOwner(),
				"nested Escape did not restore the live group opener");
			robot.keyPress(KeyEvent.VK_SPACE);
			robot.keyRelease(KeyEvent.VK_SPACE);
			GuiAcceptanceSupport.await(() -> popup.isShowing()
				&& tabOverflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY)
					instanceof JPopupMenu tabs && !tabs.isShowing(), "Space reopened the wrong ribbon menu");
			assertEquals(before + 1, onEdt(() -> actions.count(actionId)).intValue(),
				"nested menu opener or Escape/Space dispatched Paste");
			pressEscape(robot);
		}
		for (boolean secondClick : new boolean[] {true, false}) {
			// A busy UI may queue two real inputs before a native focus transfer is delivered.
			clickCommand(robot, tabOverflow);
			GuiAcceptanceSupport.await(() -> tabOverflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY)
				instanceof JPopupMenu tabs && tabs.isShowing(), "previous tab opener did not open");
			pressEscape(robot);
			GuiAcceptanceSupport.await(tabOverflow::isFocusOwner, "competing opener did not have focus");
			Point center = onEdt(() -> {
				Point p = overflow.getLocationOnScreen();
				p.translate(overflow.getWidth() / 2, overflow.getHeight() / 2);
				return p;
			});
			robot.mouseMove(center.x, center.y);
			enqueueGroupGesture(robot, secondClick);
			// A visible popup canceled by a mouse press may leave Swing focus on the root.
			// Wait for the old tab to actually lose focus, not for a particular new owner.
			GuiAcceptanceSupport.await(() -> !tabOverflow.isFocusOwner() && !popup.isShowing(),
				secondClick ? "second click on a pending group opening must close it" : "Escape left a delayed group popup");
			// A consumed release must not swallow a later separate click.
			clickCommand(robot, overflow);
			GuiAcceptanceSupport.await(popup::isShowing, "next distinct click did not reopen the group");
			pressEscape(robot);
			assertEquals(before + 1, onEdt(() -> actions.count(actionId)).intValue(), "disclosure dispatched Paste");
		}
	}

	/** The Robot still sends native input. Only the EDT is held until both gestures have been sent. */
	private static void enqueueGroupGesture(Robot robot, boolean secondClick) throws Exception {
		var held = new java.util.concurrent.CountDownLatch(1);
		var sent = new java.util.concurrent.CountDownLatch(1);
		SwingUtilities.invokeLater(() -> {
			held.countDown();
			try {
				if (!sent.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("Robot did not send gestures");
			} catch (InterruptedException error) { Thread.currentThread().interrupt(); }
		});
		int delay = robot.getAutoDelay();
		boolean autoWait = robot.isAutoWaitForIdle();
		try {
			assertTrue(held.await(5, java.util.concurrent.TimeUnit.SECONDS), "could not hold EDT for pending gesture");
			robot.setAutoWaitForIdle(false);
			robot.setAutoDelay(0);
			robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			if (secondClick) {
				robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
				robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			} else {
				robot.keyPress(KeyEvent.VK_ESCAPE);
				robot.keyRelease(KeyEvent.VK_ESCAPE);
			}
			java.awt.Toolkit.getDefaultToolkit().sync();
		} finally {
			sent.countDown();
			robot.setAutoDelay(delay);
			robot.setAutoWaitForIdle(autoWait);
		}
		robot.waitForIdle();
	}

	/** A native resize that arrives while the pointer is on the way replaces the group button (#2962). */
	@Test
	void collapsedGroupOpensWhenALateResizeRebuildsItsButton() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		JPanel host = MenuManager.getInstance(new RecordingActionMap()).createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		show(host, MINIMUM_WIDTH + 20, true);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		AbstractButton tab = findButton(host, MenuDefinitionSupport.menuBundle(Locale.getDefault())
			.getString("TaskRibbonTask.title"));
		click(robot, tab);
		GuiAcceptanceSupport.await(tab::isSelected, "Task ribbon tab was not selected");
		AbstractButton before = findCollapsedProxyForCommand(host, "RibbonPaste");
		assertNotNull(before, "Paste must be in a collapsed group at this width");

		onEdt(() -> {
			before.addMouseListener(new java.awt.event.MouseAdapter() {
				@Override
				public void mouseEntered(java.awt.event.MouseEvent event) {
					before.removeMouseListener(this);
					frame.setSize(frame.getWidth() - 20, frame.getHeight());
				}
			});
			return null;
		});
		AbstractButton paste = com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot, host, "RibbonPaste");

		assertTrue(before != findCollapsedProxyForCommand(host, "RibbonPaste"), "the resize must have replaced the group button");
		assertTrue(paste.isShowing(), "the group must open from the button that is on screen now");
	}

	@Test
	void resizingWindowCollapsesOnlyNecessaryCommandsAndKeepsThemReachable() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		RecordingActionMap actions = new RecordingActionMap();
		MenuManager manager = MenuManager.getInstance(actions);
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		ribbon.setVisibleContextualTabs(Set.of("FormatRibbonTask"));
		show(host, 1920, true);

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		AbstractButton tab = findButton(host, MenuDefinitionSupport.menuBundle(Locale.getDefault())
			.getString("TaskRibbonTask.title"));
		click(robot, tab);
		GuiAcceptanceSupport.await(tab::isSelected, "Task ribbon tab was not selected at wide window width");
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> hasPhysicalButtonForCommand(host, "RibbonPaste"),
			"Task commands did not replace the previous tab after physical selection");
		AbstractButton widePaste = findAttachedButtonByCommand(host, "RibbonPaste");
		int initialWindowWidth = frame.getWidth();
		int initialRibbonWidth = ribbon.getWidth();
		boolean initialPasteVisible = widePaste != null && widePaste.isShowing();
		// Which groups fit depends on the label widths of the language. The Clipboard group gives way
		// before the groups with the primary task commands (#2690), so it may be direct only while they are.
		assertTrue(initialPasteVisible || findCollapsedProxyForCommand(host, "RibbonPaste") != null,
			"Paste must remain directly visible or reachable through a collapsed group at initial ribbon width "
				+ initialRibbonWidth);
		for (String primary : List.of("RibbonInsert", "RibbonLink", "RibbonTaskInformation"))
			assertTrue(!initialPasteVisible || hasAttachedButtonByCommand(host, primary),
				primary + " left the ribbon before Paste: ribbon=" + initialRibbonWidth);
		if (frame.getWidth() >= 1200)
			assertTrue(hasAttachedButtonByCommand(host, "RibbonInsert"),
				"Insert should be directly visible when the fixture has at least 1200 pixels: ribbon=" + initialRibbonWidth);
		int wideProxyCount = visibleGroupProxyCount(host);
		captureVisibleRibbon(robot, "ribbon-task-wide-1200.png", 0);

		resizeWindow(760);
		GuiAcceptanceSupport.await(() -> ribbon.getWidth() < 1000,
			"ribbon did not receive the medium window resize");
		int mediumProxyCount = visibleGroupProxyCount(host);
		assertTrue(mediumProxyCount >= wideProxyCount,
			"reducing window width must not expand command groups: wide=" + wideProxyCount
				+ " medium=" + mediumProxyCount);
		captureVisibleRibbon(robot, "ribbon-task-medium-760.png", 0);

		resizeWindow(MINIMUM_WIDTH);
		GuiAcceptanceSupport.await(() -> ribbon.getWidth() <= MINIMUM_WIDTH,
			"ribbon did not receive the narrow window resize");
		int narrowProxyCount = visibleGroupProxyCount(host);
		assertTrue((initialPasteVisible ? narrowProxyCount > wideProxyCount : narrowProxyCount >= mediumProxyCount)
				&& narrowProxyCount > 0,
			"narrowing the window must keep command groups collapsed and reachable: medium=" + mediumProxyCount
				+ " narrow=" + narrowProxyCount + " initialWidth=" + initialRibbonWidth);
		captureVisibleRibbon(robot, "ribbon-task-narrow-640.png", 0);

		AbstractButton pasteOverflow = UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> button.isShowing()
				&& Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY))
				&& button.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu popup
				&& UiComponentWalker.flatten(popup).stream().filter(AbstractButton.class::isInstance)
					.map(AbstractButton.class::cast).anyMatch(command -> "RibbonPaste".equals(command.getActionCommand())))
			.findFirst().orElseThrow(() -> new AssertionError(
				"Paste must remain reachable through its collapsed group at narrow width"));
		JPopupMenu popup = (JPopupMenu) pasteOverflow.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY);
		clickCommand(robot, pasteOverflow);
		GuiAcceptanceSupport.await(popup::isVisible, "narrow group overflow popup did not open");
		AbstractButton paste = UiComponentWalker.flatten(popup).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> "RibbonPaste".equals(button.getActionCommand()))
			.findFirst().orElseThrow(() -> new AssertionError("Paste was lost during responsive collapse"));
		String actionId = manager.getToolBarFactory().getActionStringFromId("RibbonPaste");
		int before = actions.count(actionId);
		clickCommand(robot, paste);
		GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1,
			"Paste did not dispatch after resizing into the collapsed layout");
		resizeWindow(initialWindowWidth);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> ribbon.getWidth() == initialRibbonWidth
				&& visibleGroupProxyCount(host) == wideProxyCount
				&& hasAttachedButtonByCommand(host, "RibbonPaste") == initialPasteVisible,
			"restoring the original width must restore the Clipboard group and the original number of collapsed groups");
		// A narrow physical monitor must not turn the wide assertion into a skip. Give the
		// actual Task ribbon a deliberately oversized logical canvas; only its left edge
		// (where Paste lives) needs to be on screen. This is not a desktop DPI threshold.
		final int referenceWidth = 8192;
		SwingUtilities.invokeAndWait(() -> {
			frame.getContentPane().remove(host);
			JPanel canvas = new JPanel(new BorderLayout());
			canvas.setPreferredSize(new Dimension(referenceWidth, host.getHeight()));
			canvas.add(host, BorderLayout.CENTER);
			JScrollPane viewport = new JScrollPane(canvas);
			frame.add(viewport, BorderLayout.CENTER);
			frame.validate();
		});
		GuiAcceptanceSupport.await(() -> ribbon.getWidth() >= referenceWidth - 64
				&& visibleGroupProxyCount(host) == 0 && hasAttachedButtonByCommand(host, "RibbonPaste"),
			"spacious reference layout must expand every group and expose Paste directly");
		AbstractButton directPaste = findAttachedButtonByCommand(host, "RibbonPaste");
		int beforeDirect = actions.count(actionId);
		clickCommand(robot, directPaste);
		GuiAcceptanceSupport.await(() -> actions.count(actionId) == beforeDirect + 1,
			"direct Paste in expanded Clipboard must dispatch once");
	}

	@Test
	void fileTabOpensBackstageAboveTheWorkspaceAndRestoresTheRibbon() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI coverage.");
		RecordingActionMap actions = new RecordingActionMap();
		MenuManager manager = MenuManager.getInstance(actions);
		MainRibbonFrame mainFrame = new MainRibbonFrame("Ribbon startup", null);
		frame = mainFrame;
		MicroProjectShell.installRibbonShell(mainFrame, manager, null);
		JPanel host = mainFrame.getRibbonPanel();
		SwingUtilities.invokeAndWait(() -> {
			frame.setSize(1100, 700);
			frame.setLocation(0, 0);
			frame.setVisible(true);
		});
		String taskTitle = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("TaskRibbonTask.title");
		click(new com.microproject.ui.testsupport.GuiRobot(), findButton(host, taskTitle));
		String fileTitle = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("FileRibbonTask.title");
		AbstractButton fileTab = findButton(host, fileTitle);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		click(robot, fileTab);
		GuiAcceptanceSupport.await(() -> namedComponent(frame.getRootPane(), "officeBackstageOverlay") != null,
			"File tab did not open the full-window Backstage surface");
		SwingUtilities.invokeAndWait(() -> {
			JComponent backstage = (JComponent)namedComponent(frame.getRootPane(), "officeBackstageView");
			assertTrue(backstage != null && backstage.isShowing(), "Backstage view is not visible over the workspace");
			assertTrue(namedComponent(backstage, "officeBackstageNavigation") != null, "Backstage navigation pane is missing");
			assertTrue(namedComponent(backstage, "officeBackstageDetails") != null, "Backstage detail pane is missing");
			assertTrue(namedComponent(backstage, "officeBackstageNav-share") == null, "Unsupported Share destination must not be exposed");
			assertTrue(namedComponent(backstage, "officeBackstageNav-home") != null, "Home destination is missing");
			assertTrue(((AbstractButton) namedComponent(backstage, "officeBackstageNav-home")).isSelected(),
				"Opening Backstage must select Home first");
			assertTrue(namedComponent(backstage, "officeBackstagePage-home") != null, "Home page is not rendered first");
			assertTrue(namedComponent(backstage, "officeBackstageNav-info") != null, "Project Info destination is missing");
			assertTrue(namedComponent(backstage, "officeBackstageNav-options") != null, "Options destination is missing");
			AbstractButton account = (AbstractButton) namedComponent(backstage, "officeBackstageNav-account");
			assertTrue(account != null && account.isShowing(),
				"Account destination must exist as a product-information page without a sign-in service");
			AbstractButton newProject = (AbstractButton)namedComponent(backstage, "officeBackstageCommand-RibbonNewProject");
			assertTrue(newProject != null && newProject.isShowing(), "New must be available in Backstage details");
			assertTrue(newProject.isEnabled(), "New must be enabled on the File ribbon without a document");
			// Issue #1115: Back on top, the Microsoft Project destination order, Options pinned to the bottom.
			JComponent navigation = (JComponent)namedComponent(backstage, "officeBackstageNavigation");
			assertEquals(com.microproject.ui.theme.MicroProjectTheme.tokens().backstageNavigationBackground(),
				navigation.getBackground(), "Backstage navigation must use the theme's accent navigation colour");
			// On a short screen the destination list scrolls between Back and the pinned Options entry,
			// so the order is checked inside the list and Options must sit below the list's visible area.
			Component destinationList = namedComponent(backstage, "officeBackstageDestinations");
			Component destinationScroll = namedComponent(backstage, "officeBackstageDestinationScroll");
			assertTrue(destinationList != null && destinationScroll != null, "Backstage destination list is missing");
			assertTrue(namedComponent(backstage, "officeBackstageBack").getLocationOnScreen().y
				< destinationScroll.getLocationOnScreen().y, "Back must sit above the Backstage destinations");
			int previousY = Integer.MIN_VALUE;
			for (String page : new String[] { "home", "new", "open", "info", "save", "saveAs", "print", "export", "close", "account" }) {
				Component destination = namedComponent(backstage, "officeBackstageNav-" + page);
				assertTrue(destination != null && destination.isShowing(), "Backstage destination is not visible: " + page);
				assertTrue(SwingUtilities.isDescendingFrom(destination, destinationList),
					"Backstage destination must be in the destination list: " + page);
				int y = SwingUtilities.convertPoint(destination, 0, 0, destinationList).y;
				assertTrue(y > previousY, "Backstage destination is out of order: " + page);
				previousY = y;
			}
			Component options = namedComponent(backstage, "officeBackstageNav-options");
			assertTrue(options != null && options.isShowing(), "Backstage destination is not visible: options");
			assertTrue(options.getLocationOnScreen().y
				>= destinationScroll.getLocationOnScreen().y + destinationScroll.getHeight(),
				"Options must be pinned below the Backstage destination list");
			int navigationBottom = navigation.getLocationOnScreen().y + navigation.getHeight();
			assertTrue(navigationBottom - (options.getLocationOnScreen().y + options.getHeight()) <= 16,
				"Options must be pinned to the bottom of the Backstage navigation");
			namedComponent(backstage, "officeBackstageNav-new").requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(() -> namedComponent(frame.getRootPane(), "officeBackstageNav-new").isFocusOwner(),
			"Backstage New destination did not take focus");
		robot.keyPress(KeyEvent.VK_DOWN);
		robot.keyRelease(KeyEvent.VK_DOWN);
		GuiAcceptanceSupport.await(() -> namedComponent(frame.getRootPane(), "officeBackstageNav-open").isFocusOwner(),
			"Down did not move focus to the next Backstage destination");
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(
			() -> namedComponent(frame.getRootPane(), "officeBackstageCommand-RibbonOpenProject") != null,
			"Enter did not open the focused Backstage destination");
		robot.keyPress(KeyEvent.VK_UP);
		robot.keyRelease(KeyEvent.VK_UP);
		GuiAcceptanceSupport.await(() -> namedComponent(frame.getRootPane(), "officeBackstageNav-new").isFocusOwner(),
			"Up did not move focus to the previous Backstage destination");
		captureVisibleRibbon(robot, "ribbon-file-backstage-open.png");
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> namedComponent(frame.getRootPane(), "officeBackstageOverlay") == null,
			"Escape did not dismiss Backstage");
		AbstractButton restoredTaskAfterEscape = findButton(host, taskTitle);
		assertTrue(restoredTaskAfterEscape.isSelected(), "Escape did not restore the previous ribbon tab");
		GuiAcceptanceSupport.await(restoredTaskAfterEscape::isFocusOwner,
			"Escape did not return keyboard focus to the previously active ribbon tab; focus owner="
				+ java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
		click(robot, findButton(host, fileTitle));
		GuiAcceptanceSupport.await(() -> namedComponent(frame.getRootPane(), "officeBackstageOverlay") != null,
			"File tab did not reopen Backstage after Escape");
		clickCommand(robot, (AbstractButton)namedComponent(frame.getRootPane(), "officeBackstageNav-open"));
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(namedComponent(frame.getRootPane(), "officeBackstageCommand-RibbonOpenProject") != null,
				"Open destination omitted the existing Open command");
			assertTrue(namedComponent(frame.getRootPane(), "officeBackstageCommand-RibbonRecentProjects") != null,
				"Open destination omitted Recent Projects");
		});
		clickCommand(robot, (AbstractButton)namedComponent(frame.getRootPane(), "officeBackstageNav-info"));
		assertTrue(namedComponent(frame.getRootPane(), "officeBackstageCommand-RibbonBackstageProjectInformation") != null,
			"Info destination omitted the existing Project Information action");
		captureVisibleRibbon(robot, "ribbon-file-backstage-info.png");
		clickCommand(robot, (AbstractButton)namedComponent(frame.getRootPane(), "officeBackstageNav-options"));
		assertTrue(namedComponent(frame.getRootPane(), "officeBackstageCommand-RibbonBackstageOptions") != null,
			"Options destination omitted the existing General Options action");
		captureVisibleRibbon(robot, "ribbon-file-backstage-options.png");
		clickCommand(robot, (AbstractButton)namedComponent(frame.getRootPane(), "officeBackstageNav-account"));
		JComponent accountPage = (JComponent) namedComponent(frame.getRootPane(), "officeBackstageAccountPage");
		assertTrue(accountPage != null && accountPage.isShowing(),
			"Account page must render product information without a sign-in service");
		assertTrue(namedComponent(frame.getRootPane(), "officeBackstageAccountTheme") instanceof javax.swing.JComboBox<?> theme
			&& theme.getItemCount() == 2, "Account must expose the light/dark theme selector");
		StringBuilder accountText = new StringBuilder();
		for (Component component : UiComponentWalker.flatten(accountPage)) {
			if (component instanceof JLabel label && label.getText() != null) accountText.append(label.getText()).append(' ');
			if (component instanceof AbstractButton button && button.getText() != null) accountText.append(button.getText()).append(' ');
		}
		String accountCopy = accountText.toString().toLowerCase(Locale.ROOT);
		assertTrue(!accountCopy.contains("sign in") && !accountCopy.contains("microsoft 365")
			&& !accountCopy.contains("connected"), "Account must not offer sign-in or connected services: " + accountCopy);
		captureVisibleRibbon(robot, "ribbon-file-backstage-account.png");
		// A one-line control (combo box, field, spinner, button) placed in a stretching layout grows to fill the
		// page, as the Account theme selector once did; every Backstage page must keep them near their natural height.
		for (String page : new String[] { "home", "new", "open", "info", "saveAs", "print", "export", "options", "account" }) {
			clickCommand(robot, (AbstractButton)namedComponent(frame.getRootPane(), "officeBackstageNav-" + page));
			SwingUtilities.invokeAndWait(() -> assertBackstageControlsKeepNaturalHeight(
				(JComponent)namedComponent(frame.getRootPane(), "officeBackstageDetails"), page));
		}
		clickCommand(robot, (AbstractButton)namedComponent(frame.getRootPane(), "officeBackstageNav-new"));
		String actionId = manager.getToolBarFactory().getActionStringFromId("RibbonNewProject");
		int before = actions.count(actionId);
		clickCommand(robot, (AbstractButton)namedComponent(frame.getRootPane(), "officeBackstageCommand-RibbonNewProject"));
		GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1,
			"Robot click did not dispatch RibbonNewProject from Backstage");
		GuiAcceptanceSupport.await(() -> namedComponent(frame.getRootPane(), "officeBackstageOverlay") == null,
			"Backstage remained open after invoking a command");
		AbstractButton restoredTask = findButton(host, taskTitle);
		assertTrue(restoredTask.isSelected(), "Closing Backstage did not restore the previously selected ribbon tab");
		captureVisibleRibbon(robot, "ribbon-file-backstage.png");
	}

	@Test
	void backstageClosesBeforeTheOptionsCommandOpensItsModalDialog() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI coverage.");
		ModalCommandActionMap actions = new ModalCommandActionMap();
		MenuManager manager = MenuManager.getInstance(actions);
		actions.modalActionId = manager.getToolBarFactory().getActionStringFromId("RibbonBackstageOptions");
		MainRibbonFrame mainFrame = new MainRibbonFrame("Backstage modal ordering", null);
		frame = mainFrame;
		MicroProjectShell.installRibbonShell(mainFrame, manager, null);
		JPanel host = mainFrame.getRibbonPanel();
		SwingUtilities.invokeAndWait(() -> {
			frame.setSize(1100, 700);
			frame.setLocation(0, 0);
			frame.setVisible(true);
		});
		String taskTitle = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("TaskRibbonTask.title");
		String fileTitle = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("FileRibbonTask.title");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		click(robot, findButton(host, taskTitle));
		click(robot, findButton(host, fileTitle));
		GuiAcceptanceSupport.await(() -> findShowingComponent(frame.getRootPane(), "officeBackstageOverlay") != null
			&& findShowingComponent(frame.getRootPane(), "officeBackstageNav-options") instanceof AbstractButton,
			"File tab did not open Backstage");
		clickCommand(robot, (AbstractButton)findShowingComponent(frame.getRootPane(), "officeBackstageNav-options"));
		AbstractButton options = (AbstractButton)namedComponent(frame.getRootPane(), "officeBackstageCommand-RibbonBackstageOptions");
		assertTrue(options != null, "Options destination omitted the General Options action");
		int before = actions.count(actions.modalActionId);
		clickCommand(robot, options);
		GuiAcceptanceSupport.await(() -> actions.modalOpened.get(),
			"The Options command did not open its modal dialog");
		assertEquals(Boolean.FALSE, actions.overlayPresentWhenModalOpened.get(),
			"Backstage must already be closed when the command's modal dialog becomes visible");
		assertEquals(before + 1, actions.count(actions.modalActionId),
			"The Options command must run exactly once");
		GuiAcceptanceSupport.await(() -> namedComponent(frame.getRootPane(), "officeBackstageOverlay") == null,
			"Backstage remained open after invoking a command");
		AbstractButton restoredTask = findButton(host, taskTitle);
		assertTrue(restoredTask.isSelected(), "Closing Backstage did not restore the previously selected ribbon tab");
		GuiAcceptanceSupport.await(restoredTask::isFocusOwner,
			"Focus did not return to the previously active ribbon tab after the modal command");
	}

	@Test
	void applyingPreferencesPreservesRibbonSurfaceAndTaskTableInteraction() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI coverage.");
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			frame = fixture.window;
			Robot robot = fixture.robot;
			JPanel host = fixture.window.getRibbonPanel();
			String taskTitle = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("TaskRibbonTask.title");
			fixture.activateWindow();
			click(robot, findButton(host, taskTitle));
			GuiAcceptanceSupport.await(() -> findButton(host, taskTitle).isSelected(),
				"The Task ribbon tab was not active before opening preferences");
			fixture.clickRow(1);
			int beforeHeight = host.getHeight();
			GlobalPreferences prefs = new GlobalPreferences();
			SwingUtilities.invokeLater(() -> PreferencesDialogBox.showDialog(null, prefs));
			java.util.concurrent.atomic.AtomicReference<PreferencesDialogBox> dialogRef = new java.util.concurrent.atomic.AtomicReference<>();
			GuiAcceptanceSupport.await(() -> {
				for (Window window : Window.getWindows())
					if (window instanceof PreferencesDialogBox && window.isShowing()) {
						dialogRef.set((PreferencesDialogBox) window);
						return true;
					}
				return false;
			}, "Preferences dialog did not open");
			PreferencesDialogBox dialog = dialogRef.get();
			SwingUtilities.invokeAndWait(() -> {
				dialog.setAlwaysOnTop(true);
				dialog.toFront();
				dialog.requestFocus();
			});
			robot.waitForIdle();
			AbstractButton apply = UiComponentWalker.flatten(dialog).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> UsabilityStrings.text("preferences.apply").equals(button.getText()))
				.findFirst().orElse(null);
			assertTrue(apply != null, "Preferences dialog did not expose its Apply button");
			Point[] applyCenter = new Point[1];
			SwingUtilities.invokeAndWait(() -> {
				Point location = apply.getLocationOnScreen();
				applyCenter[0] = new Point(location.x + apply.getWidth() / 2, location.y + apply.getHeight() / 2);
			});
			robot.mouseMove(applyCenter[0].x, applyCenter[0].y);
			robot.waitForIdle();
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.await(() -> !dialog.isVisible(), "Preferences dialog did not close after Apply");
			robot.waitForIdle();

			assertTrue(namedComponent(frame.getRootPane(), "officeBackstageOverlay") == null,
				"Applying preferences left the Backstage overlay on the frame");
			assertTrue(findButton(host, taskTitle).isSelected(),
				"Applying preferences did not preserve the selected ribbon tab");
			GuiAcceptanceSupport.await(() -> host.getHeight() == beforeHeight,
				"Applying preferences changed the ribbon height from " + beforeHeight + " to " + host.getHeight());
			fixture.clickRow(2);
			assertEquals(2, fixture.activeSheet().getSelectedRow(),
				"Applying preferences left the task table unresponsive to a physical row click");
			captureVisibleRibbon(robot, "preferences-apply-preserved-ribbon.png");
		}
	}

	/** Issue #1119: PDF export belongs to Export, not Print, and stays physically runnable there. */
	@Test
	void exportPageDispatchesPdfAndPrintPageOmitsPdf() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(),
				"A desktop session is required for Backstage page coverage.");
		RecordingActionMap actions = new RecordingActionMap();
		MenuManager manager = MenuManager.getInstance(actions);
		MainRibbonFrame applicationFrame = new MainRibbonFrame("Backstage export page", "");
		MicroProjectShell.installRibbonShell(applicationFrame, manager, null);
		frame = applicationFrame;
		JPanel host = applicationFrame.getRibbonPanel();
		SwingUtilities.invokeAndWait(() -> {
			frame.setSize(1100, 700);
			frame.setLocation(0, 0);
			frame.setVisible(true);
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		String fileTitle = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("FileRibbonTask.title");

		click(robot, findButton(host, fileTitle));
		GuiAcceptanceSupport.await(() -> findShowingComponent(frame, "officeBackstageOverlay") != null,
				"File tab did not open Backstage");
		clickCommand(robot, (AbstractButton) findShowingComponent(frame, "officeBackstageNav-export"));
		GuiAcceptanceSupport.await(() -> findShowingComponent(frame, "officeBackstageExportPage") != null,
				"Export page did not open");
		robot.waitForIdle();
		captureVisibleRibbon(robot, "ribbon-file-backstage-export.png");
		AbstractButton pdf = (AbstractButton) findShowingComponent(frame, "officeBackstageCommand-RibbonPDF");
		assertTrue(pdf != null && pdf.isEnabled(), "Export page must expose an enabled PDF export command");
		String actionId = manager.getToolBarFactory().getActionStringFromId("RibbonPDF");
		int before = actions.count(actionId);
		clickCommand(robot, pdf);
		GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1,
				"Robot click did not dispatch PDF export from the Export page");
		GuiAcceptanceSupport.await(() -> findShowingComponent(frame, "officeBackstageOverlay") == null,
				"Backstage stayed open after PDF export");

		click(robot, findButton(host, fileTitle));
		GuiAcceptanceSupport.await(() -> findShowingComponent(frame, "officeBackstageOverlay") != null,
				"File tab did not reopen Backstage");
		clickCommand(robot, (AbstractButton) findShowingComponent(frame, "officeBackstageNav-saveAs"));
		GuiAcceptanceSupport.await(() -> findShowingComponent(frame, "officeBackstageSaveAsPage") != null,
				"Save As page did not open");
		robot.waitForIdle();
		captureVisibleRibbon(robot, "ribbon-file-backstage-saveas.png");
		clickCommand(robot, (AbstractButton) findShowingComponent(frame, "officeBackstageNav-print"));
		GuiAcceptanceSupport.await(() -> findShowingComponent(frame, "officeBackstagePrintPage") != null,
				"Print page did not open");
		assertTrue(findShowingComponent(frame, "officeBackstageCommand-RibbonPDF") == null,
				"Print page must not show PDF export after it moved to Export");
		robot.waitForIdle();
		captureVisibleRibbon(robot, "ribbon-file-backstage-print-no-pdf.png");
	}

	private static Component namedComponent(Component root, String name) {
		if (name.equals(root.getName())) return root;
		if (root instanceof Container container) {
			for (Component child : container.getComponents()) {
				Component found = namedComponent(child, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static void assertBackstageControlsKeepNaturalHeight(JComponent details, String page) {
		assertTrue(details != null && details.isShowing(), "Backstage details are not showing for " + page);
		for (Component component : UiComponentWalker.flatten(details)) {
			if (!component.isShowing()) continue;
			if (!(component instanceof javax.swing.JComboBox<?> || component instanceof javax.swing.JSpinner
					|| component instanceof javax.swing.JTextField || component instanceof AbstractButton)) continue;
			int natural = component.getPreferredSize().height;
			assertTrue(component.getHeight() <= Math.max(natural * 2, natural + 24),
				"Backstage " + page + " stretches " + component.getClass().getSimpleName() + " '" + component.getName()
					+ "' to " + component.getHeight() + "px (natural " + natural + "px)");
		}
	}

	@Test
	void largeGanttCaptionSurvivesArrowRolloverAndOpenMenu() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Physical ribbon painting needs a desktop.");
		RecordingActionMap actions = new RecordingActionMap();
		MenuManager manager = MenuManager.getInstance(actions);
		var factory = manager.getRibbonFactory();
		var full = factory.createModel(MenuManager.STANDARD_RIBBON);
		var tab = full.getTabs().stream().filter(t -> "ViewRibbonTask".equals(t.getId())).findFirst().orElseThrow();
		var band = tab.getBands().stream().filter(b -> "ViewTaskRibbonBand".equals(b.getId())).findFirst().orElseThrow();
		// Retain the production tab and band while allowing the large presentation to fit the desktop.
		var fixture = new com.microproject.ribbon.SwingRibbonModel(full.getId(), java.util.List.of(
			new com.microproject.ribbon.SwingRibbonModel.RibbonTab(tab.getId(), tab.getTitle(), java.util.List.of(band))), java.util.List.of());
		JPanel host = factory.createPanel(fixture, null);
		show(host, 1200, true);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(50);
		clickRibbonTab(robot, host, "ViewRibbonTask");
		AbstractButton body = findAttachedButtonByCommand(host, "RibbonGantt");
		assertNotNull(body, "View must contain a direct Gantt button");
		assertTrue(onEdt(() -> FlatUiSupport.isLargeRibbonButton(body)), "Gantt must use large split geometry");
		AbstractButton arrow = onEdt(() -> (AbstractButton) body.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY));
		assertNotNull(arrow, "Gantt must provide a separate arrow target");
		JPopupMenu popup = onEdt(() -> (JPopupMenu) body.getClientProperty(RibbonControlPopups.POPUP_PROPERTY));
		Rectangle bodyBounds = safeScreenBounds(body);
		Rectangle arrowBounds = safeScreenBounds(arrow);
		assertTrue(bodyBounds.contains(arrowBounds), "arrow must remain inside its parent");
		// Compare the physical text lane, away from the divider and the right-edge chevron.
		Rectangle caption = new Rectangle(arrowBounds.x + 4, arrowBounds.y + 2,
			arrowBounds.width - 24, arrowBounds.height - 4);
		SwingUtilities.invokeAndWait(() -> body.setSelected(true));
		assertTrue(onEdt(() -> body.getModel().isSelected()), "Gantt must be selected before checking its caption");
		robot.mouseMove(Math.max(0, bodyBounds.x - 2), bodyBounds.y + bodyBounds.height + 6);
		robot.waitForIdle();
		int initialInk = captionInk(robot, caption);
		assertTrue(initialInk > 7, "the idle screenshot must contain the caption, not just the arrow");
		robot.mouseMove(arrowBounds.x + arrowBounds.width / 3, arrowBounds.y + arrowBounds.height / 2);
		robot.waitForIdle();
		assertTrue(onEdt(() -> arrow.getModel().isRollover()), "pointer did not reach the arrow");
		assertTrue(onEdt(() -> body.getModel().isSelected()), "arrow hover must preserve selection");
		robot.waitForIdle();
		assertTrue(captionInk(robot, caption) >= initialInk * 2 / 3, "arrow hover erased the large Gantt caption");
		String action = manager.getToolBarFactory().getActionStringFromId("RibbonGantt");
		int before = actions.count(action);
		clickCommand(robot, arrow);
		GuiAcceptanceSupport.await(() -> popup.isShowing() && popup.getInvoker() == body, "the arrow did not open its own menu");
		assertTrue(onEdt(() -> body.getModel().isSelected()), "opening the menu must preserve selection");
		robot.waitForIdle();
		assertTrue(captionInk(robot, caption) >= initialInk * 2 / 3, "opening the arrow menu erased the caption");
		assertEquals(before, actions.count(action), "arrow must not execute primary Gantt");
		clickCommand(robot, arrow);
		GuiAcceptanceSupport.await(() -> !popup.isShowing(), "repeat click must still dismiss the arrow menu");
		com.microproject.ui.testsupport.RibbonGuiSupport.clickSplitPrimary(robot, body);
		GuiAcceptanceSupport.await(() -> actions.count(action) == before + 1, "primary area must still dispatch exactly once");
	}

	private static int captionInk(Robot robot, Rectangle caption) {
		BufferedImage image = robot.createScreenCapture(caption);
		int pixels = 0;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				var rgb = new java.awt.Color(image.getRGB(x, y));
				if (Math.max(rgb.getRed(), Math.max(rgb.getGreen(), rgb.getBlue())) < 135) pixels++;
			}
		}
		return pixels;
	}

	@Test
	void viewRibbonKeepsGanttReachableAndDispatchesItOnce() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		RecordingActionMap actions = new RecordingActionMap();
		MenuManager manager = MenuManager.getInstance(actions);
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		ribbon.setVisibleContextualTabs(Set.of("FormatRibbonTask"));
		show(host, 1200, true);

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		String viewTitle = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("ViewRibbonTask.title");
		AbstractButton viewTab = findButton(host, viewTitle);
		click(robot, viewTab);
		GuiAcceptanceSupport.await(viewTab::isSelected, "Robot click did not select the View ribbon tab");
		SwingUtilities.invokeAndWait(() -> { });

		AbstractButton gantt = findAttachedButtonByCommand(host, "RibbonGantt");
		if (frame.getWidth() >= 1200) {
			assertTrue(gantt != null, "the large Gantt button must be visible at full width");
			AbstractButton largeGantt = gantt;
			SwingUtilities.invokeAndWait(() -> assertContainedInRibbonBand(largeGantt));
		} else if (gantt == null) {
			gantt = com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot, host, "RibbonGantt");
		}
		Rectangle ganttScreenBounds = safeScreenBounds(gantt);
		Rectangle windowBounds = frame.getBounds();
		assertTrue(windowBounds.contains(ganttScreenBounds),
			() -> "RibbonGantt must be fully visible in the Robot window: button=" + ganttScreenBounds + " window=" + windowBounds);
		captureVisibleRibbon(robot, "ribbon-view-gantt-layout.png", Math.min(900, frame.getWidth() - 32));

		String actionId = manager.getToolBarFactory().getActionStringFromId("RibbonGantt");
		int before = actions.count(actionId);
		com.microproject.ui.testsupport.RibbonGuiSupport.clickSplitPrimary(robot, gantt);
		GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1,
			"Robot click did not dispatch RibbonGantt exactly once");
	}

	@Test
	void primaryViewCommandsStayDirectAtReferenceWidthsAndOpenTheirViews() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Assumptions.assumeTrue(uiScale() == 1.0d, "Reference widths are defined for the Windows 100% display scale.");
		String locale = Locale.JAPAN.equals(Locale.getDefault()) ? "ja" : "en";
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			frame = fixture.window;
			Robot robot = fixture.robot;
			robot.setAutoDelay(40);
			List<Integer> referenceWidths = List.of(900, 1024);
			for (int width : referenceWidths) {
				Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
				int height = Math.min(700, usable.height);
				onEdt(() -> {
					frame.setBounds(usable.x, usable.y, width, height);
					frame.setAlwaysOnTop(true);
					frame.toFront();
					frame.requestFocus();
					return null;
				});
				GuiAcceptanceSupport.await(() -> frame.isShowing() && frame.getWidth() == width,
					"the application window did not reach the reference width " + width);
				fixture.activateWindow();

				for (String tabId : List.of("TaskRibbonTask", "ResourceRibbonTask", "ViewRibbonTask")) {
					assertTrue(fixture.selectTab(tabId), tabId + " must remain directly selectable");
					String image = "ribbon-" + locale + "-" + width + "-" + tabId + ".png";
					captureVisibleRibbon(robot, image, width - 24);
				}
			}

			String[][] views = {
				{"RibbonTaskUsageDetail", com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_USAGE_DETAIL},
				{"RibbonNetwork", com.microproject.ui.menu.MenuActionConstants.ACTION_NETWORK},
				{"RibbonCalendarView", com.microproject.ui.menu.MenuActionConstants.ACTION_CALENDAR_VIEW},
				{"RibbonGantt", com.microproject.ui.menu.MenuActionConstants.ACTION_GANTT}
			};
			String[][] secondaryViews = {
				{"RibbonTaskSheet", com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_SHEET},
				{"RibbonResources", com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES}
			};
			for (int width : referenceWidths) {
				Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
				onEdt(() -> {
					frame.setBounds(usable.x, usable.y, width, Math.min(700, usable.height));
					frame.toFront();
					frame.requestFocus();
					return null;
				});
				GuiAcceptanceSupport.await(() -> frame.isShowing() && frame.getWidth() == width,
					"the application window did not return to reference width " + width);
				fixture.activateWindow();
				assertTrue(fixture.selectTab("TaskRibbonTask"));
				// The Task tab keeps its primary task commands direct and gives up the view group first (#2690).
				assertNotNull(findAttachedButtonByCommand(frame, "RibbonInsert"),
					"Task tab must preserve its primary Insert entry at " + width + "px");
				// Select another view first; the final Gantt assertion must establish an actual switch.
				for (String[] choice : List.of(views[2], views[3])) {
					assertTrue(fixture.selectTab("TaskRibbonTask"));
					AbstractButton gallery = fixture.command("RibbonTaskViewGantt");
					assertNotNull(gallery);
					JPopupMenu menu = onEdt(() -> (JPopupMenu) gallery.getClientProperty(RibbonControlPopups.POPUP_PROPERTY));
					assertNotNull(menu);
					clickCommand(robot, gallery);
					GuiAcceptanceSupport.await(menu::isShowing, "Task tab's Gantt gallery did not open at " + width);
					AbstractButton item = onEdt(() -> findPopupCommand(menu, choice[0]));
					assertNotNull(item, "gallery lost " + choice[0]);
					clickCommand(robot, item);
					GuiAcceptanceSupport.await(() -> isActiveView(fixture, choice[1]),
						"Task tab gallery did not activate " + choice[0] + " at " + width);
				}
				assertTrue(fixture.selectTab("ResourceRibbonTask"));
				assertNotNull(findAttachedButtonByCommand(frame, "RibbonResourceViews"),
					"Resource tab must preserve its primary view entry at " + width + "px");
				assertTrue(fixture.selectTab("ViewRibbonTask"));
				for (String[] view : views) {
					AbstractButton button = findAttachedButtonByCommand(frame, view[0]);
					assertNotNull(button, view[0] + " must be a direct View-tab command at " + width + "px");
					assertTrue(button.isEnabled(), view[0] + " must be enabled for the active project");
					clickCommand(robot, button);
					GuiAcceptanceSupport.await(() -> isActiveView(fixture, view[1]),
						view[0] + " did not open its corresponding view " + view[1] + " at " + width + "px");
					assertTrue(fixture.selectTab("ViewRibbonTask"), "View tab must remain reachable after changing views");
				}
				for (String[] view : secondaryViews) {
					assertTrue(fixture.selectTab("ViewRibbonTask"));
					AbstractButton button = fixture.command(view[0]);
					assertNotNull(button, view[0] + " must remain reachable from the View ribbon");
					clickCommand(robot, button);
					GuiAcceptanceSupport.await(() -> isActiveView(fixture, view[1]),
						view[0] + " did not open from the View ribbon or its group menu at " + width + "px");
				}
			}
		}
		frame = null;
	}

	private static boolean isActiveView(RibbonCommandGuiFixture fixture, String expectedView) {
		try {
			return expectedView.equals(onEdt(fixture.manager::getTopViewId));
		} catch (Exception failure) {
			throw new AssertionError("Could not read the active view after a ribbon click", failure);
		}
	}

	@Test
	void narrowRibbonUsesReachableGroupProxiesInsteadOfATabLauncher() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		ribbon.setVisibleContextualTabs(Set.of("FormatRibbonTask"));
		show(host, MINIMUM_WIDTH, true);

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		AbstractButton tab = findButton(host, MenuDefinitionSupport.menuBundle(Locale.getDefault())
			.getString("TaskRibbonTask.title"));
		click(robot, tab);
		GuiAcceptanceSupport.await(tab::isSelected, "Task ribbon tab was not selected at narrow width");
		assertTrue(UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.noneMatch(button -> button.isShowing()
				&& Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.COLLAPSED_TAB_LAUNCHER_PROPERTY))),
			"narrow ribbon must not replace the selected tab with one launcher");
		AbstractButton proxy = UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(this::isInsideTestWindow)
			.filter(button -> Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY)))
			.findFirst().orElseThrow(() -> new AssertionError("narrow ribbon group proxy is missing"));
		JPopupMenu popup = (JPopupMenu)proxy.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY);
		assertTrue(popup.getComponentCount() > 0, "group proxy has no commands");
		RibbonTail tail = findRibbonTail(host);
		assertTrue(onEdt(tail.nextButton()::isShowing), "narrow ribbon must expose its horizontal next control");
		assertTrue(onEdt(tail.previousButton()::isShowing), "narrow ribbon must expose its horizontal previous control");
		assertFalse(onEdt(tail.previousButton()::isEnabled), "previous must be visibly disabled at the left endpoint");
		assertTrue(onEdt(tail.nextButton()::isEnabled));
		onEdt(() -> {
			assertScrollDescription(tail.previousButton(), "chrome.ribbonScrollPrevious");
			assertScrollDescription(tail.nextButton(), "chrome.ribbonScrollNext");
			return null;
		});
		captureVisibleRibbon(robot, "ribbon-scroll-left-end.png", 0);
		Rectangle initialTitleBounds = ribbonBounds(tail.title());
		Rectangle initialViewportBounds = viewportBounds(tail.scrollPane());
		assertTrue(!initialViewportBounds.contains(initialTitleBounds),
			"the last group caption should require horizontal navigation at narrow width");
		int initialViewX = onEdt(() -> tail.scrollPane().getViewport().getViewPosition().x);
		for (int attempt = 0; attempt < 24; attempt++) {
			int beforeScroll = onEdt(() -> tail.scrollPane().getViewport().getViewPosition().x);
			click(robot, tail.nextButton());
			robot.waitForIdle();
			int afterScroll = onEdt(() -> tail.scrollPane().getViewport().getViewPosition().x);
			if (afterScroll == beforeScroll) break;
		}
		int finalViewX = onEdt(() -> tail.scrollPane().getViewport().getViewPosition().x);
		assertTrue(finalViewX > initialViewX, "physical next-arrow clicks did not scroll the ribbon groups");
		assertEquals(onEdt(() -> tail.scrollPane().getViewport().getViewSize().width
			- tail.scrollPane().getViewport().getExtentSize().width).intValue(), finalViewX,
			"the final viewport position must be the real right endpoint, not past the row");
		assertFalse(onEdt(tail.nextButton()::isEnabled), "next must be visibly disabled at the right endpoint");
		assertTrue(onEdt(tail.previousButton()::isEnabled));
		for (int attempt = 0; attempt < 3; attempt++) click(robot, tail.nextButton());
		robot.waitForIdle();
		assertEquals(finalViewX, onEdt(() -> tail.scrollPane().getViewport().getViewPosition().x).intValue(),
			"physical clicks on the disabled endpoint must not scroll into blank space");
		captureVisibleRibbon(robot, "ribbon-scroll-right-end.png", 0);
		Rectangle finalViewportBounds = viewportBounds(tail.scrollPane());
		assertTrue(finalViewportBounds.contains(ribbonBounds(tail.title())),
			"horizontal navigation must expose the full last group caption");
		assertTrue(finalViewportBounds.contains(ribbonBounds(tail.command())),
			"horizontal navigation must expose the last group's command control");
		JPopupMenu tailPopup = onEdt(() -> (JPopupMenu) tail.command()
			.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY));
		assertTrue(tailPopup != null, "last group's narrow proxy must retain its command menu");
		click(robot, tail.command());
		GuiAcceptanceSupport.await(tailPopup::isVisible,
			"last group's command menu was not reachable after horizontal navigation");
		assertTrue(onEdt(() -> tailPopup.getComponentCount() > 0),
			"last group's command menu must expose its commands after horizontal navigation");
		click(robot, tail.command());
		robot.waitForIdle();
		assertTrue(onEdt(() -> !tailPopup.isVisible()), "second physical group click reopened the menu");
		click(robot, tail.command());
		GuiAcceptanceSupport.await(tailPopup::isVisible, "third physical group click did not reopen the menu");
		pressEscape(robot);
		GuiAcceptanceSupport.await(() -> !tailPopup.isShowing() && tail.command().isFocusOwner(),
			"Escape must return keyboard control to the current group disclosure");
		robot.keyPress(KeyEvent.VK_SPACE);
		robot.keyRelease(KeyEvent.VK_SPACE);
		GuiAcceptanceSupport.await(tailPopup::isShowing, "Space must reopen the group after Escape without a pointer click");
		pressEscape(robot);
		for (int attempt = 0; attempt < 24 && onEdt(tail.previousButton()::isEnabled); attempt++) {
			click(robot, tail.previousButton());
			robot.waitForIdle();
		}
		assertEquals(0, onEdt(() -> tail.scrollPane().getViewport().getViewPosition().x).intValue());
		assertFalse(onEdt(tail.previousButton()::isEnabled));
		assertTrue(onEdt(tail.nextButton()::isEnabled));
		click(robot, tail.previousButton());
		robot.waitForIdle();
		assertEquals(0, onEdt(() -> tail.scrollPane().getViewport().getViewPosition().x).intValue());
	}

	@Test
	void narrowTabStripKeepsFileAndSelectedTabVisibleAndExposesHiddenTabs() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		ribbon.setVisibleContextualTabs(OVERFLOWING_TABS);
		show(host, MINIMUM_WIDTH, true);

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(35);
		AbstractButton taskTab = findTab(host, "TaskRibbonTask");
		AbstractButton fileTab = findTab(host, "FileRibbonTask");
		click(robot, taskTab);
		GuiAcceptanceSupport.await(taskTab::isSelected, "Task tab did not become active at narrow width");
		assertTrue(taskTab.isShowing(), "the selected tab must remain visible when other tabs overflow");
		assertTrue(fileTab.isShowing(), "the fixed File tab must remain directly available");
		String taskTabText = onEdt(taskTab::getText);
		String taskTabAccessibleName = onEdt(() -> taskTab.getAccessibleContext().getAccessibleName());
		boolean taskTabAccessibleSelected = onEdt(() -> taskTab.getAccessibleContext()
			.getAccessibleStateSet().contains(AccessibleState.CHECKED));
		assertEquals(taskTabText, taskTabAccessibleName,
			"the selected tab must expose its label to assistive technology");
		assertTrue(taskTabAccessibleSelected,
			"the selected tab must expose its selected state to assistive technology");
		for (Component component : UiComponentWalker.flatten(host)) {
			if (!(component instanceof AbstractButton button)
				|| !(button.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY) instanceof String)
				|| !button.isShowing()) continue;
			assertTrue(button.getWidth() >= button.getPreferredSize().width,
				() -> "visible ribbon tab label is clipped: " + button.getName());
			assertTrue(button.getX() >= 0 && button.getX() + button.getWidth() <= button.getParent().getWidth(),
				() -> "visible ribbon tab escaped the tab strip: " + button.getName());
		}

		AbstractButton overflow = UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_PROPERTY)))
			.filter(AbstractButton::isShowing).findFirst()
			.orElseThrow(() -> new AssertionError("narrow tab strip clipped tabs instead of exposing an overflow menu"));
		assertTrue(overflow.getAccessibleContext().getAccessibleDescription() != null
			&& !overflow.getAccessibleContext().getAccessibleDescription().isBlank(),
			"tab overflow must explain its purpose to assistive technology");
		captureVisibleRibbon(robot, "ribbon-tabs-narrow-640.png", 0);
		assertTrue(overflow.isFocusable() && overflow.isFocusPainted(),
			"tab overflow must support keyboard access with a visible focus indication");
		String overflowAccessibleName = onEdt(() -> overflow.getAccessibleContext().getAccessibleName());
		assertTrue(overflowAccessibleName != null && !overflowAccessibleName.isBlank(),
			"tab overflow must expose its name to assistive technology");
		GuiAcceptanceSupport.await(taskTab::isFocusOwner, "physical tab click did not leave focus on the selected tab");
		robot.keyPress(KeyEvent.VK_TAB);
		robot.keyRelease(KeyEvent.VK_TAB);
		GuiAcceptanceSupport.await(overflow::isFocusOwner,
			"Tab traversal from the selected tab did not reach the tab overflow control");
		boolean overflowAccessibleFocused = onEdt(() -> overflow.getAccessibleContext()
			.getAccessibleStateSet().contains(AccessibleState.FOCUSED));
		assertTrue(overflowAccessibleFocused,
			"tab overflow must expose its focused state to assistive technology");
		captureVisibleRibbon(robot, "ribbon-tabs-overflow-focused-640.png", 0);
		robot.keyPress(KeyEvent.VK_SPACE);
		robot.keyRelease(KeyEvent.VK_SPACE);
		// The asynchronous key action can install the popup after Robot returns.
		// Wait for the live property, not a snapshot that may still be null.
		awaitTabState(() -> overflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY)
			instanceof JPopupMenu menu && menu.isShowing(), "Space did not open the tab overflow menu");
		JPopupMenu keyboardPopup = onEdt(() -> (JPopupMenu) overflow.getClientProperty(
			ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY));
		robot.keyPress(KeyEvent.VK_DOWN);
		robot.keyRelease(KeyEvent.VK_DOWN);
		AbstractButton keyboardSelectedTab = selectedOverflowTabOnEdt();
		assertTrue(keyboardSelectedTab != null,
			"keyboard traversal did not select a hidden tab menu item after opening overflow");
		String hiddenTabId = onEdt(() -> (String) keyboardSelectedTab.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY));
		String hiddenTabText = onEdt(keyboardSelectedTab::getText);
		String hiddenTabAccessibleName = onEdt(() -> keyboardSelectedTab.getAccessibleContext().getAccessibleName());
		assertEquals(hiddenTabText, hiddenTabAccessibleName,
			"keyboard-selected hidden tab must expose its label to assistive technology");
		Rectangle[] popupBounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> popupBounds[0] = new Rectangle(keyboardPopup.getLocationOnScreen(), keyboardPopup.getSize()));
		assertTrue(new Rectangle(frame.getLocationOnScreen(), frame.getSize()).contains(popupBounds[0]),
			() -> "tab overflow popup escaped the application window: popup=" + popupBounds[0] + " frame=" + frame.getBounds());
		captureVisibleRibbon(robot, "ribbon-tabs-overflow-popup-640.png", 0);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		AbstractButton selectedTab = findTab(host, hiddenTabId);
		GuiAcceptanceSupport.await(() -> selectedTab.isSelected() && selectedTab.isShowing(),
			"keyboard selection from the overflow menu did not reveal the hidden tab: " + hiddenTabId);
		boolean selectedTabAccessibleSelected = onEdt(() -> selectedTab.getAccessibleContext()
			.getAccessibleStateSet().contains(AccessibleState.CHECKED));
		assertTrue(selectedTabAccessibleSelected,
			"the keyboard-selected tab must expose its selected state to assistive technology");
		assertTrue(fileTab.isShowing(), "selecting an overflow tab hid the fixed File tab");

		clickCommand(robot, overflow);
		JPopupMenu mousePopup = (JPopupMenu) overflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY);
		GuiAcceptanceSupport.await(mousePopup::isVisible, "tab overflow menu did not open from its physical control");
		clickCommand(robot, overflow);
		robot.waitForIdle();
		assertTrue(onEdt(() -> !((JPopupMenu) overflow.getClientProperty(
			ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY)).isVisible()),
			"second physical tab overflow click reopened the menu");
		clickCommand(robot, overflow);
		GuiAcceptanceSupport.await(() -> ((JPopupMenu) overflow.getClientProperty(
			ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY)).isVisible(),
			"third physical tab overflow click did not reopen the menu");
		JPopupMenu reopenedPopup = onEdt(() -> (JPopupMenu) overflow.getClientProperty(
			ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY));
		AbstractButton mouseSelectedTab = onEdt(() -> UiComponentWalker.flatten(reopenedPopup).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> button.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY) instanceof String)
			.findFirst().orElse(null));
		assertTrue(mouseSelectedTab != null, "mouse-opened tab overflow menu contains no hidden tabs");
		String mouseHiddenTabId = onEdt(() -> (String) mouseSelectedTab.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY));
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> !reopenedPopup.isShowing() && overflow.isFocusOwner(), "Escape did not return to the visible tab overflow control");
		robot.keyPress(KeyEvent.VK_SPACE);
		robot.keyRelease(KeyEvent.VK_SPACE);
		GuiAcceptanceSupport.await(reopenedPopup::isShowing, "Space after Escape must reopen without a pointer click");
		String contextualTabInMenu = onEdt(() -> UiComponentWalker.flatten(reopenedPopup).stream()
			.filter(AbstractButton.class::isInstance)
			.map(item -> ((AbstractButton) item).getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY))
			.filter(String.class::isInstance).map(String.class::cast)
			.filter(id -> OVERFLOWING_TABS.contains(id) && !id.equals(mouseHiddenTabId))
			.findFirst().orElseThrow(() -> new AssertionError("precondition: a contextual tab must be present in the open menu")));
		Set<String> withoutThatTab = new java.util.HashSet<>(OVERFLOWING_TABS);
		withoutThatTab.remove(contextualTabInMenu);
		SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(withoutThatTab));
		GuiAcceptanceSupport.await(() -> !reopenedPopup.isShowing() && MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
			"hidden contextual tab remained available to the open tab menu");
		clickCommand(robot, overflow);
		GuiAcceptanceSupport.await(reopenedPopup::isShowing, "could not reopen the updated tab list");
		assertTrue(onEdt(() -> UiComponentWalker.flatten(reopenedPopup).stream().noneMatch(component ->
			component instanceof AbstractButton item && contextualTabInMenu.equals(item.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY)))),
			"updated menu offered a contextual tab absent from this view");
		pressEscape(robot);
		SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(OVERFLOWING_TABS));
		clickRibbonTab(robot, host, mouseHiddenTabId);
		AbstractButton mouseRevealedTab = findTab(host, mouseHiddenTabId);
		GuiAcceptanceSupport.await(() -> mouseRevealedTab.isSelected() && mouseRevealedTab.isShowing(),
			"mouse selection from the overflow menu did not reveal the hidden tab: " + mouseHiddenTabId);

		TabStripLayout narrowLayout = observeTabStrip(overflow, OVERFLOWING_TABS, mouseHiddenTabId);
		assertTrue(!narrowLayout.fits(), "all contextual tabs must really overflow at the narrow width");
		clickCommand(robot, overflow);
		awaitTabState(reopenedPopup::isShowing, "precondition: tab overflow must be open before resize");
		assertOverflowPartition(reopenedPopup, narrowLayout);
		int wide = onEdt(() -> Math.min(1200,
			GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().width - 32));
		resizeWithinWorkArea(robot, wide);
		TabStripLayout wideLayout = observeTabStrip(overflow, OVERFLOWING_TABS, mouseHiddenTabId);
		assertTrue(wideLayout.capacity() > narrowLayout.capacity(), "wide layout did not gain usable tab space");
		assertTrue(onEdt(mouseRevealedTab::isSelected), "resizing must not activate stale tab menu items");
		if (!wideLayout.hidden().equals(narrowLayout.hidden())) awaitOverflowClosed(reopenedPopup);

		// On a high-DPI, small physical display the entire synthetic five-contextual-tab
		// fixture may not fit at ANY on-screen width. Check that every remaining tab is
		// still accessible, rather than expecting an off-screen 1200-logical-pixel frame.
		// Also exercise an actual narrow-to-wide restoration (same tabs at both widths).
		if (!wideLayout.fits()) {
			if (!onEdt(reopenedPopup::isShowing)) clickCommand(robot, overflow);
			awaitTabState(reopenedPopup::isShowing, "remaining wide overflow must be accessible");
			assertOverflowPartition(reopenedPopup, wideLayout);
			pressEscape(robot);
			awaitOverflowClosed(reopenedPopup);

			Set<String> feasibleContexts = contextualTabsThatFitBetween(narrowLayout, wideLayout);
			clickCommand(robot, taskTab);
			awaitTabState(taskTab::isSelected, "Task must be active before changing test context");
			SwingUtilities.invokeAndWait(() -> ribbon.setVisibleContextualTabs(feasibleContexts));
			resizeWithinWorkArea(robot, MINIMUM_WIDTH);
			narrowLayout = observeTabStrip(overflow, feasibleContexts, "TaskRibbonTask");
			assertTrue(!narrowLayout.fits(), "smaller contextual fixture must overflow at the real narrow width");
			clickCommand(robot, overflow);
			awaitTabState(reopenedPopup::isShowing, "smaller narrow fixture has no overflow menu");
			assertOverflowPartition(reopenedPopup, narrowLayout);
			resizeWithinWorkArea(robot, wide);
			wideLayout = observeTabStrip(overflow, feasibleContexts, "TaskRibbonTask");
			assertTrue(wideLayout.fits(), "same smaller contextual fixture must fit at the real wide width");
			awaitOverflowClosed(reopenedPopup);
		} else {
			awaitOverflowClosed(reopenedPopup);
		}
		// The restored tab must be physically clickable without opening any menu,
		// and the complete wide strip must stay directly accessible.
		assertTrue(!narrowLayout.hidden().isEmpty(), "restoration fixture had no hidden tabs");
		for (String restoredId : narrowLayout.hidden().stream().sorted().toList()) {
			AbstractButton restoredTab = findTab(host, restoredId);
			assertTrue(onEdt(restoredTab::isShowing), "wide restore did not expose " + restoredId);
			clickCommand(robot, restoredTab);
			awaitTabState(restoredTab::isSelected, "direct wide click did not select " + restoredId);
			assertTrue(observeTabStrip(overflow, wideLayout.contextual(), restoredId).fits(),
				"direct selection must keep all unchanged tabs fitting");
			awaitOverflowClosed(reopenedPopup);
		}
		captureVisibleRibbon(robot, "ribbon-tabs-wide-restored.png", 0);
	}

	private static final Set<String> STANDARD_TAB_IDS = Set.of("FileRibbonTask", "TaskRibbonTask",
		"ResourceRibbonTask", "ReportRibbonTask", "ProjectRibbonTask", "ViewRibbonTask", "HelpRibbonTask");

	private record TabStripLayout(Set<String> contextual, Map<String, Integer> preferred,
			Map<String, String> titles, Set<String> showing, int capacity) {
		Set<String> expected() {
			Set<String> ids = new java.util.HashSet<>(STANDARD_TAB_IDS);
			ids.addAll(contextual);
			return Set.copyOf(ids);
		}
		Set<String> hidden() {
			Set<String> ids = new java.util.HashSet<>(expected());
			ids.removeAll(showing);
			return Set.copyOf(ids);
		}
		int demand(Set<String> contexts) {
			return java.util.stream.Stream.concat(STANDARD_TAB_IDS.stream(), contexts.stream())
				.mapToInt(preferred::get).sum();
		}
		boolean fits() { return demand(contextual) <= capacity; }
	}

	/** The packed child strip changes width with the shown tabs; measure the allocated,
	 * visible content of its enclosing row instead, including its actual border insets. */
	private TabStripLayout observeTabStrip(AbstractButton overflow, Set<String> contextual, String selected)
			throws Exception {
		return onEdt(() -> {
			var strip = overflow.getParent();
			JComponent row = (JComponent) strip.getParent();
			assertEquals("microProjectRibbonTabRow", row.getName());
			Rectangle visible = row.getVisibleRect();
			Insets insets = row.getInsets();
			int capacity = Math.min(visible.x + visible.width, row.getWidth() - insets.right)
				- Math.max(visible.x, insets.left);
			assertTrue(capacity > 0, "no allocated row width");
			Map<String, Integer> preferred = new HashMap<>();
			Map<String, String> titles = new HashMap<>();
			Set<String> showing = new java.util.HashSet<>();
			Set<String> selectedIds = new java.util.HashSet<>();
			for (Component component : strip.getComponents()) {
				if (!(component instanceof AbstractButton tab)
						|| !(tab.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY) instanceof String id)) continue;
				assertTrue(preferred.put(id, tab.getPreferredSize().width) == null, "duplicate tab " + id);
				titles.put(id, tab.getText());
				if (tab.isSelected()) selectedIds.add(id);
				if (!tab.isShowing()) continue;
				assertTrue(showing.add(id) && tab.isEnabled(), "unreachable or duplicate visible tab " + id);
				assertEquals(tab.getSize(), tab.getVisibleRect().getSize(), "clipped visible tab " + id);
				assertTrue(tab.getWidth() >= tab.getPreferredSize().width, "clipped label " + id);
			}
			Set<String> allIds = new java.util.HashSet<>(STANDARD_TAB_IDS);
			allIds.addAll(OVERFLOWING_TABS);
			// These are registered in StandardRibbon, but intentionally excluded
			// from the five-contextual-tab fixture in this method.
			allIds.addAll(Set.of("TaskSheetFormatRibbonTask", "TaskUsageFormatRibbonTask",
				"ResourceSheetFormatRibbonTask", "ResourceUsageFormatRibbonTask", "ResourceGraphFormatRibbonTask", "TaskFormFormatRibbonTask"));
			assertEquals(allIds, preferred.keySet(), "actual strip identities differ from the test fixture");
			TabStripLayout result = new TabStripLayout(Set.copyOf(contextual), Map.copyOf(preferred),
				Map.copyOf(titles), Set.copyOf(showing), capacity);
			assertTrue(result.expected().containsAll(showing), "unavailable context tab showing");
			assertTrue(showing.contains("FileRibbonTask") && showing.contains(selected), "pinned tabs missing");
			assertEquals(Set.of(selected), selectedIds, "active tab changed");
			if (result.fits()) {
				assertEquals(result.expected(), showing, "all tabs fit but not all are accessible directly");
				assertTrue(!overflow.isShowing(), "unnecessary overflow when all labels fit");
			} else {
				assertTrue(overflow.isShowing() && !result.hidden().isEmpty(), "remaining tabs need an overflow route");
			}
			System.out.println("[RIBBON_TAB_RESTORE] frame=" + frame.getBounds()
				+ ", row=" + capacity + ", demand=" + result.demand(contextual)
				+ ", selected=" + selected + ", hidden=" + result.hidden());
			return result;
		});
	}

	private static void assertOverflowPartition(JPopupMenu popup, TabStripLayout layout) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(popup.isShowing(), "overflow must be showing");
			Set<String> ids = new java.util.HashSet<>();
			for (Component component : popup.getComponents()) {
				assertTrue(component instanceof AbstractButton, "unexpected overflow component");
				AbstractButton item = (AbstractButton) component;
				Object key = item.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY);
				assertTrue(key instanceof String && ids.add((String) key), "unknown or duplicate overflow item " + key);
				assertTrue(item.isShowing() && item.isEnabled(), "unreachable overflow item " + key);
				assertEquals(layout.titles().get(key), item.getText(), "wrong overflow label for " + key);
				assertEquals(item.getSize(), item.getVisibleRect().getSize(), "clipped overflow item " + key);
			}
			assertEquals(layout.hidden(), ids, "overflow must expose exactly the tabs absent from the strip");
			Window owner = SwingUtilities.getWindowAncestor(popup.getInvoker());
			assertNotNull(owner, "overflow must have a window owner");
			Rectangle popupBounds = new Rectangle(popup.getLocationOnScreen(), popup.getSize());
			assertTrue(new Rectangle(owner.getLocationOnScreen(), owner.getSize()).contains(popupBounds),
				"overflow popup left its actual window: " + popupBounds);
		});
	}

	private static void awaitTabState(Callable<Boolean> condition, String message) throws Exception {
		GuiAcceptanceSupport.await(() -> {
			try {
				return onEdt(condition);
			} catch (Exception failure) {
				throw new IllegalStateException("tab state observation failed", failure);
			}
		}, message);
	}

	private static void awaitOverflowClosed(JPopupMenu popup) throws Exception {
		awaitTabState(() -> !popup.isShowing() && MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
			"resizing left a stale tab menu or keyboard selection path active");
	}

	/** Choose a nonempty, genuine model context based on independent label widths
	 * rather than a product visibility decision. Keep the chosen set fixed on resize. */
	private static Set<String> contextualTabsThatFitBetween(TabStripLayout narrow, TabStripLayout wide) {
		List<String> contextIds = OVERFLOWING_TABS.stream().sorted().toList();
		for (int mask = 1; mask < (1 << contextIds.size()); mask++) {
			Set<String> subset = new java.util.HashSet<>();
			for (int index = 0; index < contextIds.size(); index++)
				if ((mask & (1 << index)) != 0) subset.add(contextIds.get(index));
			int demand = narrow.demand(subset);
			if (demand > narrow.capacity() && demand <= wide.capacity()) return Set.copyOf(subset);
		}
		throw new AssertionError("no genuine contextual fixture can overflow narrow and fit wide: narrow="
			+ narrow.capacity() + ", wide=" + wide.capacity() + ", labels=" + narrow.preferred());
	}

	private void resizeWithinWorkArea(Robot robot, int width) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			assertTrue(width >= MINIMUM_WIDTH && width <= usable.width, "unattainable requested frame width");
			frame.setBounds(usable.x + (usable.width - width) / 2,
				usable.y + (usable.height - frame.getHeight()) / 2, width, frame.getHeight());
			frame.validate();
		});
		robot.waitForIdle();
		GuiAcceptanceSupport.awaitLaidOut(frame, "resized ribbon frame did not lay out");
		SwingUtilities.invokeAndWait(() -> {
			Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			assertTrue(usable.contains(frame.getBounds()), "native frame escaped the work area: " + frame.getBounds());
			assertEquals(width, frame.getWidth(), "native window did not attain requested on-screen width");
		});
	}

	@Test
	void fileCommandsAreNotDuplicatedInTheDocumentRibbon() throws Exception {
		MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
		JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
		Set<String> fileCommands = Set.of("RibbonNewProject", "RibbonOpenProject", "RibbonSaveProject",
			"RibbonPrint", "RibbonExportProject", "RibbonLocale");
		assertTrue(UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.noneMatch(button -> button.getActionCommand() != null && fileCommands.contains(button.getActionCommand())),
			"File commands must not register a duplicate command surface in the document ribbon");
	}

	private void show(JPanel host) throws Exception {
		show(host, 1200, false);
	}

	private void show(JPanel host, int width, boolean center) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame = new JFrame("Ribbon tab GUI acceptance");
			// MainRibbonFrame docks the production shell in BorderLayout.NORTH.  Keep
			// the acceptance fixture identical so the capture reflects the actual
			// ribbon height rather than stretching it through the whole test window.
			frame.add(host, center ? BorderLayout.CENTER : BorderLayout.NORTH);
			if (!center) {
				frame.add(new JPanel(), BorderLayout.CENTER);
			}
			Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
			int boundedWidth = Math.min(width, Math.max(MINIMUM_WIDTH, usable.width - 32));
			int boundedHeight = Math.min(360, usable.height);
			frame.setPreferredSize(new Dimension(boundedWidth, boundedHeight));
			frame.pack();
			frame.setBounds(usable.x + Math.max(0, (usable.width - boundedWidth) / 2),
				usable.y + Math.max(0, (usable.height - boundedHeight) / 2), boundedWidth, boundedHeight);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
			frame.toFront();
			frame.requestFocus();
		});
	}

	private static AbstractButton findButton(JPanel host, String text) {
		return UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast)
			.filter(button -> text.equals(button.getText()))
			.findFirst()
			.orElseThrow(() -> new AssertionError("Ribbon tab not found: " + text));
	}

	private static AbstractButton findTab(JPanel host, String tabId) {
		return UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast)
			.filter(button -> tabId.equals(button.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY)))
			.findFirst().orElseThrow(() -> new AssertionError("Ribbon tab not found: " + tabId));
	}

	private static AbstractButton clickRibbonTab(Robot robot, JPanel host, String tabId) throws Exception {
		AbstractButton tab = findTab(host, tabId);
		if (tab.isShowing()) {
			clickCommand(robot, tab);
		} else {
			AbstractButton overflow = UiComponentWalker.flatten(host).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_PROPERTY)))
				.filter(AbstractButton::isShowing).findFirst()
				.orElseThrow(() -> new AssertionError("hidden tab has no visible overflow route: " + tabId));
			clickCommand(robot, overflow);
			GuiAcceptanceSupport.await(() -> overflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY)
				instanceof JPopupMenu openedPopup && openedPopup.isVisible(), "tab overflow menu did not open for " + tabId);
			JPopupMenu popup = (JPopupMenu) overflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY);
			AbstractButton menuTab = UiComponentWalker.flatten(popup).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> tabId.equals(button.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY)))
				.findFirst().orElseThrow(() -> new AssertionError("hidden tab is missing from overflow menu: " + tabId));
			clickCommand(robot, menuTab);
		}
		GuiAcceptanceSupport.await(() -> {
			AbstractButton current = findTab(host, tabId);
			return current.isSelected() && current.isShowing();
		}, "physical ribbon tab route did not reveal and select " + tabId);
		return findTab(host, tabId);
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		if (SwingUtilities.isEventDispatchThread()) return action.call();
		FutureTask<T> task = new FutureTask<>(action);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}

	private static AbstractButton selectedOverflowTabOnEdt() throws Exception {
		return onEdt(() -> {
			for (MenuElement element : MenuSelectionManager.defaultManager().getSelectedPath()) {
				Component component = element.getComponent();
				if (component instanceof AbstractButton button
					&& button.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY) instanceof String) {
					return button;
				}
			}
			return null;
		});
	}

	private static AbstractButton openFileCommandDestination(Robot robot, JFrame frame, AbstractButton fileTab,
		String commandId) throws Exception {
		if (findShowingComponent(frame, "officeBackstageOverlay") == null) {
			click(robot, fileTab);
			GuiAcceptanceSupport.await(() -> findShowingComponent(frame, "officeBackstageOverlay") != null,
				"File tab did not open Backstage before command " + commandId);
		}
		java.util.ResourceBundle metadata = java.util.ResourceBundle.getBundle(
			"com.microproject.ui.menu.menuInternal", Locale.ROOT);
		String pageId = metadata.getString(commandId + ".backstagePage");
		Component destination = findShowingComponent(frame, "officeBackstageNav-" + pageId);
		if (!(destination instanceof AbstractButton pageButton))
			throw new AssertionError("Backstage page is not physically available for " + commandId + ": " + pageId);
		// Immediate Backstage destinations are themselves the command button.
		// Leave them for the shared physical click/count assertion below.
		if (metadata.containsKey(commandId + ".backstageImmediate")
			&& Boolean.parseBoolean(metadata.getString(commandId + ".backstageImmediate"))) return pageButton;
		if (pageButton instanceof javax.swing.JToggleButton toggle && !toggle.isSelected()) {
			click(robot, pageButton);
			GuiAcceptanceSupport.await(() -> {
				Component selected = findShowingComponent(frame, "officeBackstageNav-" + pageId);
				return selected instanceof javax.swing.JToggleButton current && current.isSelected();
			}, "Backstage did not select page " + pageId + " for " + commandId);
		}
		GuiAcceptanceSupport.await(
			() -> findShowingComponent(frame, "officeBackstageCommand-" + commandId) instanceof AbstractButton,
			"Backstage page " + pageId + " did not expose command " + commandId);
		return (AbstractButton) findShowingComponent(frame, "officeBackstageCommand-" + commandId);
	}

	private static Component findShowingComponent(Component root, String name) {
		return UiComponentWalker.flatten(root).stream()
			.filter(component -> name.equals(component.getName()) && component.isShowing())
			.findFirst().orElse(null);
	}

	private static AbstractButton findAttachedButtonByCommand(Component root, String command) {
		return UiComponentWalker.flatten(root).stream()
			.filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast)
			.filter(AbstractButton::isShowing)
			.filter(button -> command.equals(button.getActionCommand())
				|| ("officeBackstageCommand-" + command).equals(button.getName()))
			.findFirst().orElse(null);
	}

	private static AbstractButton findCollapsedProxyForCommand(Component root, String command) {
		return UiComponentWalker.flatten(root).stream()
			.filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast)
			.filter(AbstractButton::isShowing)
			.filter(button -> button.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu popup
				&& findPopupCommand(popup, command) != null)
			.findFirst().orElse(null);
	}

	private static AbstractButton findPopupCommand(JPopupMenu popup, String command) {
		return UiComponentWalker.flatten(popup).stream()
			.filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast)
			.filter(button -> command.equals(button.getActionCommand()))
			.findFirst().orElse(null);
	}

	private static boolean hasPhysicalButtonForCommand(Component root, String command) {
		return findAttachedButtonByCommand(root, command) != null
			|| findCollapsedProxyForCommand(root, command) != null;
	}

	private static boolean hasAttachedButtonByCommand(Component root, String command) {
		return UiComponentWalker.flatten(root).stream()
			.filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast)
			.filter(AbstractButton::isShowing)
			.anyMatch(button -> command.equals(button.getActionCommand())
				|| ("officeBackstageCommand-" + command).equals(button.getName()));
	}

	private static String ribbonCommandDiagnostic(Component root, String command) {
		List<String> selectedTabs = new ArrayList<>();
		List<String> matchingButtons = new ArrayList<>();
		List<String> visibleCommands = new ArrayList<>();
		for (Component component : UiComponentWalker.flatten(root)) {
			if (!(component instanceof AbstractButton button)) continue;
			String name = String.valueOf(button.getName());
			String actionCommand = String.valueOf(button.getActionCommand());
			if (button instanceof javax.swing.JToggleButton && button.isSelected())
				selectedTabs.add(name + "[" + button.getText() + "]");
			if (command.equals(button.getActionCommand())
				|| ("officeBackstageCommand-" + command).equals(button.getName()))
				matchingButtons.add(name + "[action=" + actionCommand + ",visible=" + button.isVisible()
					+ ",showing=" + button.isShowing() + ",bounds=" + button.getBounds() + "]");
			if (button.isShowing() && actionCommand.startsWith("Ribbon"))
				visibleCommands.add(name + "[action=" + actionCommand + "]");
		}
		List<String> ribbonSurfaces = UiComponentWalker.flatten(root).stream()
			.filter(JComponent.class::isInstance)
			.map(JComponent.class::cast)
			.map(component -> component.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY))
			.filter(ModernRibbonPanel.class::isInstance)
			.map(ModernRibbonPanel.class::cast)
			.map(ribbon -> ribbon.getRibbonDisplayMode() + "/commandSurfaceVisible="
				+ ribbon.isCommandSurfaceVisible())
			.toList();
		return "selectedTabs=" + selectedTabs + "; matchingButtons=" + matchingButtons
			+ "; visibleRibbonCommands=" + visibleCommands + "; ribbonSurfaces=" + ribbonSurfaces;
	}

	private static void click(Robot robot, AbstractButton button) throws Exception {
		Point[] center = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			Point location = button.getLocationOnScreen();
			center[0] = new Point(location.x + button.getWidth() / 2, location.y + button.getHeight() / 2);
		});
		robot.mouseMove(center[0].x, center[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static Point clickCommand(Robot robot, AbstractButton button) throws Exception {
		Point[] location = new Point[1];
		assertTrue(button.isShowing(), () -> "physical click target is no longer showing: " + button.getName()
			+ " command=" + button.getActionCommand() + " text=" + button.getText());
		// On a short screen a Backstage destination can sit below the scrolled part of its
		// list; a user scrolls it into view before clicking it.
		SwingUtilities.invokeAndWait(() -> {
			if (SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, button) != null)
				button.scrollRectToVisible(new java.awt.Rectangle(0, 0, button.getWidth(), button.getHeight()));
		});
		robot.waitForIdle();
		SwingUtilities.invokeAndWait(() -> {
			Point topLeft = button.getLocationOnScreen();
			// Split/dropdown buttons reserve their right edge for the arrow; the
			// left third is the command surface used by a normal mouse click.
			// A large split button has its arrow on the lower half, so aim above it.
			int commandHeight = button.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY) instanceof Component arrow
				&& arrow.getY() > 0 ? arrow.getY() : button.getHeight();
			location[0] = new Point(topLeft.x + Math.max(2, button.getWidth() / 3),
				topLeft.y + commandHeight / 2);
		});
		robot.mouseMove(location[0].x, location[0].y);
		robot.waitForIdle();
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		return location[0];
	}

	private AbstractButton directSplitButton(JPanel host) {
		return UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(this::isInsideTestWindow)
			.filter(button -> button.getClientProperty(RibbonControlPopups.CONTROL_KIND_PROPERTY) == RibbonControlKind.SPLIT_BUTTON)
			.filter(button -> button.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY) instanceof AbstractButton a && a.isShowing())
			.findFirst().orElse(null);
	}

	private boolean isInsideTestWindow(AbstractButton button) {
		if (!button.isShowing()) return false;
		try {
			Point location = button.getLocationOnScreen();
			return frame != null && frame.getBounds().contains(
				location.x + button.getWidth() / 2,
				location.y + button.getHeight() / 2);
		} catch (IllegalComponentStateException ignored) {
			return false;
		}
	}

	private static double uiScale() {
		try {
			String configured = System.getProperty("sun.java2d.uiScale");
			if (configured != null)
				return Double.parseDouble(configured);
		} catch (NumberFormatException ignored) {
			// Fall through to the active device transform.
		}
		return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
			.getDefaultConfiguration().getDefaultTransform().getScaleX();
	}

	private static Rectangle safeScreenBounds(AbstractButton button) {
		try {
			Point point = button.getLocationOnScreen();
			return new Rectangle(point.x, point.y, button.getWidth(), button.getHeight());
		} catch (IllegalComponentStateException e) {
			return new Rectangle();
		}
	}

	private static void assertContainedInRibbonBand(AbstractButton button) {
		Component band = findRibbonBand(button);
		Rectangle buttonBounds = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), band);
		Insets insets = ((JComponent) band).getInsets();
		Rectangle contentBounds = new Rectangle(
			insets.left,
			insets.top,
			band.getWidth() - insets.left - insets.right,
			band.getHeight() - insets.top - insets.bottom);
		assertTrue(contentBounds.contains(buttonBounds),
			() -> "Ribbon button is clipped by its band: button=" + buttonBounds + " content=" + contentBounds);
	}


	private static void rightClick(Robot robot, AbstractButton button) throws Exception {
		Point point = button.getLocationOnScreen();
		robot.mouseMove(point.x + button.getWidth() / 2, point.y + button.getHeight() / 2);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
	}

	private void resizeWindow(int width) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			frame.setSize(width, frame.getHeight());
			frame.validate();
		});
	}

	private static int visibleGroupProxyCount(JPanel host) {
		return (int) UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> button.isShowing()
				&& Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY)))
			.count();
	}

	private record RibbonTail(JScrollPane scrollPane, JButton previousButton, JButton nextButton, JLabel title, AbstractButton command) { }

	private static void assertScrollDescription(AbstractButton button, String key) {
		String description = UsabilityStrings.text(key);
		assertNotEquals(key, description, "scroll direction needs localized text");
		assertEquals(description, button.getToolTipText());
		assertEquals(description, button.getAccessibleContext().getAccessibleName());
		assertEquals(description, button.getAccessibleContext().getAccessibleDescription());
	}

	private static RibbonTail findRibbonTail(JPanel host) throws Exception {
		return onEdt(() -> {
			JButton next = UiComponentWalker.flatten(host).stream()
				.filter(JButton.class::isInstance).map(JButton.class::cast)
				.filter(button -> Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.SCROLL_NEXT_PROPERTY)))
				.findFirst().orElseThrow(() -> new AssertionError("narrow ribbon next control is missing"));
			Container viewportContainer = next.getParent();
			JButton previous = java.util.Arrays.stream(viewportContainer.getComponents())
				.filter(JButton.class::isInstance).map(JButton.class::cast)
				.filter(button -> Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.SCROLL_PREVIOUS_PROPERTY)))
				.findFirst().orElseThrow(() -> new AssertionError("narrow ribbon previous control is missing"));
			JScrollPane scrollPane = java.util.Arrays.stream(viewportContainer.getComponents())
				.filter(JScrollPane.class::isInstance).map(JScrollPane.class::cast)
				.findFirst().orElseThrow(() -> new AssertionError("ribbon next control has no viewport"));
			Component view = scrollPane.getViewport().getView();
			Component lastBand = UiComponentWalker.flatten(view).stream()
				.filter(JComponent.class::isInstance).map(JComponent.class::cast)
				.filter(component -> ModernRibbonPanel.RIBBON_BAND_COMPONENT_NAME.equals(component.getName()))
				.max(java.util.Comparator.comparingInt(component ->
					SwingUtilities.convertRectangle(component.getParent(), component.getBounds(), view).x))
				.orElseThrow(() -> new AssertionError("narrow ribbon has no group bands"));
			JLabel title = java.util.Arrays.stream(((Container) lastBand).getComponents())
				.filter(JLabel.class::isInstance).map(JLabel.class::cast).findFirst()
				.orElseThrow(() -> new AssertionError("last ribbon group has no caption"));
			AbstractButton command = UiComponentWalker.flatten(lastBand).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY)))
				.findFirst().orElseThrow(() -> new AssertionError("last narrow ribbon group has no command proxy"));
			return new RibbonTail(scrollPane, previous, next, title, command);
		});
	}

	private static Rectangle ribbonBounds(Component component) throws Exception {
		return onEdt(() -> SwingUtilities.convertRectangle(component.getParent(), component.getBounds(),
			((JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, component))
				.getViewport().getView()));
	}

	private static Rectangle viewportBounds(JScrollPane scrollPane) throws Exception {
		return onEdt(() -> {
			Point position = scrollPane.getViewport().getViewPosition();
			Dimension extent = scrollPane.getViewport().getExtentSize();
			return new Rectangle(position.x, position.y, extent.width, extent.height);
		});
	}

	private static boolean containsCommand(JPanel host, String commandId) {
		return UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.anyMatch(button -> commandId.equals(button.getActionCommand()));
	}

	private static void doubleClick(Robot robot, AbstractButton button) throws Exception {
		// Separate successive double-click gestures by the operating system's
		// multi-click window so the final click from one gesture cannot combine
		// with the first click of the next gesture.
		robot.delay(600);
		Point point = button.getLocationOnScreen();
		robot.mouseMove(point.x + button.getWidth() / 2, point.y + button.getHeight() / 2);
		for (int click = 0; click < 2; click++) {
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		robot.waitForIdle();
	}

	private static JPopupMenu awaitDisplayModePopup() throws Exception {
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(MenuSelectionManager.defaultManager().getSelectedPath())
			.anyMatch(JPopupMenu.class::isInstance), "ribbon display-mode popup did not open");
		return java.util.Arrays.stream(MenuSelectionManager.defaultManager().getSelectedPath())
			.filter(JPopupMenu.class::isInstance).map(JPopupMenu.class::cast)
			.filter(popup -> ModernRibbonPanel.DISPLAY_MODE_POPUP_NAME.equals(popup.getName()))
			.findFirst().orElseThrow(() -> new AssertionError("unexpected popup opened from ribbon tab"));
	}

	private static AbstractButton firstPopupMenuItem(JPopupMenu popup) {
		return UiComponentWalker.flatten(popup).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).findFirst().orElseThrow();
	}

	private static void assertVisibleRibbonControlsFit(JPanel host, AbstractButton selectedTab) {
		for (Component component : UiComponentWalker.flatten(host)) {
			if (!(component instanceof AbstractButton button) || !button.isShowing() || button == selectedTab)
				continue;
			if (button.getParent() != null && button.getParent().getName() != null
					&& button.getParent().getName().equals(ModernRibbonPanel.RIBBON_BAND_COMPONENT_NAME))
				assertContainedInRibbonBand(button);
		}
		for (Component parent : UiComponentWalker.flatten(host)) {
			if (!(parent instanceof Container container))
				continue;
			List<Component> children = java.util.Arrays.stream(container.getComponents())
				.filter(Component::isShowing).toList();
			for (int first = 0; first < children.size(); first++) {
				for (int second = first + 1; second < children.size(); second++) {
					Component a = children.get(first);
					Component b = children.get(second);
					if (!(a instanceof AbstractButton) || !(b instanceof AbstractButton))
						continue;
					assertTrue(!a.getBounds().intersects(b.getBounds()),
						() -> "high-DPI ribbon controls overlap in " + container.getClass().getSimpleName()
							+ ": " + a.getBounds() + " and " + b.getBounds());
				}
			}
		}
	}

	private static Component findRibbonBand(Component component) {
		for (Component current = component; current != null; current = current.getParent()) {
			if ("microProjectRibbonBand".equals(current.getName())) {
				return current;
			}
		}
		throw new AssertionError("Ribbon band not found for " + component);
	}

	private void captureVisibleRibbon(Robot robot, String fileName) throws Exception {
		captureVisibleRibbon(robot, fileName, 900);
	}

	private void captureVisibleRibbon(Robot robot, String fileName, int minimumWidth) throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		Rectangle[] usableBounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			JComponent rootPane = frame.getRootPane();
			bounds[0] = new Rectangle(rootPane.getLocationOnScreen(), rootPane.getSize());
			Rectangle usable = new Rectangle(rootPane.getGraphicsConfiguration().getBounds());
			Insets screenInsets = Toolkit.getDefaultToolkit().getScreenInsets(rootPane.getGraphicsConfiguration());
			usable.x += screenInsets.left;
			usable.y += screenInsets.top;
			usable.width -= screenInsets.left + screenInsets.right;
			usable.height -= screenInsets.top + screenInsets.bottom;
			// At a fractional scale, Java reports both rectangles in whole logical pixels, rounded from
			// device pixels separately. A root pane that fills the work area from its origin can then end
			// one logical pixel past it: in CI at 125%, 1024x720 device px reads as a work area of 819x576
			// and a root pane of 820x577, and at 150% as 683x480 and 683x481. Accept exactly that
			// rounding remainder, only for an origin-aligned root pane, and nothing at an integer scale.
			java.awt.geom.AffineTransform transform = rootPane.getGraphicsConfiguration().getDefaultTransform();
			Rectangle root = bounds[0];
			if (root.x == usable.x && root.y == usable.y) {
				if (transform.getScaleX() != Math.rint(transform.getScaleX()) && root.width == usable.width + 1)
					usable.width += 1;
				if (transform.getScaleY() != Math.rint(transform.getScaleY()) && root.height == usable.height + 1)
					usable.height += 1;
			}
			usableBounds[0] = usable;
		});
		BufferedImage screenshot = robot.createScreenCapture(bounds[0]);
		Path directory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		Files.createDirectories(directory);
		ImageIO.write(screenshot, "png", directory.resolve(fileName).toFile());
		int screenAwareMinimumWidth = Math.min(minimumWidth,
			Math.max(Math.min(640, usableBounds[0].width), usableBounds[0].width - 64));
		assertTrue(usableBounds[0].contains(bounds[0]),
			"captured ribbon root pane must fit the usable work area: bounds=" + bounds[0] + " usable=" + usableBounds[0]);
		assertTrue(screenshot.getWidth() == bounds[0].width && screenshot.getHeight() == bounds[0].height
			&& screenshot.getWidth() >= screenAwareMinimumWidth && screenshot.getHeight() > 120,
			"captured ribbon is unexpectedly small: " + screenshot.getWidth() + "x" + screenshot.getHeight());
	}

	/** Records whether the Backstage overlay is still attached when a modal command dialog opens. */
	private final class ModalCommandActionMap implements ProjectMenuActionMap {
		private final RecordingActionMap delegate = new RecordingActionMap();
		private String modalActionId;
		private final java.util.concurrent.atomic.AtomicBoolean modalOpened = new java.util.concurrent.atomic.AtomicBoolean();
		private final AtomicReference<Boolean> overlayPresentWhenModalOpened = new AtomicReference<>();

		@Override
		public Action getAction(String key) {
			Action recorded = delegate.getAction(key);
			if (!key.equals(modalActionId)) return recorded;
			return new AbstractAction(key) {
				@Override
				public void actionPerformed(java.awt.event.ActionEvent event) {
					recorded.actionPerformed(event);
					JDialog dialog = new JDialog(frame, "Preferences probe", true);
					dialog.setName("backstageModalCommandProbe");
					dialog.addWindowListener(new java.awt.event.WindowAdapter() {
						@Override public void windowOpened(java.awt.event.WindowEvent event) {
							modalOpened.set(true);
							dialog.dispose();
						}
					});
					// Safety net so a missed windowOpened cannot leave the suite in a modal loop.
					javax.swing.Timer guard = new javax.swing.Timer(10000, e -> dialog.dispose());
					guard.setRepeats(false);
					guard.start();
					dialog.setSize(320, 200);
					dialog.setLocationRelativeTo(frame);
					overlayPresentWhenModalOpened.set(
						namedComponent(frame.getRootPane(), "officeBackstageOverlay") != null);
					try {
						dialog.setVisible(true);
					} finally {
						guard.stop();
					}
				}
			};
		}

		@Override
		public String getStringFromAction(Action action) {
			return delegate.getStringFromAction(action);
		}

		int count(String actionId) {
			return delegate.count(actionId);
		}
	}

	private static final class RecordingActionMap implements ProjectMenuActionMap {
		private final Map<String, Integer> counts = new HashMap<>();
		private final Map<String, Action> actions = new HashMap<>();

		@Override
		public Action getAction(String key) {
			return actions.computeIfAbsent(key, actionId -> new AbstractAction(actionId) {
				@Override
				public void actionPerformed(java.awt.event.ActionEvent event) {
					counts.merge(actionId, 1, Integer::sum);
				}
			});
		}

		@Override
		public String getStringFromAction(Action action) {
			Object value = action.getValue(Action.NAME);
			return value == null ? "" : value.toString();
		}

		int count(String actionId) {
			return counts.getOrDefault(actionId, 0);
		}
	}
}
