/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.prefs.Preferences;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.preference.GlobalPreferences;
import com.microproject.session.SessionFactory;
import com.microproject.ui.dialog.ProjectDialog;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.user.DefaultUser;
import com.microproject.util.Environment;

/** File > New must show the right manager on the first and subsequent opens. */
class NewProjectManagerGuiAcceptanceTest {
	@Test
	void fileNewUsesSavedNameAndKeepsCancelFallbackAndNoUserSeparate() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for File > New.");
		Preferences store = Preferences.userNodeForPackage(GlobalPreferences.class).node("ui");
		String previousName = store.get("userName", null);
		var previousUser = Environment.getUser();
		var previousQueue = SessionFactory.getInstance().getJobQueue();
		boolean previousRibbon = Environment.isRibbonUI();
		boolean previousAppearance = Environment.isNewLook();
		boolean previousClient = Environment.isClientSide();
		boolean previousPlugin = Environment.isPlugin();
		RibbonDisplayMode previousDisplay = RibbonDisplayPreferences.load();
		MainRibbonFrame[] windows = new MainRibbonFrame[1];
		GraphicManager[] managers = new GraphicManager[1];
		try {
			String savedName = "Saved project manager";
			new GlobalPreferences().setUserName(savedName);
			store.flush();
			Environment.setRibbonUI(true);
			Environment.setNewLook(true);
			Environment.setClientSide(true);
			Environment.setPlugin(false);
			RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
			SwingUtilities.invokeAndWait(() -> {
				MainRibbonFrame window = new MainRibbonFrame("File New manager acceptance", null);
				windows[0] = window;
				GraphicManager manager = new ApplicationStartupFactory(new HashMap<>()).instanceFromNewSession(window, false);
				managers[0] = manager;
				window.setGraphicManager(manager);
				window.setSize(1500, 750);
				window.setLocation(15, 15);
				window.setAlwaysOnTop(true);
				window.setVisible(true);
				Environment.setUser(new DefaultUser());
			});
			MainRibbonFrame window = windows[0];
			GraphicManager manager = managers[0];
			GuiAcceptanceSupport.await(() -> onEdt(window::isShowing), "startup window is not visible");
			DocumentFrame initialDocument = onEdt(manager::getCurrentFrame);
			Robot robot = new GuiRobot();
			robot.setAutoDelay(40);

			ProjectDialog first = openNew(robot, window);
			assertEquals(savedName, onEdt(() -> managerField(first).getText()), "File > New must use the persisted name");
			SwingUtilities.invokeAndWait(() -> managerField(first).setText("Cancelled manager override"));
			cancel(robot, first);
			assertSame(initialDocument, onEdt(manager::getCurrentFrame), "cancelling New creates no document");
			assertEquals(savedName, store.get("userName", null), "cancelling New must not persist the form value");

			ProjectDialog second = openNew(robot, window);
			assertNotSame(first, second, "consecutive New commands must not share a dialog");
			assertEquals(savedName, onEdt(() -> managerField(second).getText()), "cancelled edits must not bleed into New");
			cancel(robot, second);

			SwingUtilities.invokeAndWait(() -> manager.getPreferences().setUserName(""));
			ProjectDialog fallback = openNew(robot, window);
			assertEquals(DefaultUser.DEFAULT_NAME, onEdt(() -> managerField(fallback).getText()));
			cancel(robot, fallback);
			assertEquals("", store.get("userName", null), "the fallback must leave the explicit empty preference unchanged");

			SwingUtilities.invokeAndWait(() -> {
				manager.getPreferences().setUserName(savedName);
				Environment.setPlugin(true);
				Environment.setUser(null);
			});
			ProjectDialog noUser = openNew(robot, window);
			assertEquals("", onEdt(() -> managerField(noUser).getText()), "a host without a user must still be able to open a blank form");
			cancel(robot, noUser);
			assertSame(initialDocument, onEdt(manager::getCurrentFrame));
			assertEquals(savedName, store.get("userName", null));
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				for (Window owned : Window.getWindows())
					if (owned instanceof ProjectDialog dialog && dialog.isShowing()) dialog.dispose();
				Environment.setPlugin(previousPlugin);
				Environment.setUser(previousUser);
				if (managers[0] != null) managers[0].cleanUp();
				if (windows[0] != null) windows[0].dispose();
			});
			SessionFactory.getInstance().setJobQueue(previousQueue);
			Environment.setRibbonUI(previousRibbon);
			Environment.setNewLook(previousAppearance);
			Environment.setClientSide(previousClient);
			RibbonDisplayPreferences.save(previousDisplay);
			if (previousName == null) store.remove("userName");
			else store.put("userName", previousName);
			store.flush();
		}
	}

	private static ProjectDialog openNew(Robot robot, MainRibbonFrame window) throws Exception {
		String file = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("FileRibbonTask.title");
		if (onEdt(() -> named(window, "officeBackstageOverlay") == null)) {
			AbstractButton tab = GuiAcceptanceSupport.findShowingButtonByText(window.getRibbonPanel(), file);
			click(robot, screenBounds(tab));
		}
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(window, "officeBackstageNav-new") != null),
			"File did not open Backstage");
		click(robot, screenBounds(onEdt(() -> named(window, "officeBackstageNav-new"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(window, "officeBackstageCommand-RibbonNewProject") != null),
			"New did not show the project command");
		click(robot, screenBounds(onEdt(() -> named(window, "officeBackstageCommand-RibbonNewProject"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> visibleProjectDialog() != null), "File > New did not open a project dialog");
		return onEdt(NewProjectManagerGuiAcceptanceTest::visibleProjectDialog);
	}

	private static ProjectDialog visibleProjectDialog() {
		return Arrays.stream(Window.getWindows()).filter(w -> w instanceof ProjectDialog && w.isShowing())
			.map(ProjectDialog.class::cast).findFirst().orElse(null);
	}

	private static Component named(MainRibbonFrame window, String name) {
		return UiComponentWalker.flatten(window.getRootPane()).stream()
			.filter(c -> c.isShowing() && name.equals(c.getName())).findFirst().orElse(null);
	}

	private static JTextField managerField(ProjectDialog dialog) {
		String labelText = Messages.getString("ProjectDialog.Manager");
		for (Component component : UiComponentWalker.flatten(dialog)) {
			if (!(component instanceof JLabel label) || !labelText.equals(label.getText())) continue;
			Component[] rowControls = label.getParent().getComponents();
			for (int i = 1; i < rowControls.length; i++) {
				if (rowControls[i - 1] == label && rowControls[i] instanceof JTextField field) {
					assertTrue(field.isShowing(), "Manager text field is not displayed");
					return field;
				}
			}
		}
		throw new AssertionError("Manager text field not found");
	}

	private static void cancel(Robot robot, ProjectDialog dialog) throws Exception {
		AbstractButton button = GuiAcceptanceSupport.findShowingButtonByText(dialog, Messages.getString("ButtonText.Cancel"));
		click(robot, screenBounds(button));
		GuiAcceptanceSupport.await(() -> !onEdt(dialog::isShowing), "Cancel did not close the New Project dialog");
	}
}
