/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.TitledBorder;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.application.RecentProjectStore;
import com.microproject.i18n.Messages;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.ribbon.ModernRibbonPanel;
import com.microproject.ribbon.SwingRibbonModel;
import com.microproject.ui.menu.testsupport.UiComponentWalker;

/** The real standard ribbon and File backstage show no English to a German user (#3736). */
class GermanRibbonAndBackstageTest {
	/** The words named by the completion criterion of #3736. */
	private static final Set<String> CRITERION_WORDS = Set.of("File", "Home", "New", "Open", "Info", "Save",
		"Save As", "Print", "Export", "Close", "Account", "Options", "New project", "Recent files",
		"No recent files", "Report", "Help", "Gantt Chart Format");
	/** Criterion words which are also the correct German word. */
	private static final Map<String, String> SAME_IN_GERMAN = Map.of(
		"Info", "FileBackstage.info is \"Info\" in German too (also the Office term)");

	@TempDir
	Path temporaryDirectory;

	@Test
	void everyRibbonTabAndBackstagePageIsGerman() throws Exception {
		Locale original = Locale.getDefault();
		Locale display = Locale.getDefault(Locale.Category.DISPLAY);
		Locale format = Locale.getDefault(Locale.Category.FORMAT);
		try {
			Locale.setDefault(Locale.GERMANY);
			Messages.reset();
			Set<String> shown = new LinkedHashSet<>();
			Set<String> tabTitles = new LinkedHashSet<>();
			Set<String> pageIds = new LinkedHashSet<>();
			// The empty state ("no recent files") and the list state of the recent files.
			walk(shown, tabTitles, pageIds);
			Path recent = Files.createFile(temporaryDirectory.resolve("Plan.mpo"));
			new RecentProjectStore().recordOpened(recent.toString());
			try {
				walk(shown, tabTitles, pageIds);
			} finally {
				new RecentProjectStore().remove(recent);
			}

			assertTrue(shown.contains("Arbeit"), "work on the ribbon");
			assertTrue(shown.contains("Ist-Arbeit"), "actual work on the ribbon");
			assertTrue(shown.contains("Kumulierte Arbeit"), "cumulative work on the ribbon");
			Properties base = menuText("menu.properties");
			Properties german = menuText("menu_de.properties");
			Set<String> germanValues = german.stringPropertyNames().stream()
				.map(key -> normalize(german.getProperty(key))).collect(Collectors.toSet());
			Set<String> forbidden = new HashSet<>(CRITERION_WORDS);
			for (String key : base.stringPropertyNames()) {
				String english = base.getProperty(key);
				if (!english.equals(german.getProperty(key))) forbidden.add(normalize(english));
			}
			// A word which German also uses for another key is not evidence of a missing translation.
			forbidden.removeIf(word -> germanValues.contains(word) && !CRITERION_WORDS.contains(word));
			forbidden.removeAll(SAME_IN_GERMAN.keySet());

			assertEquals(List.of(), shown.stream().filter(forbidden::contains).toList(), "English text in the German UI");
			for (String key : base.stringPropertyNames())
				if (key.endsWith(".contextualTitle") || key.equals("FileRibbonTask.title")
						|| key.equals("ProjectRibbonTask.title"))
					assertTrue(tabTitles.contains(german.getProperty(key)), key + " is missing from " + tabTitles);
			assertTrue(shown.contains(german.getProperty("GanttChartFormat.contextualTitle")));
			for (String key : new String[] { "FileBackstage.home.newProject", "FileBackstage.home.recent", "FileBackstage.open.empty" })
				assertTrue(shown.contains(german.getProperty(key)), key + " is missing");
			assertTrue(pageIds.containsAll(List.of("home", "new", "open", "info", "saveAs", "print", "export", "account")),
				pageIds.toString());
		} finally {
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Locale.setDefault(Locale.Category.FORMAT, format);
			Messages.reset();
		}
	}

