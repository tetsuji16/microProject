/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import javax.imageio.ImageIO;

import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.RibbonGuiEnvironment;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.util.Environment;

class OfficeChromeRibbonDisplayGuiAcceptanceTest {
	private JFrame frame;
	private MainRibbonFrame persistedFrame;
	private boolean originalQuickAccessVisible;
	private String originalQuickAccessCommandsSetting;
	private RibbonDisplayMode originalRibbonDisplayMode;
	private boolean previousNewLook;

	@org.junit.jupiter.api.BeforeEach
	void configureRibbonEnvironment() {
		previousNewLook = Environment.isNewLook();
		originalRibbonDisplayMode = RibbonDisplayPreferences.load();
		originalQuickAccessVisible = RibbonDisplayPreferences.loadQuickAccessVisible();
		originalQuickAccessCommandsSetting = java.util.prefs.Preferences
			.userNodeForPackage(RibbonDisplayPreferences.class).get("ribbonQuickAccessCommands", null);
		RibbonGuiEnvironment.initialize();
	}

	@AfterEach
	void closeWindow() throws Exception {
		if (frame != null) SwingUtilities.invokeAndWait(() -> frame.dispose());
		if (persistedFrame != null) SwingUtilities.invokeAndWait(() -> persistedFrame.dispose());
		com.microproject.ui.ribbon.RibbonDisplayPreferences.saveQuickAccessVisible(originalQuickAccessVisible);
		java.util.prefs.Preferences quickAccessPreferences = java.util.prefs.Preferences
			.userNodeForPackage(RibbonDisplayPreferences.class);
		if (originalQuickAccessCommandsSetting == null) quickAccessPreferences.remove("ribbonQuickAccessCommands");
		else quickAccessPreferences.put("ribbonQuickAccessCommands", originalQuickAccessCommandsSetting);
		if (originalRibbonDisplayMode != null) RibbonDisplayPreferences.save(originalRibbonDisplayMode);
		Environment.setNewLook(previousNewLook);
	}

