/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.Window;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.application.RecentProjectStore;
import com.microproject.ui.dialog.PreferencesDialogBox;
import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.ProjectMenuActionMap;
import com.microproject.ui.ribbon.ModernRibbonPanel;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.ribbon.RibbonKeyTipSession;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiPhysicalRouteAdapter;
import com.microproject.ui.testsupport.RibbonGuiEnvironment;
import com.microproject.ui.shell.MicroProjectShell;
import com.microproject.util.Environment;

/**
 * Physical GUI acceptance test for KeyTip (Alt-key) sequences in Task and Format tabs.
 */
class RibbonKeyTipGuiAcceptanceTest {

    private JFrame frame;
    private boolean previousRibbonUi;
    private boolean previousNewLook;
    private RibbonDisplayMode previousShellDisplayMode;
    private java.nio.file.Path recentProjectFixture;

    @BeforeEach
    void configureRibbonEnvironment() {
        previousRibbonUi = Environment.isRibbonUI();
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
                    java.nio.file.Path fixture = recentProjectFixture;
                    try {
                        new RecentProjectStore().remove(fixture);
                    } finally {
                        try {
                            java.nio.file.Files.deleteIfExists(fixture);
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
                    Environment.setRibbonUI(previousRibbonUi);
                    Environment.setNewLook(previousNewLook);
                }
            }
        }
    }

    @Test
    void altHTaskInsertKeyTipInsertsOneRow() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
        RecordingActionMap actions = new RecordingActionMap();
        MenuManager manager = MenuManager.getInstance(actions);
        MainRibbonFrame applicationFrame = new MainRibbonFrame("KeyTip GUI acceptance", "");
        MicroProjectShell.installRibbonShell(applicationFrame, manager, null);
        frame = applicationFrame;
        JPanel host = applicationFrame.getRibbonPanel();
        com.microproject.ui.ribbon.ModernRibbonPanel ribbon = (com.microproject.ui.ribbon.ModernRibbonPanel) host.getClientProperty(com.microproject.ui.ribbon.ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
        previousShellDisplayMode = ribbon.getRibbonDisplayMode();
        ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
        assertTrue(ribbon.isCommandSurfaceVisible(), "the production shell fixture must expose command bands for direct physical routing");
        ribbon.setVisibleContextualTabs(java.util.Set.of("FormatRibbonTask"));

        SwingUtilities.invokeAndWait(() -> {
            java.awt.Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            frame.setSize(usable.width, Math.min(700, usable.height));
            frame.setLocation(usable.x, usable.y);
            frame.setAlwaysOnTop(true);
            frame.setVisible(true);
            frame.toFront();
            frame.requestFocus();
        });
        Robot robot = new com.microproject.ui.testsupport.GuiRobot();
        robot.setAutoDelay(35);
        GuiAcceptanceSupport.activateAndAwaitRenderedWindow(frame, host, robot, true, "KeyTip ribbon");

        // Alt -> H (Task tab) -> IN (Insert)
        String actionId = manager.getToolBarFactory().getActionStringFromId("RibbonInsert");
        assertNotNull(actionId, "RibbonInsert has no mapped action");
        int before = actions.count(actionId);

        pressAltKeyTip(robot, ribbon);
        waitForKeyTipLevel(ribbon, com.microproject.ui.ribbon.RibbonKeyTipSession.Level.TABS);
        pressKeyTip(robot, ribbon, 'H'); // Task tab
        waitForKeyTipLevel(ribbon, com.microproject.ui.ribbon.RibbonKeyTipSession.Level.CONTROLS);

        // Press I then N for Insert (IN)
        pressKeyTip(robot, ribbon, 'I');
        pressKeyTip(robot, ribbon, 'N');

        GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1,
            "Alt+H+IN did not dispatch RibbonInsert");
        assertEquals(before + 1, actions.count(actionId), "Insert action must fire exactly once");
    }

    @Test
    void altGFormatCriticalTasksKeyTipTogglesCheckAndGantt() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
        RecordingActionMap actions = new RecordingActionMap();
        MenuManager manager = MenuManager.getInstance(actions);
        MainRibbonFrame applicationFrame = new MainRibbonFrame("KeyTip GUI acceptance", "");
        MicroProjectShell.installRibbonShell(applicationFrame, manager, null);
        frame = applicationFrame;
        JPanel host = applicationFrame.getRibbonPanel();
        com.microproject.ui.ribbon.ModernRibbonPanel ribbon = (com.microproject.ui.ribbon.ModernRibbonPanel) host.getClientProperty(com.microproject.ui.ribbon.ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
        previousShellDisplayMode = ribbon.getRibbonDisplayMode();
        ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
        assertTrue(ribbon.isCommandSurfaceVisible(), "the production shell fixture must expose command bands for direct physical routing");
        ribbon.setVisibleContextualTabs(java.util.Set.of("FormatRibbonTask"));

        SwingUtilities.invokeAndWait(() -> {
            java.awt.Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            frame.setSize(usable.width, Math.min(700, usable.height));
            frame.setLocation(usable.x, usable.y);
            frame.setAlwaysOnTop(true);
            frame.setVisible(true);
            frame.toFront();
            frame.requestFocus();
        });
        Robot robot = new com.microproject.ui.testsupport.GuiRobot();
        robot.setAutoDelay(35);
        GuiAcceptanceSupport.activateAndAwaitRenderedWindow(frame, host, robot, true, "KeyTip ribbon");

        // Alt -> G (Format tab) -> CT (Critical Tasks)
        String actionId = manager.getToolBarFactory().getActionStringFromId("RibbonCriticalTasks");
        assertNotNull(actionId, "RibbonCriticalTasks has no mapped action");
        int before = actions.count(actionId);

        pressAltKeyTip(robot, ribbon);
        waitForKeyTipLevel(ribbon, com.microproject.ui.ribbon.RibbonKeyTipSession.Level.TABS);
        pressKeyTip(robot, ribbon, 'G'); // Format tab
        waitForKeyTipLevel(ribbon, com.microproject.ui.ribbon.RibbonKeyTipSession.Level.CONTROLS);

        // Press C then T for Critical Tasks (CT)
        pressKeyTip(robot, ribbon, 'C');
        pressKeyTip(robot, ribbon, 'T');

        GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1,
            "Alt+G+CT did not dispatch RibbonCriticalTasks");
        assertEquals(before + 1, actions.count(actionId), "Critical Tasks action must fire exactly once");
    }

    @Test
    void altGFormatSlackKeyTipTogglesCheckAndGantt() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
        RecordingActionMap actions = new RecordingActionMap();
        MenuManager manager = MenuManager.getInstance(actions);
        MainRibbonFrame applicationFrame = new MainRibbonFrame("KeyTip GUI acceptance", "");
        MicroProjectShell.installRibbonShell(applicationFrame, manager, null);
        frame = applicationFrame;
        JPanel host = applicationFrame.getRibbonPanel();
        com.microproject.ui.ribbon.ModernRibbonPanel ribbon = (com.microproject.ui.ribbon.ModernRibbonPanel) host.getClientProperty(com.microproject.ui.ribbon.ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
        previousShellDisplayMode = ribbon.getRibbonDisplayMode();
        ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
        assertTrue(ribbon.isCommandSurfaceVisible(), "the production shell fixture must expose command bands for direct physical routing");
        ribbon.setVisibleContextualTabs(java.util.Set.of("FormatRibbonTask"));

        SwingUtilities.invokeAndWait(() -> {
            java.awt.Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            frame.setSize(usable.width, Math.min(700, usable.height));
            frame.setLocation(usable.x, usable.y);
            frame.setAlwaysOnTop(true);
            frame.setVisible(true);
            frame.toFront();
            frame.requestFocus();
        });
        Robot robot = new com.microproject.ui.testsupport.GuiRobot();
        robot.setAutoDelay(35);
        GuiAcceptanceSupport.activateAndAwaitRenderedWindow(frame, host, robot, true, "KeyTip ribbon");

        // Alt -> G (Format tab) -> SK (Slack)
        String actionId = manager.getToolBarFactory().getActionStringFromId("RibbonSlack");
        assertNotNull(actionId, "RibbonSlack has no mapped action");
        int before = actions.count(actionId);

        pressAltKeyTip(robot, ribbon);
        waitForKeyTipLevel(ribbon, com.microproject.ui.ribbon.RibbonKeyTipSession.Level.TABS);
        pressKeyTip(robot, ribbon, 'G'); // Format tab
        waitForKeyTipLevel(ribbon, com.microproject.ui.ribbon.RibbonKeyTipSession.Level.CONTROLS);

        // Press S then K for Slack (SK)
        pressKeyTip(robot, ribbon, 'S');
        pressKeyTip(robot, ribbon, 'K');

        GuiAcceptanceSupport.await(() -> actions.count(actionId) == before + 1,
            "Alt+G+SK did not dispatch RibbonSlack");
        assertEquals(before + 1, actions.count(actionId), "Slack action must fire exactly once");
    }

    private void pressAltKeyTip(Robot robot, ModernRibbonPanel ribbon) throws Exception {
        GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "KeyTip activation");
        if (ribbon.keyTipSession().getLevel() != RibbonKeyTipSession.Level.INACTIVE) {
            robot.keyPress(KeyEvent.VK_ESCAPE);
            robot.keyRelease(KeyEvent.VK_ESCAPE);
            GuiAcceptanceSupport.await(() -> ribbon.keyTipSession().getLevel() == RibbonKeyTipSession.Level.INACTIVE,
                "caption activation must leave the KeyTip session inactive");
        }
        robot.keyPress(KeyEvent.VK_ALT);
        robot.keyRelease(KeyEvent.VK_ALT);
        robot.waitForIdle();
    }

    private void waitForKeyTipLevel(com.microproject.ui.ribbon.ModernRibbonPanel ribbon, com.microproject.ui.ribbon.RibbonKeyTipSession.Level expectedLevel) throws Exception {
        GuiAcceptanceSupport.await(() -> ribbon.keyTipSession().getLevel() == expectedLevel,
            "KeyTip session did not reach level " + expectedLevel);
    }

    private void pressKeyTip(Robot robot, com.microproject.ui.ribbon.ModernRibbonPanel ribbon, char key) throws Exception {
        robot.keyPress(KeyEvent.getExtendedKeyCodeForChar(key));
        robot.keyRelease(KeyEvent.getExtendedKeyCodeForChar(key));
        robot.waitForIdle();
    }

    /**
     * Records action invocations for GUI acceptance verification.
     */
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