	private static void walk(Set<String> shown, Set<String> tabTitles, Set<String> pageIds) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MenuManager manager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
			var work = com.microproject.ui.view.chart.ResourceGraphSettings.GraphType.WORK;
			assertEquals("Arbeit", manager.getString(work.messageKey()));
			assertEquals("Arbeit", manager.getString("RibbonUsageDetailWork.text"));
			assertEquals("Ist-Arbeit", manager.getString("RibbonUsageDetailActualWork.text"));
			SwingRibbonModel model = manager.getRibbon(MenuManager.STANDARD_RIBBON, null);
			JPanel host = manager.createRibbonPanel(MenuManager.STANDARD_RIBBON, null);
			ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
			ribbon.setVisibleContextualTabs(model.getTabs().stream().filter(SwingRibbonModel.RibbonTab::isContextual)
				.map(SwingRibbonModel.RibbonTab::getId).toList());
			// Wide enough that no group collapses behind a button.
			host.setSize(6000, 300);
			for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
				tabTitles.add(tab.getTitle());
				collectText(shown, tab.getTitle());
				if ("FileRibbonTask".equals(tab.getId())) continue;
				assertTrue(ribbon.selectTab(tab.getId()), tab.getId());
				host.doLayout();
				collect(shown, host);
			}
			// The active view renames its contextual tab, for example to "Gantt Chart Format".
			menuText("menu.properties").stringPropertyNames().stream()
				.filter(key -> key.endsWith(".contextualTitle")).sorted().forEach(key -> {
					ribbon.setContextualTabTitles(Map.of("FormatRibbonTask", manager.getString(key)));
					assertTrue(ribbon.selectTab("FormatRibbonTask"), key);
					tabTitles.add(manager.getString(key));
					collect(shown, host);
				});
			ribbon.setContextualTabTitles(Map.of());
			MenuDefinitionSupport.visitBackstagePages(host, backstage -> {
				UiComponentWalker.flatten(backstage).stream().map(Component::getName)
					.filter(name -> name != null && name.startsWith("officeBackstagePage-"))
					.forEach(name -> pageIds.add(name.substring("officeBackstagePage-".length())));
				collect(shown, backstage);
			});
		});
	}

	private static Properties menuText(String resource) {
		Properties all = new Properties();
		try (InputStream in = GermanRibbonAndBackstageTest.class.getResourceAsStream(resource);
				Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
			all.load(reader);
		} catch (IOException error) {
			throw new AssertionError(error);
		}
		all.keySet().removeIf(key -> key.toString().matches(".*\\.(action|icon|type|activation)"));
		return all;
	}

	private static String normalize(String text) {
		return text.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").strip();
	}

	/** Adds the whole text and, for HTML such as a ScreenTip, each of its parts. */
	private static void collectText(Set<String> shown, Object text) {
		if (text == null) return;
		String value = text.toString();
		if (!normalize(value).isEmpty()) shown.add(normalize(value));
		for (String part : value.split("<[^>]*>|\\n"))
			if (!part.isBlank()) shown.add(normalize(part));
	}

	private static void collect(Set<String> shown, Component root) {
		for (Component component : UiComponentWalker.flatten((java.awt.Container) root)) {
			if (component instanceof JLabel label) collectText(shown, label.getText());
			if (component instanceof AbstractButton button) collectText(shown, button.getText());
			if (component instanceof JTextComponent text && !text.isEditable()) collectText(shown, text.getText());
			if (component instanceof JComponent widget) {
				collectText(shown, widget.getToolTipText());
				collectBorder(shown, widget.getBorder());
				// The drop-down of a split button, menu button or gallery, and its submenus.
				if (widget.getClientProperty("MicroProject.ribbon.controlMenu") instanceof JPopupMenu popup)
					collect(shown, popup);
			}
			if (component instanceof JMenu menu) collect(shown, menu.getPopupMenu());
			if (component.getAccessibleContext() != null) {
				collectText(shown, component.getAccessibleContext().getAccessibleName());
				collectText(shown, component.getAccessibleContext().getAccessibleDescription());
			}
			if (component instanceof JComboBox<?> combo)
				for (int i = 0; i < combo.getItemCount(); i++) collectText(shown, combo.getItemAt(i));
			if (component instanceof JList<?> list)
				for (int i = 0; i < list.getModel().getSize(); i++) collectText(shown, list.getModel().getElementAt(i));
			if (component instanceof JTabbedPane tabs)
				for (int i = 0; i < tabs.getTabCount(); i++) collectText(shown, tabs.getTitleAt(i));
		}
	}

	private static void collectBorder(Set<String> shown, Border border) {
		if (border instanceof TitledBorder titled) collectText(shown, titled.getTitle());
		if (border instanceof CompoundBorder compound) {
			collectBorder(shown, compound.getOutsideBorder());
			collectBorder(shown, compound.getInsideBorder());
		}
	}
}
