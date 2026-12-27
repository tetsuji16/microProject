/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.WindowEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import com.microproject.model.task.Project;
import com.microproject.options.EditOption;
import com.microproject.preference.ConfigurationFile;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.app.Main;
import com.microproject.ui.dialog.PreferencesDialogBox;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;

/** Runs the actual installDist Java entry in a disposable, sequential profile journey. */
final class StartupProfileProbe {
	static final long START = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	static final String TASK = "Synthetic profile task";
	static final String PATTERN = "yyyy-MM-dd";
	static final String TIMED_PATTERN = "yyyy-MM-dd HH:mm";

	public static void main(String[] args) {
		try {
			run(args[0], Path.of(args[1]));
		} catch (Throwable failure) {
			failure.printStackTrace(System.err);
			System.exit(2);
		}
	}

	private static void run(String mode, Path source) throws Exception {
		boolean cold = mode.equals("cold");
		check(cold || mode.equals("warm"), "unknown probe mode");
		Preferences locale = Preferences.userNodeForPackage(ConfigurationFile.class);
		Preferences format = Preferences.userNodeForPackage(GlobalPreferences.class).node("ui");
		Preferences counters = Preferences.userNodeForPackage(Main.class);
		check(Locale.US.equals(Locale.getDefault()), "both processes must begin in the same JVM language");
		Path launcherJar = Path.of(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		check(Files.isRegularFile(launcherJar) && "microproject_ui.jar".equals(launcherJar.getFileName().toString()),
			"not the installDist application entry: " + launcherJar);
		check(cold ? locale.get("locale", null) == null : "ja_JP".equals(locale.get("locale", null)),
			"unexpected saved language before startup");
		check(cold ? format.get("datePattern", null) == null : PATTERN.equals(format.get("datePattern", null)),
			"unexpected saved date pattern before startup");
		check(counters.getInt("microprojectRunNumber", 0) == (cold ? 0 : 1), "wrong initial startup counter");

		Main.main(new String[] { "--fileNames", source.toString() });
		await(() -> {
			MainRibbonFrame window = window();
			return window != null && window.isShowing() && window.getGraphicManager() != null
				&& window.getGraphicManager().getOpenProjects().size() == 1
				&& !window.getGraphicManager().getJobQueue().hasExecutingJobs();
		}, "actual entry did not open the authored MPO");
		MainRibbonFrame window = edt(StartupProfileProbe::window);
		Project project = edt(() -> window.getGraphicManager().getOpenProjects().getFirst());
		assertDocument(window, project, source, cold ? "File" : "ファイル", cold ? "6/3/30" : "2030-06-03");
		check(counters.getInt("microprojectRunNumber", -1) == (cold ? 1 : 2), "startup was not recorded exactly once");
		check(counters.getLong("microprojectFirstRun", 0) > 0, "first run not recorded");
		if (cold) {
			check(Locale.US.equals(Locale.getDefault()), "first process did not use the default locale");
			var oldManager = edt(window::getGraphicManager);
			Robot robot = new Robot();
			robot.setAutoDelay(40);
			openPreferences(robot, window, "Preferences");
			PreferencesDialogBox dialog = edt(StartupProfileProbe::preferences);
			selectCategory(robot, dialog, "Display");
			edt(() -> {
				setCustomPattern(dialog, "preferencesDatePattern", PATTERN);
				setCustomPattern(dialog, "preferencesDateTimePattern", TIMED_PATTERN);
				return null;
			});
			selectCategory(robot, dialog, "Language");
			edt(() -> {
				selectCombo(dialog, "ja");
				selectCombo(dialog, "Japan");
				return null;
			});
			click(robot, edt(() -> buttonWithText(dialog, "Apply")));
			await(() -> window.getGraphicManager() != oldManager && window.getGraphicManager() != null
				&& window.isShowing() && preferences() == null
				&& window.getGraphicManager().getOpenProjects().size() == 1,
				"normal Preferences Apply did not rebuild the same desktop");
			check(edt(StartupProfileProbe::window) == window, "language change replaced the owning window");
			check(edt(() -> window.getGraphicManager().getOpenProjects().getFirst()) == project,
				"language change replaced the owning project");
			assertDocument(window, project, source, "ファイル", "2030-06-03");
			check(counters.getInt("microprojectRunNumber", -1) == 1, "same-JVM rebuild counted as another process launch");
		}

		check(Locale.JAPAN.equals(Locale.getDefault()), "effective default locale was not Japanese");
		check(Locale.JAPAN.equals(Locale.getDefault(Locale.Category.FORMAT)), "format locale was not Japanese");
		check("ja_JP".equals(locale.get("locale", null)), "normal Preferences did not persist the language");
		check(PATTERN.equals(format.get("datePattern", null)), "date-only choice not persisted");
		check(TIMED_PATTERN.equals(format.get("dateTimePattern", null)), "date-time choice not persisted");
		check(edt(() -> PATTERN.equals(((SimpleDateFormat) EditOption.getInstance().getShortDateFormat()).toPattern())),
			"the active date formatter did not restore the custom pattern");
		check(edt(() -> "2030-06-03".equals(EditOption.getInstance().getShortDateFormat().format(new Date(START)))),
			"the active formatter disagreed with the independently authored date");
		// The isolated FilePreferencesFactory writes on flush. Do this explicitly,
		// then let the normal Window Close route terminate the child on success.
		Preferences.userRoot().flush();
		System.out.println("PROFILE_PROBE_OK " + mode + " pid=" + ProcessHandle.current().pid()
			+ " locale=" + Locale.getDefault() + " date=" + PATTERN + " run=" + counters.getInt("microprojectRunNumber", -1));
		System.out.flush();
		SwingUtilities.invokeLater(() -> window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)));
	}

	private static void assertDocument(MainRibbonFrame window, Project project, Path source,
			String fileLabel, String renderedDate) throws Exception {
		// Actual owning frame and task row; don't compare one formatter against another.
		String opened = edt(project::getFileName);
		check(opened != null && Files.isSameFile(source, Path.of(opened)), "wrong document identity");
		await(() -> {
			var manager = window.getGraphicManager();
			if (manager == null || manager.getFrameForProject(project) == null) return false;
			var document = manager.getFrameForProject(project);
			return document.isShowing() && document.getActiveSpreadSheet() != null
				&& document.getActiveSpreadSheet().isShowing() && project.getTaskList().size() == 1;
		}, "no visible task sheet after startup/rebuild");
		String actual = edt(() -> {
			check(project.getTaskList().size() == 1 && TASK.equals(project.getTaskList().getFirst().getName()),
				"wrong authored task");
			check(project.getTaskList().getFirst().getStart() == START, "authored start changed");
			check(!project.needsSaving(), "opening/rebuilding unexpectedly made the source dirty");
			var tab = (AbstractButton) named(window, "microProjectRibbonTab-FileRibbonTask");
			check(tab != null && tab.isShowing() && fileLabel.equals(tab.getText()),
				"wrong visible File label: " + (tab == null ? null : tab.getText()));
			SpreadSheet sheet = window.getGraphicManager().getFrameForProject(project).getActiveSpreadSheet();
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			int nameColumn = -1, startColumn = -1;
			for (int column = 0; column < sheet.getColumnCount(); column++) {
				var field = model.getFieldInViewColumn(column);
				if (field != null && "Field.name".equals(field.getId())) nameColumn = column;
				if (field != null && "Field.start".equals(field.getId())) startColumn = column;
			}
			check(nameColumn >= 0 && startColumn >= 0, "missing task-sheet columns");
			for (int row = 0; row < sheet.getRowCount(); row++) {
				var node = model.getNode(sheet.convertRowIndexToModel(row));
				if (node == null || node.getNode() == null || node.getNode().getImpl() != project.getTaskList().getFirst())
					continue;
				check(TASK.equals(String.valueOf(sheet.getValueAt(row, nameColumn))), "wrong task name in the table");
				var bounds = sheet.getCellRect(row, startColumn, true);
				sheet.scrollRectToVisible(bounds);
				check(sheet.getVisibleRect().intersects(bounds), "authored start cell is off-screen");
				Component start = sheet.prepareRenderer(sheet.getCellRenderer(row, startColumn), row, startColumn);
				check(start instanceof JLabel, "not a displayed date label");
				return ((JLabel) start).getText();
			}
			throw new AssertionError("named task row not found");
		});
		// A platform-selected secondary calendar is intentionally allowed. The
		// primary visible date must still be the independently fixed expected one.
		check(actual.equals(renderedDate) || actual.startsWith(renderedDate + " (")
			|| actual.startsWith("<html><nobr>" + renderedDate + "</nobr>"),
			"expected rendered date " + renderedDate + ", got " + actual);
		System.out.println("PROFILE_DOCUMENT label=" + fileLabel + " primaryDate=" + renderedDate + " actual=" + actual);
	}

	private static void openPreferences(Robot robot, MainRibbonFrame window, String title) throws Exception {
		click(robot, edt(() -> named(window, "microProjectRibbonTab-FileRibbonTask")));
		await(() -> showing(named(window, "officeBackstageNav-options")), "File did not open Backstage");
		click(robot, edt(() -> named(window, "officeBackstageNav-options")));
		await(() -> showing(named(window, "officeBackstageCommand-RibbonBackstageOptions")), "Options command not visible");
		click(robot, edt(() -> named(window, "officeBackstageCommand-RibbonBackstageOptions")));
		await(() -> preferences() != null && title.equals(preferences().getTitle()), "wrong Preferences dialog");
	}

	private static void selectCategory(Robot robot, PreferencesDialogBox dialog, String name) throws Exception {
		Point point = edt(() -> {
			JList<?> list = (JList<?>) named(dialog, "preferencesCategories");
			for (int i = 0; i < list.getModel().getSize(); i++) {
				if (!name.equals(list.getModel().getElementAt(i))) continue;
				list.ensureIndexIsVisible(i);
				var row = list.getCellBounds(i, i);
				var origin = list.getLocationOnScreen();
				return new Point(origin.x + row.x + row.width / 2, origin.y + row.y + row.height / 2);
			}
			throw new AssertionError("missing preferences category " + name);
		});
		click(robot, point);
	}

	private static void setCustomPattern(PreferencesDialogBox dialog, String name, String value) {
		AbstractButton radio = (AbstractButton) named(dialog, name + "Custom");
		check(showing(radio), "custom format choice unavailable for " + name);
		radio.doClick();
		JTextField field = (JTextField) named(dialog, name);
		check(showing(field) && field.isEditable(), "format field not editable for " + name);
		field.setText(value);
	}

	private static void selectCombo(Container parent, String value) {
		JComboBox<?> combo = showingCombo(parent, value);
		check(combo != null, "missing language/country: " + value);
		for (int i = 0; i < combo.getItemCount(); i++)
			if (value.equals(String.valueOf(combo.getItemAt(i)))) { combo.setSelectedIndex(i); return; }
		throw new AssertionError("missing value " + value);
	}

	private static JComboBox<?> showingCombo(Container parent, String value) {
		for (Component child : parent.getComponents()) {
			if (child instanceof JComboBox<?> combo && combo.isShowing())
				for (int i = 0; i < combo.getItemCount(); i++)
					if (value.equals(String.valueOf(combo.getItemAt(i)))) return combo;
			if (child instanceof Container nested) {
				JComboBox<?> found = showingCombo(nested, value);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static AbstractButton buttonWithText(Container parent, String text) {
		for (Component child : parent.getComponents()) {
			if (child instanceof AbstractButton button && button.isShowing() && text.equals(button.getText())) return button;
			if (child instanceof Container nested) {
				AbstractButton button = buttonWithText(nested, text);
				if (button != null) return button;
			}
		}
		return null;
	}

	private static boolean showing(Component component) {
		return component != null && component.isShowing();
	}

	private static Component named(Component root, String name) {
		if (name.equals(root.getName())) return root;
		if (root instanceof Container parent)
			for (Component child : parent.getComponents()) {
				Component found = named(child, name);
				if (found != null) return found;
			}
		return null;
	}

	private static MainRibbonFrame window() {
		return (MainRibbonFrame) MainFrameFactory.getMainFrame();
	}

	private static PreferencesDialogBox preferences() {
		return Arrays.stream(Window.getWindows()).filter(w -> w instanceof PreferencesDialogBox && w.isShowing())
			.map(PreferencesDialogBox.class::cast).findFirst().orElse(null);
	}

	private static void click(Robot robot, Component component) throws Exception {
		Point point = edt(() -> {
			check(showing(component), "click target is not showing");
			Point p = component.getLocationOnScreen();
			return new Point(p.x + component.getWidth() / 2, p.y + component.getHeight() / 2);
		});
		click(robot, point);
	}

	private static void click(Robot robot, Point point) {
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private static void await(Callable<Boolean> condition, String message) throws Exception {
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
		while (!edt(condition)) {
			check(System.nanoTime() < end, message);
			Thread.sleep(25);
		}
	}

	private static <T> T edt(Callable<T> operation) throws Exception {
		FutureTask<T> task = new FutureTask<>(operation);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}