	@Test
	void titleBarDisplayOptionsPhysicallySwitchBetweenAllRibbonModes() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		originalQuickAccessVisible = com.microproject.ui.ribbon.RibbonDisplayPreferences.loadQuickAccessVisible();
		com.microproject.ui.ribbon.RibbonDisplayPreferences.saveQuickAccessVisible(true);
		var recorder = com.microproject.ui.testsupport.GuiRunRecorder.current();
		int fixtureViolationsBefore = recorder.count("edt-violation");
		RibbonDisplayFixture fixture = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(() -> {
			MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
			JPanel ribbonHost = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
			RibbonController ribbon = (RibbonController) ribbonHost.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
			JPanel documentSurface = new JPanel();
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
			return new RibbonDisplayFixture(manager, ribbonHost, ribbon, documentSurface);
		});
		assertEquals(fixtureViolationsBefore, recorder.count("edt-violation"),
			"test fixture ribbon construction and display setup must stay on the EDT");
		MenuManager manager = fixture.manager();
		JPanel ribbonHost = fixture.ribbonHost();
		RibbonController ribbon = fixture.ribbon();
		JPanel documentSurface = fixture.documentSurface();
		SwingUtilities.invokeAndWait(() -> {
			frame = new MainRibbonFrame("Office chrome ribbon display acceptance", "");
			frame.setDefaultCloseOperation(javax.swing.WindowConstants.DISPOSE_ON_CLOSE);
			OfficeChromePanel chrome = new OfficeChromePanel(frame, manager, ribbonHost, () -> { }, AutoSaveControl.DISABLED);
			((MainRibbonFrame) frame).setRibbonPanel(chrome);
			frame.getContentPane().add(documentSurface, BorderLayout.CENTER);
			frame.setSize(1200, 500);
			frame.setLocationByPlatform(true);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
			frame.toFront();
			frame.requestFocus();
		});
		positionFrameForPhysicalHits(frame);
		OfficeChromePanel chrome = (OfficeChromePanel) ((MainRibbonFrame) frame).getRibbonPanel();
		AbstractButton options = findShowingButton(chrome, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		GuiAcceptanceSupport.await(frame::isActive, "office chrome test window did not become active");
		GuiAcceptanceSupport.await(() -> options.isShowing()
			&& options.getWidth() > 0 && options.getHeight() > 0,
			"title-bar display options button did not become laid out");
		java.awt.Component searchBox = findComponent(chrome, OfficeChromePanel.SEARCH_BOX_NAME);
		assertTrue(searchBox.isShowing(), "the centered title-bar search field should be visible at the production test width");
		assertTrue(SwingUtilities.isDescendingFrom(searchBox, chrome.getHeaderComponent()),
			"the search field should share the title-bar row with QAT and window controls");
		assertFalse(SwingUtilities.isDescendingFrom(searchBox, ribbonHost),
			"the search field must not occupy the ribbon tab row");
		AbstractButton initialTaskTab = ribbonTab(ribbonHost, "TaskRibbonTask");
		click(robot, initialTaskTab);
		assertTrue(initialTaskTab.isSelected(), "the production ribbon screenshot should show its active Task tab");
		capture(robot, "ribbon-display-initial");
		assertTrue(OfficeChromePanel.RIBBON_SURFACE_NAME.equals(options.getParent().getParent().getName()),
			"ribbon display options should be placed at the ribbon surface's lower-right edge");
		Rectangle surfaceBounds = bounds(chrome, OfficeChromePanel.RIBBON_SURFACE_NAME);
		Rectangle buttonBounds = bounds(chrome, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME);
		assertTrue(buttonBounds.getMaxX() >= surfaceBounds.getMaxX() - 80,
			"ribbon display options are not aligned with the window's right edge: surface="
				+ surfaceBounds + ", button=" + buttonBounds);
		assertTrue(buttonBounds.getY() >= surfaceBounds.getY(),
			"ribbon display options should appear at the lower-right of the ribbon surface: surface="
				+ surfaceBounds + ", button=" + buttonBounds);
		robot.waitForIdle();
		click(robot, options);
		JPopupMenu optionsPopup = displayOptionsPopup();
		assertEquals(8, optionsPopup.getComponentCount(),
			"display options should contain heading, three modes, separator, QAT visibility, customization, and reset commands");
		assertEquals(UsabilityStrings.text("chrome.ribbonShow"), ((javax.swing.JLabel) optionsPopup.getComponent(0)).getText());
		assertEquals(UsabilityStrings.text("chrome.ribbonAutoHide"), ((AbstractButton) optionsPopup.getComponent(1)).getText());
		assertEquals(UsabilityStrings.text("chrome.ribbonTabsOnly"), ((AbstractButton) optionsPopup.getComponent(2)).getText());
		assertEquals(UsabilityStrings.text("chrome.ribbonAlwaysShow"), ((AbstractButton) optionsPopup.getComponent(3)).getText());
		assertTrue(((AbstractButton) optionsPopup.getComponent(3)).isSelected(),
			"Always show Ribbon should be selected in the default display state");
		assertTrue(optionsPopup.getComponent(4) instanceof JPopupMenu.Separator);
		assertEquals(UsabilityStrings.text("chrome.ribbonHideQuickAccess"), ((AbstractButton) optionsPopup.getComponent(5)).getText());
		assertEquals(UsabilityStrings.text("chrome.customizeQuickAccess"), ((AbstractButton) optionsPopup.getComponent(6)).getText());
		assertEquals(UsabilityStrings.text("chrome.resetQuickAccess"), ((AbstractButton) optionsPopup.getComponent(7)).getText());
		assertPopupFitsWindow(optionsPopup, frame);
		capture(robot, "ribbon-display-options-popup");
		click(robot, options);
		awaitDisplayOptionsClosed("clicking Display Options again must close the menu, not replace it");
		click(robot, options);
		displayOptionsPopup();
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		robot.waitForIdle();
		awaitDisplayOptionsClosed("Escape must dismiss Display Options without selecting a mode");
		click(robot, options);
		displayOptionsPopup();
		var search = findComponent(chrome, OfficeChromePanel.SEARCH_FIELD_NAME);
		click(robot, search);
		awaitDisplayOptionsClosed("an outside click must dismiss Display Options");
		GuiAcceptanceSupport.await(search::isFocusOwner, "outside target must retain focus");
		Rectangle optionsOnScreen = new Rectangle(options.getLocationOnScreen(), options.getSize());
		BufferedImage notFocused = robot.createScreenCapture(optionsOnScreen);
		// From a real outside focus target, reach the visible opener using only keyboard traversal.
		for (int step = 0; step < 80 && !options.isFocusOwner(); step++) {
			pressKey(robot, KeyEvent.VK_TAB);
			if (search.isFocusOwner()) break; // one entire focus cycle
		}
		assertTrue(options.isFocusOwner(), "Display Options must be reachable from the search field by Tab");
		GuiAcceptanceSupport.await(() -> edgePixelsChanged(notFocused, robot.createScreenCapture(optionsOnScreen))
			> optionsOnScreen.width, "keyboard focus must have a visible ring on the actual button");
		pressKey(robot, KeyEvent.VK_SPACE);
		displayOptionsPopup();
		pressKey(robot, KeyEvent.VK_ESCAPE);
		awaitDisplayOptionsClosed("keyboard Escape must dismiss Display Options");
		GuiAcceptanceSupport.await(options::isFocusOwner, "Escape must return keyboard focus to the opener");
		pressKey(robot, KeyEvent.VK_SPACE);
		displayOptionsPopup();
		pressKey(robot, KeyEvent.VK_ESCAPE);
		awaitDisplayOptionsClosed("the keyboard must reopen and dismiss the menu without clicking");
		assertEquals(RibbonDisplayMode.ALWAYS_SHOW, ribbon.getRibbonDisplayMode());
		assertTrue(RibbonDisplayPreferences.loadQuickAccessVisible());
		click(robot, options);
		displayOptionsPopup();

		click(robot, popupItem(UsabilityStrings.text("chrome.ribbonTabsOnly")));
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.TABS_ONLY,
			"title-bar display options did not switch to tabs-only mode");
		assertTrue(!ribbon.isCommandSurfaceVisible());
		capture(robot, "ribbon-display-tabs-only");

