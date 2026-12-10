/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.util.Arrays;
import java.util.Locale;
import java.util.prefs.Preferences;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.preference.ConfigurationFile;
import com.microproject.session.SessionFactory;
import com.microproject.ui.dialog.PreferencesDialogBox;
import com.microproject.ui.dialog.ResourceLevelingDialogBox;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.StandaloneDesktopTestSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Real Preferences language changes must rebuild user-facing UI text, not just menu strings. */
class UsabilityLocaleRebuildGuiAcceptanceTest {
	private enum Language {
		EN(Locale.US, "en_US", "en", "United States", "Preferences", "Language", "Apply", "Cancel", "Current start"),
		JA(Locale.JAPAN, "ja_JP", "ja", "Japan", "環境設定", "言語", "適用", "キャンセル", "現在の開始日");

		final Locale locale;
		final String code, language, country, title, category, apply, cancel, levelingHeader;

		Language(Locale locale, String code, String language, String country, String title, String category,
				String apply, String cancel, String levelingHeader) {
			this.locale = locale;
			this.code = code;
			this.language = language;
			this.country = country;
			this.title = title;
			this.category = category;
			this.apply = apply;
			this.cancel = cancel;
			this.levelingHeader = levelingHeader;
		}

		Language opposite() { return this == EN ? JA : EN; }
	}

	@Test
	void savedColdLanguageAndTwoRealRebuildsTranslateFreshPreferencesAndLevelingLabels() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for the real language route.");
		Locale original = Locale.getDefault();
		Locale originalDisplay = Locale.getDefault(Locale.Category.DISPLAY);
		Locale originalFormat = Locale.getDefault(Locale.Category.FORMAT);
		Preferences store = Preferences.userNodeForPackage(ConfigurationFile.class);
		String previousCode = store.get("locale", null);
		var previousQueue = SessionFactory.getInstance().getJobQueue();
		var previousUser = Environment.getUser();
		boolean previousClient = Environment.isClientSide();
		boolean previousRibbon = Environment.isRibbonUI();
		boolean previousLook = Environment.isNewLook();
		RibbonDisplayMode previousRibbonMode = RibbonDisplayPreferences.load();
		MainRibbonFrame[] windows = new MainRibbonFrame[1];
		Language saved = "ja".equals(original.getLanguage()) ? Language.EN : Language.JA;
		try {
			store.put("locale", saved.code);
			store.flush();
			// Resolve the saved locale using the same configuration lookup as cold startup.
			Locale.setDefault(ConfigurationFile.getLocale());
			assertEquals(saved.locale, Locale.getDefault(), "the saved language must override the JVM startup language");
			Environment.setRibbonUI(true);
			Environment.setNewLook(true);
			RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
			// The cold configuration coordinator must run off the EDT; the frame factory runs on it.
			StandaloneDesktopTestSupport.start(
				() -> windows[0] = new MainRibbonFrame("Language rebuild acceptance", null));
			SwingUtilities.invokeAndWait(() -> {
				MainRibbonFrame window = windows[0];
				Rectangle workArea = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
				int inset = 12;
				window.setBounds(workArea.x + inset, workArea.y + inset,
					Math.min(1450, workArea.width - 2 * inset), Math.min(800, workArea.height - 2 * inset));
				window.setAlwaysOnTop(true);
				window.setVisible(true);
			});
			MainRibbonFrame window = windows[0];
			GuiAcceptanceSupport.await(() -> onEdt(window::isShowing), "cold desktop window did not open");

			DataFactoryUndoController undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("locale preview fixture", undo), undo);
			project.initialize(false, false);
			Robot robot = new GuiRobot();
			robot.setAutoDelay(40);

			PreferencesDialogBox dialog = openAndCheckPreferences(robot, window, project, saved);
			applyLanguage(robot, window, dialog, saved, saved.opposite(), store);

			dialog = openAndCheckPreferences(robot, window, project, saved.opposite());
			applyLanguage(robot, window, dialog, saved.opposite(), saved, store);

