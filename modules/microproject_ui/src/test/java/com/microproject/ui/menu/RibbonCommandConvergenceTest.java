/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.ribbon.ModernRibbonPanel;
import com.microproject.ui.ribbon.SwingRibbonFactory;

/**
 * #414 C8: the ribbon tab, its command button, the Alt KeyTip, the menu item and
 * the toolbar button are five presentation routes to one canonical command
 * {@link Action}. Each route must run that instance exactly once; the ribbon
 * dispatcher may add result diagnostics but must not become a second command.
 */
class RibbonCommandConvergenceTest {
	private static final String COMMAND = "RibbonPaste";
	private static final String ACTION_ID = "PasteAction";
	private static final String TAB_ID = "TaskRibbonTask";
	private static final char TAB_KEY_TIP = 'H';
	private static final char CONTROL_KEY_TIP = 'V';

	@Test
	void ribbonTabButtonKeyTipMenuAndToolbarRunTheCanonicalActionOnce() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Harness harness = new Harness();

			harness.selectTaskTabByClick();
			assertEquals(0, harness.executions(), "selecting a ribbon tab must not run a command");
			harness.ribbonButton().doClick();
			assertRunsOnce(harness, "ribbon tab + command button");

			harness.reset();
			harness.ribbonButton().doClick();
			assertRunsOnce(harness, "ribbon command button");

			harness.reset();
			harness.pressAltKeyTip();
			assertRunsOnce(harness, "Alt KeyTip");

			harness.reset();
			harness.menuItem().doClick();
			assertRunsOnce(harness, "menu item");

			harness.reset();
			harness.toolbarButton().doClick();
			assertRunsOnce(harness, "toolbar button");
		});
	}

	@Test
	void menuAndToolbarButtonsShareTheRibbonCommandActionInstance() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Harness harness = new Harness();

			assertSame(harness.canonical, harness.menuItem().getAction());
			assertSame(harness.canonical, harness.toolbarButton().getAction());
			assertNotSame(harness.canonical, harness.ribbonButton().getAction(),
				"the ribbon keeps one dispatcher so it can report the command result");

			harness.ribbonButton().doClick();
			assertSame(harness.canonical, harness.lastInvoker(),
				"the ribbon dispatcher must delegate to the same canonical Action instance");
			assertEquals(1, harness.executions());
		});
	}

	private static void assertRunsOnce(Harness harness, String route) {
		assertEquals(1, harness.executions(), () -> route + " must run the command exactly once");
		assertSame(harness.canonical, harness.lastInvoker(), () -> route + " must run the canonical Action instance");
	}

	private static final class Harness {
		private final CountingAction canonical = new CountingAction();
		private final ProjectMenuActionMap actionMap = new ProjectMenuActionMap() {
			@Override public Action getAction(String key) {
				return canonical;
			}

			@Override public String getStringFromAction(Action action) {
				return ACTION_ID;
			}
		};
		private final ResourceBundle[] bundles = MenuDefinitionSupport.ribbonBundles(Locale.ROOT);
		private final ExtToolBarFactory toolbarFactory = new ExtToolBarFactory(actionMap, bundles);
		private final ExtMenuFactory menuFactory = new ExtMenuFactory(actionMap, bundles);
		private final MenuRibbonCommandSource ribbonCommandSource = new MenuRibbonCommandSource(toolbarFactory);
		private final SwingRibbonFactory ribbonFactory = new SwingRibbonFactory(ribbonCommandSource, bundles);
		private final JPanel host = ribbonFactory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
		private final ModernRibbonPanel ribbon = (ModernRibbonPanel) host
			.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);

		private int executions() {
			return canonical.executions.get();
		}

		private Action lastInvoker() {
			return canonical.invoker.get();
		}

		private void reset() {
			canonical.executions.set(0);
			canonical.invoker.set(null);
		}

		private void selectTaskTabByClick() {
			String title = MenuDefinitionSupport.menuBundle(Locale.ROOT).getString(TAB_ID + ".title");
			JToggleButton tab = UiComponentWalker.flatten(host).stream()
				.filter(JToggleButton.class::isInstance)
				.map(JToggleButton.class::cast)
				.filter(button -> title.equals(button.getText()))
				.findFirst()
				.orElseThrow(() -> new AssertionError("no ribbon tab button titled " + title));
			tab.doClick();
			assertEquals(TAB_ID, ribbon.getSelectedTabId());
		}

		private AbstractButton ribbonButton() {
			return UiComponentWalker.flatten(host).stream()
				.filter(AbstractButton.class::isInstance)
				.map(AbstractButton.class::cast)
				.filter(button -> COMMAND.equals(button.getActionCommand()))
				.findFirst()
				.orElseThrow(() -> new AssertionError("no ribbon control for " + COMMAND));
		}

		private JMenuItem menuItem() {
			try {
				return menuFactory.createJMenuItem(COMMAND);
			} catch (Exception failure) {
				throw new AssertionError("cannot create the menu route for " + COMMAND, failure);
			}
		}

		private AbstractButton toolbarButton() {
			try {
				return toolbarFactory.createJButton(COMMAND);
			} catch (Exception failure) {
				throw new AssertionError("cannot create the toolbar route for " + COMMAND, failure);
			}
		}

		private void pressAltKeyTip() {
			try {
				Method keyTipInput = ModernRibbonPanel.class.getDeclaredMethod("keyTipInput");
				keyTipInput.setAccessible(true);
				Object input = keyTipInput.invoke(ribbon);
				Method dispatch = input.getClass().getDeclaredMethod("dispatch", int.class, int.class);
				dispatch.setAccessible(true);
				dispatch.invoke(input, KeyEvent.KEY_PRESSED, KeyEvent.VK_ALT);
				dispatch.invoke(input, KeyEvent.KEY_RELEASED, KeyEvent.VK_ALT);
				dispatch.invoke(input, KeyEvent.KEY_PRESSED, (int) TAB_KEY_TIP);
				dispatch.invoke(input, KeyEvent.KEY_PRESSED, (int) CONTROL_KEY_TIP);
			} catch (ReflectiveOperationException failure) {
				throw new AssertionError("cannot drive the ribbon KeyTip route", failure);
			}
		}
	}

	private static final class CountingAction extends AbstractAction {
		private static final long serialVersionUID = 1L;
		private final AtomicInteger executions = new AtomicInteger();
		private final AtomicReference<Action> invoker = new AtomicReference<>();

		private CountingAction() {
			super(ACTION_ID);
		}

		@Override public void actionPerformed(ActionEvent event) {
			executions.incrementAndGet();
			invoker.set(this);
		}
	}
}