		GuiAcceptanceSupport.await(options::isShowing,
			"title-bar display options became unreachable after collapsing the command bands");
		click(robot, options);
		click(robot, popupItem(UsabilityStrings.text("chrome.ribbonAlwaysShow")));
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.ALWAYS_SHOW,
			"title-bar display options did not restore the command surface");
		assertTrue(ribbon.isCommandSurfaceVisible());

		click(robot, findShowingButton(chrome, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME));
		AbstractButton autoHide = popupItem(UsabilityStrings.text("chrome.ribbonAutoHide"));
		assertTrue(!autoHide.isSelected(), "auto-hide should not be selected before the user chooses it");
		click(robot, autoHide);
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.AUTO_HIDE,
			"title-bar display options did not select auto-hide");
		GuiAcceptanceSupport.await(() -> !((javax.swing.JComponent) ribbon).isVisible(),
			"auto-hide must hide the ribbon surface while leaving window chrome available");
		capture(robot, "ribbon-display-auto-hide");

		click(robot, findShowingButton(chrome, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME));
		GuiAcceptanceSupport.await(() -> ((javax.swing.JComponent) ribbon).isVisible()
			&& ribbon.isCommandSurfaceVisible() && ribbon.getRibbonDisplayMode() == RibbonDisplayMode.AUTO_HIDE,
			"the Office More control must temporarily reveal the auto-hidden ribbon without changing its saved mode");
		awaitDisplayOptionsClosed("the first Auto-hide activation must only reveal the ribbon");
		capture(robot, "ribbon-display-auto-hide-temporary-reveal");
		AbstractButton taskTab = ribbonTab(ribbonHost, "TaskRibbonTask");
		click(robot, taskTab);
		GuiAcceptanceSupport.await(() -> taskTab.isSelected() && ribbon.isCommandSurfaceVisible(),
			"interacting with a ribbon tab must keep a temporary Auto-hide reveal open");
		click(robot, documentSurface);
		GuiAcceptanceSupport.await(() -> !((javax.swing.JComponent) ribbon).isVisible()
			&& ribbon.getRibbonDisplayMode() == RibbonDisplayMode.AUTO_HIDE,
			"returning to the document must dismiss the temporary reveal and preserve Auto-hide");
		capture(robot, "ribbon-display-auto-hide-return-to-document");
		pressAlt(robot);
		GuiAcceptanceSupport.await(() -> ((javax.swing.JComponent) ribbon).isVisible()
			&& ribbon.isCommandSurfaceVisible() && ribbon.getRibbonDisplayMode() == RibbonDisplayMode.AUTO_HIDE,
			"physical Alt key did not temporarily reveal the Auto-hide ribbon");
		capture(robot, "ribbon-display-auto-hide-alt-reveal");
		click(robot, documentSurface);
		GuiAcceptanceSupport.await(() -> !((javax.swing.JComponent) ribbon).isVisible()
			&& ribbon.getRibbonDisplayMode() == RibbonDisplayMode.AUTO_HIDE,
			"returning to the document after Alt reveal must restore Auto-hide");

		click(robot, findShowingButton(chrome, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME));
		GuiAcceptanceSupport.await(() -> ((javax.swing.JComponent) ribbon).isVisible()
			&& ribbon.isCommandSurfaceVisible(), "the Office More control did not reveal the ribbon again");
		click(robot, findShowingButton(chrome, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME));
		AbstractButton selectedAutoHide = popupItem(UsabilityStrings.text("chrome.ribbonAutoHide"));
		assertTrue(selectedAutoHide.isSelected(), "display options must identify the active auto-hide mode");
		capture(robot, "ribbon-display-options-auto-hide-selected");
		click(robot, popupItem(UsabilityStrings.text("chrome.ribbonAlwaysShow")));
		GuiAcceptanceSupport.await(() -> ribbon.getRibbonDisplayMode() == RibbonDisplayMode.ALWAYS_SHOW
			&& ((javax.swing.JComponent) ribbon).isVisible() && ribbon.isCommandSurfaceVisible(),
			"display options did not restore the auto-hidden ribbon");
		capture(robot, "ribbon-display-always-show-restored");

		click(robot, findShowingButton(chrome, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME));
		click(robot, popupItem(UsabilityStrings.text("chrome.ribbonHideQuickAccess")));
		GuiAcceptanceSupport.await(() -> !findComponent(chrome, OfficeChromePanel.QUICK_ACCESS_COMMANDS_NAME)
			.isVisible(), "Quick Access Toolbar commands did not hide");
		assertTrue(!com.microproject.ui.ribbon.RibbonDisplayPreferences.loadQuickAccessVisible(),
			"Quick Access Toolbar visibility should persist as a user preference");
		click(robot, findShowingButton(chrome, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME));
		click(robot, popupItem(UsabilityStrings.text("chrome.ribbonShowQuickAccess")));
		assertTrue(com.microproject.ui.ribbon.RibbonDisplayPreferences.loadQuickAccessVisible(),
			"Quick Access Toolbar should be restorable from display options");
	}

	@Test
	void quickAccessCustomizeItemOpensTheQuickAccessCategoryThroughTheOptionsCommand() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		java.util.List<String> optionsCommands = new java.util.concurrent.CopyOnWriteArrayList<>();
		var recorder = com.microproject.ui.testsupport.GuiRunRecorder.current();
		int fixtureViolationsBefore = recorder.count("edt-violation");
		QuickAccessDisplayFixture fixture = com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt(() -> {
			MenuManager manager = MenuManager.getInstance(new com.microproject.ui.menu.ProjectMenuActionMap() {
				@Override
				public javax.swing.Action getAction(String key) {
					return new javax.swing.AbstractAction(key) {
						private static final long serialVersionUID = 1L;
						@Override
						public void actionPerformed(java.awt.event.ActionEvent event) {
							optionsCommands.add(key + ":" + event.getActionCommand());
						}
					};
				}

				@Override
				public String getStringFromAction(javax.swing.Action action) {
					Object value = action.getValue(javax.swing.Action.NAME);
					return value == null ? "" : value.toString();
				}
			});
			JPanel ribbonHost = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
			return new QuickAccessDisplayFixture(new OfficeChromePanel(manager, ribbonHost, () -> { }));
		});
		assertEquals(fixtureViolationsBefore, recorder.count("edt-violation"),
			"test fixture ribbon shell construction must stay on the EDT");
		OfficeChromePanel chrome = fixture.chrome();
		SwingUtilities.invokeAndWait(() -> {
			frame = new JFrame("Quick Access customization acceptance");
			frame.add(chrome, BorderLayout.NORTH);
			frame.setSize(1200, 500);
			frame.setLocationByPlatform(true);
			frame.setAlwaysOnTop(true);
			frame.setVisible(true);
			frame.toFront();
		});
		positionFrameForPhysicalHits(frame);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		GuiAcceptanceSupport.await(frame::isActive, "Quick Access acceptance window did not become active");
		click(robot, findShowingButton(chrome, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME));
		click(robot, popupItem(UsabilityStrings.text("chrome.customizeQuickAccess")));
		String expected = "GeneralOptions:" + com.microproject.ui.dialog.PreferencesDialogBox.CATEGORY_QUICK_ACCESS;
		GuiAcceptanceSupport.await(() -> optionsCommands.contains(expected),
			"the customize item did not run the Options command with the Quick Access category: " + optionsCommands);
		assertEquals(java.util.List.of(expected), optionsCommands, "exactly the Options command must have run");
	}

	@Test
	void productionShellRestoresTheSavedRibbonModeWhenCreatedAgain() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		persistedFrame = createProductionRibbonFrame(manager, "Ribbon preference first shell");
		JPanel firstShell = persistedFrame.getRibbonPanel();
		AbstractButton options = findShowingButton(firstShell, OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_NAME);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		GuiAcceptanceSupport.await(persistedFrame::isActive, "first production ribbon window did not become active");
		click(robot, options);
		click(robot, popupItem(UsabilityStrings.text("chrome.ribbonTabsOnly")));
		GuiAcceptanceSupport.await(() -> RibbonDisplayPreferences.load() == RibbonDisplayMode.TABS_ONLY,
			"production shell did not persist the selected Tabs Only mode");
		RibbonController firstRibbon = ribbonController(firstShell);
		assertEquals(RibbonDisplayMode.TABS_ONLY, firstRibbon.getRibbonDisplayMode());
		assertFalse(firstRibbon.isCommandSurfaceVisible(), "Tabs Only must hide command bands in the first shell");

		SwingUtilities.invokeAndWait(() -> {
			persistedFrame.dispose();
			persistedFrame = null;
		});
		persistedFrame = createProductionRibbonFrame(manager, "Ribbon preference recreated shell");
		RibbonController restoredRibbon = ribbonController(persistedFrame.getRibbonPanel());
		GuiAcceptanceSupport.await(() -> restoredRibbon.getRibbonDisplayMode() == RibbonDisplayMode.TABS_ONLY,
			"new production shell did not load the saved ribbon display mode");
		assertFalse(restoredRibbon.isCommandSurfaceVisible(),
			"the recreated shell must render Tabs Only, not merely retain the preference value");
	}

	@Test
	void customRibbonTabButtonRunsTheCanonicalCommandAndRebuildKeepsTheSelectedTab() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		java.util.prefs.Preferences preferences = java.util.prefs.Preferences.userNodeForPackage(RibbonDisplayPreferences.class);
		String previousCustomization = preferences.get("ribbonCustomization", null);
		boolean previousNewLook = Environment.isNewLook();
		RibbonDisplayPreferences.saveRibbonCustomization(com.microproject.ui.ribbon.RibbonCustomization.none());
		RibbonDisplayPreferences.resetQuickAccessCommands();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		try {
			com.microproject.undo.DataFactoryUndoController undo = new com.microproject.undo.DataFactoryUndoController();
			com.microproject.model.task.Project project = com.microproject.model.task.Project.createProject(
				com.microproject.model.resource.ResourcePool.createRourcePool("ribbon-customization-acceptance", undo), undo);
			project.initialize(false, false);
			project.recalculate();
			undo.clear();
			SwingUtilities.invokeAndWait(() -> {
				persistedFrame = new MainRibbonFrame("Ribbon customization render acceptance", null);
				persistedFrame.setGraphicManager(new com.microproject.ui.frame.GraphicManager(persistedFrame));
				persistedFrame.getGraphicManager().initView();
				persistedFrame.getGraphicManager().addProjectFrame(project);
				persistedFrame.setSize(1200, 700);
				persistedFrame.setLocationByPlatform(true);
				persistedFrame.setAlwaysOnTop(true);
				persistedFrame.setVisible(true);
				persistedFrame.toFront();
			});
			GuiAcceptanceSupport.await(persistedFrame::isShowing, "customization acceptance window did not become visible");
			positionFrameForPhysicalHits(persistedFrame);
			Robot robot = new com.microproject.ui.testsupport.GuiRobot();
			robot.setAutoDelay(40);
			GuiAcceptanceSupport.await(persistedFrame::isActive, "customization acceptance window did not become active");

			// Default tab first: this is the reference result of the command.
			int before = taskCount(project);
			click(robot, com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot, persistedFrame, "RibbonInsertMilestone"));
			GuiAcceptanceSupport.await(() -> taskCount(project) == before + 1, "default Insert Milestone did not add a task");
			assertEquals(1, undo.getEditNames().size(), "the default button must post one Undo entry");
			undo.undo();
			GuiAcceptanceSupport.await(() -> taskCount(project) == before, "Undo did not remove the milestone");
			undo.clear();

			// Save a customization and rebuild the open ribbon, as the settings dialog does after a save.
			RibbonDisplayPreferences.saveRibbonCustomization(new com.microproject.ui.ribbon.RibbonCustomization(
				java.util.List.of(), java.util.Set.of("HelpRibbonTask"), java.util.List.of(
					new com.microproject.ui.ribbon.RibbonCustomization.CustomTab("gui-custom-tab", "My Tab", java.util.List.of(
						new com.microproject.ui.ribbon.RibbonCustomization.CustomGroup("gui-custom-group", "Mine",
							java.util.List.of("RibbonInsertMilestone"))))), java.util.Map.of()));
			click(robot, ribbonTab(persistedFrame.getRibbonPanel(), "ViewRibbonTask"));
			com.microproject.ui.shell.MicroProjectShell.rebuildOpenRibbons();
			GuiAcceptanceSupport.await(() -> ribbonController(persistedFrame.getRibbonPanel()) != null
				&& "ViewRibbonTask".equals(ribbonController(persistedFrame.getRibbonPanel()).getSelectedTabId())
				&& hasRibbonTab(persistedFrame.getRibbonPanel(), "gui-custom-tab"),
				"rebuild did not show the custom tab while keeping the selected View tab");
			assertFalse(hasRibbonTab(persistedFrame.getRibbonPanel(), "HelpRibbonTask"), "a hidden default tab must not be shown");
			positionFrameForPhysicalHits(persistedFrame);

			click(robot, ribbonTab(persistedFrame.getRibbonPanel(), "gui-custom-tab"));
			AbstractButton custom = com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot, persistedFrame, "RibbonInsertMilestone");
			click(robot, custom);
			GuiAcceptanceSupport.await(() -> taskCount(project) == before + 1, "custom-tab button did not add a task");
			assertEquals(1, undo.getEditNames().size(), "the custom-tab button must post the same single Undo entry");
			undo.undo();
			GuiAcceptanceSupport.await(() -> taskCount(project) == before, "Undo did not remove the milestone added by the custom tab");

			// Removing the customization drops the custom tab; the selected tab is gone, so Task is selected.
			RibbonDisplayPreferences.saveRibbonCustomization(com.microproject.ui.ribbon.RibbonCustomization.none());
			com.microproject.ui.shell.MicroProjectShell.rebuildOpenRibbons();
			GuiAcceptanceSupport.await(() -> ribbonController(persistedFrame.getRibbonPanel()) != null
				&& "TaskRibbonTask".equals(ribbonController(persistedFrame.getRibbonPanel()).getSelectedTabId())
				&& !hasRibbonTab(persistedFrame.getRibbonPanel(), "gui-custom-tab"),
				"rebuild without the custom tab did not fall back to the Task tab");
		} finally {
			Environment.setNewLook(previousNewLook);
			if (previousCustomization == null) preferences.remove("ribbonCustomization");
			else preferences.put("ribbonCustomization", previousCustomization);
		}
	}

	private static int taskCount(com.microproject.model.task.Project project) {
		int count = 0;
		java.util.Iterator<com.microproject.model.task.Task> iterator = project.getTaskOutlineIterator();
		while (iterator.hasNext()) {
			iterator.next();
			count++;
		}
		return count;
	}

	private static boolean hasRibbonTab(JPanel root, String tabId) {
		return UiComponentWalker.flatten(root).stream().filter(AbstractButton.class::isInstance)
			.anyMatch(button -> tabId.equals(((javax.swing.JComponent) button)
				.getClientProperty(com.microproject.ui.ribbon.ModernRibbonPanel.TAB_ID_PROPERTY)));
	}

	private MainRibbonFrame createProductionRibbonFrame(MenuManager manager, String title) throws Exception {
		MainRibbonFrame[] created = new MainRibbonFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			MainRibbonFrame next = new MainRibbonFrame(title, "");
			persistedFrame = next;
			MicroProjectShell.installRibbonShell(next, manager, () -> { });
			next.getContentPane().add(new JPanel(), java.awt.BorderLayout.CENTER);
			next.setSize(1200, 500);
			next.setLocationByPlatform(true);
			next.setAlwaysOnTop(true);
			next.setVisible(true);
			next.toFront();
			created[0] = next;
		});
		GuiAcceptanceSupport.await(created[0]::isShowing, "production ribbon shell did not become visible");
		positionFrameForPhysicalHits(created[0]);
		return created[0];
	}

	private static RibbonController ribbonController(JPanel shell) {
		Object controller = shell.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		if (controller instanceof RibbonController ribbon) return ribbon;
		throw new AssertionError("production shell does not expose its ribbon controller");
	}

	private static AbstractButton popupItem(String text) throws Exception {
		JPopupMenu popup = displayOptionsPopup();
		AbstractButton item = UiComponentWalker.flatten(popup).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
		GuiAcceptanceSupport.await(item::isShowing, "ribbon display menu item did not become visible: " + text);
		return item;
	}

	private static AbstractButton findShowingButton(JPanel root, String name) {
		return UiComponentWalker.flatten(root).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(button -> name.equals(button.getName()) && button.isShowing())
			.findFirst().orElseThrow();
	}

	private static AbstractButton ribbonTab(JPanel root, String tabId) {
		return UiComponentWalker.flatten(root).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast)
			.filter(button -> tabId.equals(((javax.swing.JComponent) button)
				.getClientProperty(com.microproject.ui.ribbon.ModernRibbonPanel.TAB_ID_PROPERTY)))
			.findFirst().orElseThrow();
	}

	private static java.awt.Component findComponent(JPanel root, String name) {
		return UiComponentWalker.flatten(root).stream().filter(candidate -> name.equals(candidate.getName()))
			.findFirst().orElseThrow();
	}

	private static <T extends java.awt.Component> T findVisibleComponent(String name, Class<T> type) throws Exception {
		java.util.concurrent.atomic.AtomicReference<T> found = new java.util.concurrent.atomic.AtomicReference<>();
		GuiAcceptanceSupport.await(() -> {
			try {
				SwingUtilities.invokeAndWait(() -> found.set(java.util.Arrays.stream(java.awt.Window.getWindows())
					.filter(java.awt.Window::isShowing)
					.flatMap(window -> UiComponentWalker.flatten(window).stream())
					.filter(type::isInstance).map(type::cast)
					.filter(component -> name.equals(component.getName()) && component.isShowing())
					.findFirst().orElse(null)));
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException("Interrupted while querying the Swing component tree", interrupted);
			} catch (java.lang.reflect.InvocationTargetException failure) {
				throw new IllegalStateException("Swing component lookup failed", failure.getCause());
			}
			return found.get() != null;
		}, "Visible GUI component did not appear: " + name);
		return found.get();
	}

	private static void scrollIntoView(Robot robot, java.awt.Component component) throws Exception {
		JScrollPane[] scrollPanes = new JScrollPane[1];
		int[] rowHeight = new int[1];
		int[] unitIncrement = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			scrollPanes[0] = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, component);
			rowHeight[0] = component.getPreferredSize().height;
			if (scrollPanes[0] != null)
				unitIncrement[0] = scrollPanes[0].getVerticalScrollBar().getUnitIncrement();
		});
		JScrollPane scrollPane = scrollPanes[0];
		assertTrue(scrollPane != null, "the Quick Access choices must be in a scrollable list");
		assertTrue(unitIncrement[0] >= rowHeight[0],
			"mouse-wheel scrolling must advance at least one Quick Access row: unit="
				+ unitIncrement[0] + ", row=" + rowHeight[0]);
		JViewport viewport = scrollPane.getViewport();
		int[] lastScrollValue = new int[1];
		int[] lastScrollMaximum = new int[1];
		for (int attempt = 0; attempt < 80; attempt++) {
			Rectangle[] viewportBounds = new Rectangle[1];
			Rectangle[] componentBounds = new Rectangle[1];
			SwingUtilities.invokeAndWait(() -> {
				viewportBounds[0] = new Rectangle(viewport.getLocationOnScreen(), viewport.getSize());
				componentBounds[0] = new Rectangle(component.getLocationOnScreen(), component.getSize());
				lastScrollValue[0] = scrollPane.getVerticalScrollBar().getValue();
				lastScrollMaximum[0] = scrollPane.getVerticalScrollBar().getMaximum();
			});
			if (componentBounds[0].y >= viewportBounds[0].y
					&& componentBounds[0].getMaxY() <= viewportBounds[0].getMaxY()) return;
			Point scrollPoint = new Point(viewportBounds[0].x + viewportBounds[0].width / 2,
				viewportBounds[0].y + viewportBounds[0].height / 2);
			robot.mouseMove(scrollPoint.x, scrollPoint.y);
			robot.mouseWheel(componentBounds[0].getMaxY() > viewportBounds[0].getMaxY() ? 1 : -1);
			robot.waitForIdle();
		}
		throw new AssertionError("Quick Access choice did not enter the visible scroll viewport: "
			+ component.getName() + " (scroll=" + lastScrollValue[0] + "/" + lastScrollMaximum[0] + ")");
	}

	private static int edgePixelsChanged(BufferedImage before, BufferedImage after) {
		int changed = 0;
		for (int y = 0; y < before.getHeight(); y++) {
			for (int x = 0; x < before.getWidth(); x++) {
				if ((x < 4 || y < 4 || x >= before.getWidth() - 4 || y >= before.getHeight() - 4)
					&& before.getRGB(x, y) != after.getRGB(x, y)) changed++;
			}
		}
		return changed;
	}

	private static void pressKey(Robot robot, int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
		robot.waitForIdle();
	}

	private static void awaitDisplayOptionsClosed(String message) throws Exception {
		// The dismissed popup object may be replaced by a different visible one; inspect the live menu path.
		GuiAcceptanceSupport.await(() -> Arrays.stream(MenuSelectionManager.defaultManager().getSelectedPath())
			.noneMatch(entry -> entry instanceof JPopupMenu popup && popup.isShowing()
				&& OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_POPUP_NAME.equals(popup.getName())), message);
	}

	private static JPopupMenu displayOptionsPopup() throws Exception {
		GuiAcceptanceSupport.await(() -> Arrays.stream(MenuSelectionManager.defaultManager().getSelectedPath())
			.anyMatch(JPopupMenu.class::isInstance), "ribbon display options popup did not open");
		JPopupMenu popup = Arrays.stream(MenuSelectionManager.defaultManager().getSelectedPath())
			.filter(JPopupMenu.class::isInstance).map(JPopupMenu.class::cast)
			.filter(candidate -> OfficeChromePanel.RIBBON_DISPLAY_OPTIONS_POPUP_NAME.equals(candidate.getName()))
			.findFirst().orElseThrow();
		return popup;
	}

	private static void assertPopupFitsWindow(JPopupMenu popup, JFrame frame) throws Exception {
		Rectangle[] popupBounds = new Rectangle[1];
		Rectangle[] frameBounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			popupBounds[0] = new Rectangle(popup.getLocationOnScreen(), popup.getSize());
			frameBounds[0] = new Rectangle(frame.getLocationOnScreen(), frame.getSize());
		});
		assertTrue(frameBounds[0].contains(popupBounds[0]),
			() -> "ribbon display options popup is clipped by its window: popup=" + popupBounds[0]
				+ " window=" + frameBounds[0]);
	}

	private static Rectangle bounds(JPanel root, String name) throws Exception {
		java.awt.Component component = UiComponentWalker.flatten(root).stream()
			.filter(candidate -> name.equals(candidate.getName()) && candidate.isShowing()).findFirst().orElseThrow();
		Rectangle[] result = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> result[0] = new Rectangle(component.getLocationOnScreen(), component.getSize()));
		return result[0];
	}

	private static void click(Robot robot, java.awt.Component button) throws Exception {
		WindowAcceptanceAssertions.clickComponent(robot, button);
	}

	private static void positionFrameForPhysicalHits(JFrame target) throws Exception {
		SwingUtilities.invokeAndWait(() -> WindowBoundsSupport.fitWithinUsableScreen(target));
		WindowAcceptanceAssertions.assertWithinUsableWorkArea(target, "office chrome ribbon display window");
	}

	private static void pressAlt(Robot robot) {
		robot.keyPress(KeyEvent.VK_ALT);
		robot.keyRelease(KeyEvent.VK_ALT);
		robot.waitForIdle();
	}

	private void capture(Robot robot, String name) throws Exception {
		robot.waitForIdle();
		robot.delay(250);
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = new Rectangle(frame.getLocationOnScreen(), frame.getSize()));
		BufferedImage image = robot.createScreenCapture(bounds[0]);
		Path directory = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		Files.createDirectories(directory);
		String environment = (System.getProperty("user.language", "unknown") + "-"
			+ System.getProperty("sun.java2d.uiScale", "default")).replaceAll("[^A-Za-z0-9_.-]", "_");
		ImageIO.write(image, "png", directory.resolve(name + "-" + environment + ".png").toFile());
	}

	private record RibbonDisplayFixture(MenuManager manager, JPanel ribbonHost, RibbonController ribbon,
		JPanel documentSurface) { }

	private record QuickAccessDisplayFixture(OfficeChromePanel chrome) { }
}