			dialog = openAndCheckPreferences(robot, window, project, saved);
			AbstractButton cancel = GuiAcceptanceSupport.findShowingButtonByText(dialog, saved.cancel);
			click(robot, screenBounds(cancel));
			GuiAcceptanceSupport.await(() -> onEdt(() -> visiblePreferences() == null), "Cancel did not close Preferences");
			assertEquals(saved.code, store.get("locale", null));
		} finally {
			try {
				SwingUtilities.invokeAndWait(() -> {
					for (Window window : Window.getWindows())
						if (window instanceof PreferencesDialogBox || window instanceof ResourceLevelingDialogBox) window.dispose();
					if (windows[0] != null) {
						GraphicManager manager = windows[0].getGraphicManager();
						if (manager != null) manager.cleanUp();
						windows[0].dispose();
					}
				});
			} finally {
				if (previousCode == null) store.remove("locale");
				else store.put("locale", previousCode);
				store.flush();
				Locale.setDefault(original);
				Locale.setDefault(Locale.Category.DISPLAY, originalDisplay);
				Locale.setDefault(Locale.Category.FORMAT, originalFormat);
				Messages.reset();
				Environment.setUser(previousUser);
				Environment.setClientSide(previousClient);
				Environment.setRibbonUI(previousRibbon);
				Environment.setNewLook(previousLook);
				RibbonDisplayPreferences.save(previousRibbonMode);
				SessionFactory.getInstance().setJobQueue(previousQueue);
			}
		}
	}

	private static PreferencesDialogBox openAndCheckPreferences(Robot robot, MainRibbonFrame window, Project project,
			Language expected) throws Exception {
		String header = onEdt(() -> {
			var leveling = ResourceLevelingDialogBox.getInstance(window, project);
			try {
				JTable table = UiComponentWalker.flatten(leveling).stream().filter(JTable.class::isInstance)
					.map(JTable.class::cast).filter(t -> t.getColumnCount() == 5).findFirst().orElseThrow();
				return table.getColumnModel().getColumn(1).getHeaderValue().toString();
			} finally {
				leveling.dispose();
			}
		});
		if (onEdt(() -> named(window, "officeBackstageOverlay") == null)) {
			String file = MenuManager.getMenuString("FileRibbonTask.title");
			click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(window.getRibbonPanel(), file)));
		}
		clickNamed(robot, window, "officeBackstageNav-options");
		clickNamed(robot, window, "officeBackstageCommand-RibbonBackstageOptions");
		GuiAcceptanceSupport.await(() -> onEdt(() -> visiblePreferences() != null), "File > Options did not open Preferences");
		PreferencesDialogBox dialog = onEdt(UsabilityLocaleRebuildGuiAcceptanceTest::visiblePreferences);
		assertAll("fresh UI for " + expected.code,
			() -> assertEquals(expected.title, onEdt(dialog::getTitle), "Preferences title"),
			() -> assertTrue(onEdt(() -> indexOfCategory(categories(dialog), expected.category) >= 0), "Language category text"),
			() -> assertTrue(GuiAcceptanceSupport.findShowingButtonByText(dialog, expected.apply).isShowing(), "Apply text"),
			() -> assertEquals(expected.levelingHeader, header, "new Resource Leveling column"));
		return dialog;
	}

	private static void applyLanguage(Robot robot, MainRibbonFrame window, PreferencesDialogBox dialog, Language visible,
			Language target, Preferences store) throws Exception {
		GraphicManager old = onEdt(window::getGraphicManager);
		Rectangle row = onEdt(() -> {
			JList<?> list = categories(dialog);
			int index = indexOfCategory(list, visible.category);
			list.ensureIndexIsVisible(index);
			Rectangle bounds = list.getCellBounds(index, index);
			Point screen = list.getLocationOnScreen();
			bounds.translate(screen.x, screen.y);
			return bounds;
		});
		click(robot, row);
		SwingUtilities.invokeAndWait(() -> {
			selectOption(dialog, target.language);
			selectOption(dialog, target.country);
		});
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(dialog, visible.apply)));
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.getGraphicManager() != old
			&& window.getGraphicManager() != null && window.isShowing() && visiblePreferences() == null),
			"Applying " + target.code + " did not rebuild the application UI");
		assertSame(window, onEdt(() -> window.getGraphicManager().getContainer()), "must rebuild the same native window");
		assertEquals(target.code, store.get("locale", null), "new language selection is saved");
		assertEquals(target.locale, Locale.getDefault(), "rebuild used the selected application locale");
	}

	private static JList<?> categories(PreferencesDialogBox dialog) {
		return UiComponentWalker.flatten(dialog).stream().filter(c -> c instanceof JList<?> && "preferencesCategories".equals(c.getName()))
			.map(c -> (JList<?>) c).findFirst().orElseThrow();
	}

	private static int indexOfCategory(JList<?> list, String label) {
		for (int i = 0; i < list.getModel().getSize(); i++)
			if (label.equals(list.getModel().getElementAt(i))) return i;
		return -1;
	}

	private static void selectOption(PreferencesDialogBox dialog, String label) {
		for (Component control : UiComponentWalker.flatten(dialog)) {
			if (!(control instanceof JComboBox<?> combo) || !combo.isShowing()) continue;
			for (int i = 0; i < combo.getItemCount(); i++) {
				if (label.equals(String.valueOf(combo.getItemAt(i)))) {
					combo.setSelectedIndex(i);
					return;
				}
			}
		}
		throw new AssertionError("Locale option not found: " + label);
	}

	private static void clickNamed(Robot robot, MainRibbonFrame window, String name) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(window, name) != null), "Missing control: " + name);
		click(robot, screenBounds(onEdt(() -> named(window, name))));
	}

	private static Component named(MainRibbonFrame window, String name) {
		return UiComponentWalker.flatten(window.getRootPane()).stream()
			.filter(c -> c.isShowing() && name.equals(c.getName())).findFirst().orElse(null);
	}

	private static PreferencesDialogBox visiblePreferences() {
		return Arrays.stream(Window.getWindows()).filter(w -> w instanceof PreferencesDialogBox && w.isShowing())
			.map(PreferencesDialogBox.class::cast).findFirst().orElse(null);
	}
}
