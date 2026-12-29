/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

import javax.swing.AbstractButton;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.task.Project;
import com.microproject.model.resource.ResourcePool;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.RibbonGuiEnvironment;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Compare physical KeyTip and pointer routes against the live project and its views. */
class RibbonKeyTipGuiAcceptanceTest {
    private MainRibbonFrame frame;
    private GraphicManager manager;
    private Project project;
    private DataFactoryUndoController undo;
    private Robot robot;
    private ModernRibbonPanel ribbon;
    private RibbonDisplayMode previousMode;
    private GuiProjectWindow projectWindow;

    private void openProject() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Desktop session required");
        undo = new DataFactoryUndoController();
        project = Project.createProject(ResourcePool.createRourcePool("keytip-acceptance", undo), undo);
        project.initialize(false, false);
        project.createScriptedTask().setName("KeyTip task");
        project.recalculate();
        undo.clear();
        projectWindow = GuiProjectWindow.open(project);
        frame = projectWindow.window();
        manager = projectWindow.manager();
        robot = projectWindow.robot();
        // The window is active already. A second click on its title bar would be a double-click, which maximizes it.
        ribbon = (ModernRibbonPanel) frame.getRibbonPanel().getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
    }

    @AfterEach
    void closeProject() throws Exception {
        if (projectWindow != null) projectWindow.close();
    }

    @Test
    void altHTaskInsertMatchesMouseAndUndo() throws Exception {
        openProject();
        Point taskCell = onEdt(() -> {
            var sheet = manager.getCurrentFrame().getActiveSpreadSheet();
            var cell = sheet.getCellRect(0, 0, true);
            var location = sheet.getLocationOnScreen();
            return new Point(location.x + cell.x + cell.width / 2, location.y + cell.y + cell.height / 2);
        });
        robot.mouseMove(taskCell.x, taskCell.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "task cell selection");
        var parent = onEdt(() -> manager.getCurrentFrame().getActiveSpreadSheet().getSelectedNodes().get(0).getParent());
        int count = onEdt(parent::getChildCount);
        String originalName = onEdt(() -> project.getTaskList().get(0).getName());
        assertFalse(onEdt(undo::canUndo));
        keys("HIN");
        GuiAcceptanceSupport.await(() -> {
            try { return onEdt(parent::getChildCount) == count + 1; }
            catch (Exception failure) { throw new AssertionError(failure); }
        }, "KeyTip must insert one row");
        assertEquals(originalName, onEdt(() -> project.getTaskList().get(0).getName()));
        assertTrue(onEdt(undo::canUndo));
        onEdt(() -> { undo.undo(); return null; });
        assertEquals(count, onEdt(parent::getChildCount));
        assertFalse(onEdt(undo::canUndo), "KeyTip must post one Undo edit");
        clickCommand("RibbonInsert");
        GuiAcceptanceSupport.await(() -> {
            try { return onEdt(parent::getChildCount) == count + 1; }
            catch (Exception failure) { throw new AssertionError(failure); }
        }, "Mouse must insert one row");
        assertTrue(onEdt(undo::canUndo));
        onEdt(() -> { undo.undo(); return null; });
        assertEquals(count, onEdt(parent::getChildCount));
        assertFalse(onEdt(undo::canUndo), "Mouse must post one Undo edit");
    }
    @Test
    void altGFormatCriticalTasksMatchesMouse() throws Exception {
        compareGanttToggle("C", "RibbonCriticalTasks", true);
    }

    @Test
    void altGFormatSlackMatchesMouse() throws Exception {
        compareGanttToggle("S", "RibbonSlack", false);
    }

	@Test
	void viewKeyTipsSwitchViewsAndToggleTimelineAtCompactWidth() throws Exception {
		openProject();
		var originalBounds = onEdt(frame::getBounds);
		onEdt(() -> { frame.setSize(840, originalBounds.height); return null; });
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "compact View ribbon");
		keys("WSS");
		GuiAcceptanceSupport.await(() -> {
			try { return onEdt(() -> manager.getCurrentFrame().getActiveTopView()
				instanceof com.microproject.ui.view.views.ResourceView); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, "resource sheet KeyTip must switch views");
		keys("WGG");
		GuiAcceptanceSupport.await(() -> {
			try { return onEdt(() -> manager.getCurrentFrame().getActiveTopView()
				instanceof com.microproject.ui.view.views.GanttView); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, "Gantt KeyTip must restore Gantt");
		boolean before = onEdt(() -> manager.getCurrentFrame().isTimelineVisible());
		keys("WTL");
		GuiAcceptanceSupport.await(() -> {
			try { return onEdt(() -> manager.getCurrentFrame().isTimelineVisible() != before); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, "Timeline KeyTip must change visible timeline state");
		assertFalse(onEdt(undo::canUndo));
		assertTrue(onEdt(() -> frame.isActive()), "keyboard focus must stay with the project window");
	}

	@Test
	void customTaskGroupKeyTipDoesNotStealTheCopyKey() throws Exception {
		RibbonCustomization previous = RibbonDisplayPreferences.loadRibbonCustomization();
		try {
			RibbonDisplayPreferences.saveRibbonCustomization(new RibbonCustomization(java.util.List.of(),
				java.util.Set.of(), java.util.List.of(), java.util.Map.of("TaskRibbonTask", java.util.List.of(
					new RibbonCustomization.CustomGroup("keytip-test-group", "Custom", java.util.List.of("RibbonCriticalTasks"))))));
			openProject();
			Point taskCell = onEdt(() -> {
				var sheet = manager.getCurrentFrame().getActiveSpreadSheet();
				var cell = sheet.getCellRect(0, 0, true);
				var location = sheet.getLocationOnScreen();
				return new Point(location.x + cell.x + cell.width / 2, location.y + cell.y + cell.height / 2);
			});
			robot.mouseMove(taskCell.x, taskCell.y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "task cell selected before KeyTips");
			boolean initial = ganttToggle(true);
			keys("HY0");
			GuiAcceptanceSupport.await(() -> {
				try { return ganttToggle(true) != initial; }
				catch (Exception ex) { throw new AssertionError(ex); }
			}, "custom Critical Tasks KeyTip must reach the Gantt toggle");
			assertFalse(onEdt(undo::canUndo));
			keys("HC");
			assertEquals(!initial, ganttToggle(true), "standard Copy KeyTip must not invoke Critical Tasks");
			keys("HY0");
			GuiAcceptanceSupport.await(() -> {
				try { return ganttToggle(true) == initial; }
				catch (Exception ex) { throw new AssertionError(ex); }
			}, "the custom KeyTip must toggle the view back");
			assertFalse(onEdt(undo::canUndo));
		} finally {
			RibbonDisplayPreferences.saveRibbonCustomization(previous);
		}
	}

    @Test
    void viewTabKeyTipsSwitchViewsAndToggleTheTimeline() throws Exception {
        openProject();
        boolean timeline = onEdt(() -> manager.getCurrentFrame().isTimelineVisible());
        for (int round = 0; round < 2; round++) {
            keys("WSS");
            awaitTrue(() -> "Resources".equals(manager.getTopViewId()), "Alt, W, SS must open the Resource Sheet");
            keys("WGG");
            awaitTrue(() -> "Gantt".equals(manager.getTopViewId()), "Alt, W, GG must return to the Gantt chart");
        }
        keys("WTL");
        awaitTrue(() -> manager.getCurrentFrame().isTimelineVisible() != timeline, "Alt, W, TL must toggle the Timeline");
        keys("WTL");
        awaitTrue(() -> manager.getCurrentFrame().isTimelineVisible() == timeline, "Alt, W, TL must toggle the Timeline back");
        assertNothingEdited();
    }

    @Test
    void viewTabKeyTipOpensAMenuAndEscapeLeavesTheProjectAlone() throws Exception {
        openProject();
        assertMenuOpensAndCloses("WSO", "RibbonChooseSort");
    }

    /** A command that a narrow window keeps inside a collapsed group still runs from its KeyTip. */
    @Test
    void viewTabKeyTipReachesACommandOfACollapsedGroup() throws Exception {
        openProject();
        clickFirstRow();
        var document = onEdt(manager::getCurrentFrame);
        var sheet = onEdt(document::getActiveSpreadSheet);
        var selection = onEdt(() -> java.util.List.copyOf(sheet.getSelectedNodes()));
        assertEquals(1, selection.size(), "the real task must be selected before the display-only commands");
        var topView = onEdt(document::getActiveTopView);
        onEdt(() -> { frame.setSize(640, frame.getHeight()); return null; });
        awaitTrue(() -> frame.getContentPane().getWidth() <= 640 && ribbon.getWidth() <= 640 && frame.isFocused(),
            "the narrow window must be laid out and keep the focus");
        keys("W");
        awaitTrue(() -> {
            var target = ribbon.keyTipSession().visibleTargets().get("TL");
            return target != null && target.anchor() == null;
        }, "at this width the Timeline command must be inside a collapsed group");
        String keyboardTarget = onEdt(() -> ribbon.keyTipSession().visibleTargets().get("TL").id());
        var keyboardAction = onEdt(() -> {
            var candidates = UiComponentWalker.flatten(ribbon).stream()
                .filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(proxy -> proxy.isShowing() && Boolean.TRUE.equals(proxy.getClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY)))
                .filter(proxy -> proxy.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu)
                .flatMap(proxy -> {
                    JPopupMenu menu = (JPopupMenu) proxy.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY);
                    assertFalse(menu.isShowing(), "KeyTips must reach the command while the group menu is closed");
                    return UiComponentWalker.flatten(menu).stream();
                })
                .filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(command -> "RibbonTimeline".equals(RibbonGuiSupport.buttonId(command))
                    && "TL".equals(command.getClientProperty(RibbonControlPopups.KEY_TIP_PROPERTY)))
                .toList();
            assertEquals(1, candidates.size(), "one hidden Timeline control must own TL");
            var action = candidates.getFirst().getAction();
            assertNotNull(action, "the hidden KeyTip command must bind a canonical Swing Action");
            return action;
        });
        boolean timeline = onEdt(document::isTimelineVisible);
        keys("WTL");
        awaitTrue(() -> document.isTimelineVisible() != timeline, "the collapsed Timeline command must run");
        assertNothingEdited();
        assertSame(document, onEdt(manager::getCurrentFrame));
        assertSame(topView, onEdt(document::getActiveTopView));
        assertSame(sheet, onEdt(document::getActiveSpreadSheet));
        assertEquals(selection, onEdt(sheet::getSelectedNodes));
        assertFalse(onEdt(undo::canRedo));

        // Reuse the same width and view: a physically exposed command must be the
        // actual member of the collapsed group, not a now-visible inline surrogate.
        AbstractButton mouseCommand = RibbonGuiSupport.findVisibleOrExpand(robot, frame.getRibbonPanel(), "RibbonTimeline");
        JPopupMenu popup = onEdt(() -> (JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, mouseCommand));
        assertNotNull(popup, "Timeline must still belong to its collapsed popup");
        assertTrue(onEdt(() -> popup.isShowing() && popup.getInvoker() instanceof AbstractButton proxy
            && Boolean.TRUE.equals(proxy.getClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY))));
        assertEquals("RibbonTimeline", onEdt(() -> RibbonGuiSupport.buttonId(mouseCommand)));
        assertEquals(keyboardTarget, onEdt(() -> mouseCommand.getName() == null ? "TL" : mouseCommand.getName()));
        assertSame(keyboardAction, onEdt(mouseCommand::getAction), "the physical popup must dispatch the same Action as TL");
        com.microproject.ui.testsupport.WindowAcceptanceAssertions.clickComponent(robot, mouseCommand);
        awaitTrue(() -> document.isTimelineVisible() == timeline, "the same collapsed command must restore Timeline by mouse");
        if (onEdt(popup::isShowing)) press(KeyEvent.VK_ESCAPE);
        awaitTrue(() -> !popup.isShowing() && frame.isFocused(), "the collapsed popup must close back to the real project");
        assertSame(document, onEdt(manager::getCurrentFrame));
        assertSame(topView, onEdt(document::getActiveTopView));
        assertSame(sheet, onEdt(document::getActiveSpreadSheet));
        assertEquals(selection, onEdt(sheet::getSelectedNodes));
        assertFalse(onEdt(undo::canRedo));
        assertNothingEdited();
    }

    @Test
    void aDisabledCommandHasNoKeyTipAndDoesNotRun() throws Exception {
        openProject();
        int checked = 0;
        for (String tab : new String[] {"R", "P"}) {
            keys(tab);
            var shown = onEdt(() -> ribbon.keyTipSession().visibleTargets().keySet());
            assertFalse(shown.isEmpty(), "tab " + tab + " must show KeyTips");
            for (AbstractButton button : onEdt(() -> commandsOnTheOpenTab().filter(button -> !button.isEnabled()
                    && button.getClientProperty(RibbonControlPopups.KEY_TIP_PROPERTY) instanceof String).toList())) {
                String tip = (String) button.getClientProperty(RibbonControlPopups.KEY_TIP_PROPERTY);
                assertFalse(shown.contains(tip), button.getName() + " is disabled");
                int[] runs = new int[1];
                button.addActionListener(event -> runs[0]++);
                keys(tab + tip);
                assertTrue(onEdt(() -> ribbon.keyTipSession().getLevel() == RibbonKeyTipSession.Level.CONTROLS),
                    tip + " has no command now, so the KeyTips must stay open");
                assertEquals(0, onEdt(() -> runs[0]), button.getName() + " must not run");
                checked++;
            }
        }
        assertTrue(checked > 0, "the fixture must show a disabled command");
        closeKeyTips();
        assertNothingEdited();
    }

    /** Also the commands that a narrow window keeps inside a collapsed group, as at 150% on a small screen. */
    private java.util.stream.Stream<AbstractButton> commandsOnTheOpenTab() {
        return UiComponentWalker.flatten(ribbon).stream().filter(java.awt.Component::isShowing)
            .filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
            .flatMap(button -> button.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu popup
                ? UiComponentWalker.flatten(popup).stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                : java.util.stream.Stream.of(button));
    }

    @Test
    void resourceTabKeyTipsOpenResourceInformationAndTheResourceViews() throws Exception {
        openProject();
        onEdt(() -> { project.getResourcePool().createScriptedResource().setName("KeyTip resource"); undo.clear();
            project.setDirty(false); return null; });
        assertMenuOpensAndCloses("RRV", "RibbonResourceViews");
        keys("WSS");
        awaitTrue(() -> "Resources".equals(manager.getTopViewId()), "Alt, W, SS must open the Resource Sheet");
        clickFirstRow();
        assertDialogOpensAndCloses("RRI", com.microproject.ui.dialog.ResourceInformationDialog.class);
        assertEquals(0, onEdt(() -> manager.getCurrentFrame().getActiveSpreadSheet().getSelectedRow()),
            "the resource must stay selected");
    }

    @Test
    void reportTabKeyTipsOpenTheReportAndTheRecentList() throws Exception {
        openProject();
        keys("ERT");
        awaitTrue(() -> "Report".equals(manager.getTopViewId()), "Alt, E, RT must open the report");
        assertMenuOpensAndCloses("ERE", "RibbonReportRecent");
    }

    @Test
    void projectTabKeyTipsOpenProjectInformationAndTheBaselineMenu() throws Exception {
        openProject();
        assertDialogOpensAndCloses("PIN", com.microproject.ui.dialog.ProjectInformationDialog.class);
        assertMenuOpensAndCloses("PSB", "RibbonSaveBaseline");
    }

    /** The menu bundles give Help the letter of Task, so nothing on the Help tab was in reach before #3499. */
    @Test
    void helpTabKeyTipOpensAbout() throws Exception {
        openProject();
        assertDialogOpensAndCloses("LAB", com.microproject.ui.dialog.AboutDialog.class);
    }

    private void assertDialogOpensAndCloses(String sequence, Class<? extends Window> type) throws Exception {
        keys(sequence);
        Window[] dialog = new Window[1];
        awaitTrue(() -> {
            for (Window candidate : Window.getWindows())
                if (type.isInstance(candidate) && candidate.isShowing()) dialog[0] = candidate;
            return dialog[0] != null;
        }, sequence + " must open " + type.getSimpleName());
        awaitTrue(() -> dialog[0].isFocused(), type.getSimpleName() + " must take the focus");
        press(KeyEvent.VK_ESCAPE);
        awaitTrue(() -> !dialog[0].isShowing() && frame.isFocused(), "Escape must close it and return to the project");
        assertNothingEdited();
    }

    private void assertMenuOpensAndCloses(String sequence, String command) throws Exception {
        keys(sequence);
        awaitTrue(RibbonKeyTipGuiAcceptanceTest::menuShowing, sequence + " must open the menu of " + command);
        press(KeyEvent.VK_ESCAPE);
        awaitTrue(() -> !menuShowing() && frame.isFocused(), "Escape must close the menu of " + command);
        assertNothingEdited();
    }

    private void assertNothingEdited() throws Exception {
        assertFalse(onEdt(undo::canUndo), "the commands must not leave an Undo step");
        assertFalse(onEdt(() -> project.isDirty()), "the commands must not change the project");
        assertFalse(onEdt(() -> ribbon.keyTipSession().isActive()), "the KeyTips must be closed again");
    }

    private static boolean menuShowing() {
        for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
            if (element.getComponent() instanceof JPopupMenu popup && popup.isShowing()) return true;
        return false;
    }

    private void clickFirstRow() throws Exception {
        Point cell = onEdt(() -> {
            var sheet = manager.getCurrentFrame().getActiveSpreadSheet();
            var bounds = sheet.getCellRect(0, 1, true);
            var location = sheet.getLocationOnScreen();
            return new Point(location.x + bounds.x + bounds.width / 2, location.y + bounds.y + bounds.height / 2);
        });
        robot.mouseMove(cell.x, cell.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        awaitTrue(() -> manager.getCurrentFrame().getActiveSpreadSheet().getSelectedRow() == 0, "the first row must be selected");
    }

    private static void awaitTrue(Callable<Boolean> condition, String message) throws Exception {
        GuiAcceptanceSupport.await(() -> {
            try { return onEdt(condition); }
            catch (Exception ex) { throw new AssertionError(ex); }
        }, message);
    }

    private void compareGanttToggle(String tip, String command, boolean critical) throws Exception {
        openProject();
        boolean original = ganttToggle(critical);
        assertFalse(onEdt(undo::canUndo));
        keys("G" + tip);
        GuiAcceptanceSupport.await(() -> {
            try { return ganttToggle(critical) != original; }
            catch (Exception ex) { throw new AssertionError(ex); }
        }, "KeyTip must toggle Gantt display");
        assertFalse(onEdt(undo::canUndo), "Display toggle must not edit the project");
        clickCommand(command);
        GuiAcceptanceSupport.await(() -> {
            try { return ganttToggle(critical) == original; }
            catch (Exception ex) { throw new AssertionError(ex); }
        }, "Mouse must restore Gantt display");
        assertFalse(onEdt(undo::canUndo), "Mouse display toggle must not edit the project");
    }

    private boolean ganttToggle(boolean critical) throws Exception {
        return onEdt(() -> critical ? manager.getCurrentFrame().getGanttView().isCriticalTasksVisible()
            : manager.getCurrentFrame().getGanttView().isSlackVisible());
    }

    private void keys(String sequence) throws Exception {
        GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "KeyTip activation");
        closeKeyTips();
        press(KeyEvent.VK_ALT);
        awaitLevel(RibbonKeyTipSession.Level.TABS);
        press(KeyEvent.getExtendedKeyCodeForChar(sequence.charAt(0)));
        awaitLevel(RibbonKeyTipSession.Level.CONTROLS);
        for (int i = 1; i < sequence.length(); i++) press(KeyEvent.getExtendedKeyCodeForChar(sequence.charAt(i)));
    }

    /** Escape clears the typed letters and then goes back one level at a time. */
    private void closeKeyTips() throws Exception {
        for (int i = 0; i < 3 && onEdt(() -> ribbon.keyTipSession().isActive()); i++) press(KeyEvent.VK_ESCAPE);
        assertFalse(onEdt(() -> ribbon.keyTipSession().isActive()), "Escape must close the KeyTips");
    }

    private void awaitLevel(RibbonKeyTipSession.Level level) throws Exception {
        GuiAcceptanceSupport.await(() -> {
            try { return onEdt(() -> ribbon.keyTipSession().getLevel() == level); }
            catch (Exception ex) { throw new AssertionError(ex); }
        }, "KeyTip must reach " + level);
    }

    private void press(int key) throws Exception {
        robot.keyPress(key);
        robot.keyRelease(key);
        GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "KeyTip key");
    }

    private void clickCommand(String command) throws Exception {
        AbstractButton button = RibbonGuiSupport.findVisibleOrExpand(robot, frame.getRibbonPanel(), command);
        if ("RibbonInsert".equals(command)) {
            RibbonGuiSupport.clickSplitPrimary(robot, button);
            GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "ribbon mouse click");
            return;
        }
        Point point = onEdt(() -> {
            Point p = button.getLocationOnScreen();
            return new Point(p.x + button.getWidth() / 2, p.y + button.getHeight() / 2);
        });
        robot.mouseMove(point.x, point.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "ribbon mouse click");
    }

    private static <T> T onEdt(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }
}
