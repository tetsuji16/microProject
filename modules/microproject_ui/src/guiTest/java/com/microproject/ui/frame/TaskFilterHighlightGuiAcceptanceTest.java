/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.swing.AbstractButton;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.transform.TransformList;
import com.microproject.node.transform.ViewConfiguration;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.sorting.TaskSortSpec;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Windows desktop evidence for View &gt; Data &gt; Highlight on the task table (#2688): the matching row is
 * marked while every row, the order, the selection and the document stay as they were.
 */
class TaskFilterHighlightGuiAcceptanceTest {
	private static final long HOUR = 3_600_000L;
	private static final String CONDITION = "Filter.IncompleteTasks";
	@TempDir Path files;

	@Test
	void highlightMarksOnlyTheIncompleteTaskAndLeavesRowsSelectionAndDocumentUntouched() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("highlight GUI", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask a = task(project, "A done", 1.0d);
		NormalTask b = task(project, "B open", 0.0d);
		NormalTask c = task(project, "C done", 1.0d);
		project.recalculate();
		ViewTransformer shared = ViewConfiguration.getView("Gantt").getTransform();
		String previousFilter = shared.getUserFilterId();
		try (var window = GuiProjectWindow.open(project)) {
			Robot robot = window.robot();
			onEdt(() -> {
				window.window().setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
				return null;
			});
			window.activate();
			GuiAcceptanceSupport.awaitLaidOut(window.window(), "main project window did not finish layout");
			SpreadSheet sheet = onEdt(() -> window.manager().getCurrentFrame().getActiveSpreadSheet());
			int percent = onEdt(() -> {
				var dictionary = com.microproject.configuration.FieldDictionary.getInstance();
				sheet.setFieldArray(new ArrayList<>(List.of(dictionary.getFieldFromId("Field.id"),
					dictionary.getFieldFromId("Field.name"), dictionary.getFieldFromId("Field.percentComplete"))));
				for (int i = 0; i < sheet.getColumnCount(); i++)
					if (sheet.getColumnModel().getColumn(i).getIdentifier() instanceof com.microproject.field.Field field
						&& "Field.percentComplete".equals(field.getId())) return i;
				return -1;
			});
			assertTrue(percent >= 0, "the table must show Percent Complete");
			ViewTransformer transformer = onEdt(() -> ((com.microproject.ui.view.model.transform.NodeCacheTransformer)
				sheet.getCache().getVisibleNodes().getTransformer()).getTransformer());
			List<String> order = List.of("A done", "B open", "C done");
			assertEquals(order, onEdt(() -> rows(sheet)));
			String conditionName = TransformList.getInstance("user_filters").getFactory(CONDITION).getName();

			// Baseline of the document before any highlight is chosen.
			AbstractButton viewTab = GuiAcceptanceSupport.findShowingButtonByText(window.window(),
				java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
			WindowAcceptanceAssertions.clickComponent(robot, viewTab);
			GuiAcceptanceSupport.await(viewTab::isSelected, "the View ribbon tab did not become selected");

			Snapshot before = onEdt(() -> snapshot(project, undo, List.of(a, b, c)));
			java.util.Map<String, String> mpoBefore = mpoEntries(project, files.resolve("before.mpo"));
			onEdt(() -> {
				sheet.changeSelection(rows(sheet).indexOf("C done"), 1, false, false);
				return null;
			});
			String selectedBefore = onEdt(() -> selectedNames(sheet));
			assertEquals("C done", selectedBefore);

			chooseHighlight(window, robot, conditionName);
			assertEquals(CONDITION, transformer.getHighlightFilterId(), "the ribbon drop-down must choose the condition");
			assertEquals(before, onEdt(() -> snapshot(project, undo, List.of(a, b, c))),
				"choosing a highlight must not mark the document changed or touch the schedule or Undo history");
			java.util.Map<String, String> mpoHighlighted = mpoEntries(project, files.resolve("highlighted.mpo"));
			assertEquals(mpoBefore, mpoHighlighted, "the saved MPO content must be identical with the highlight chosen: "
				+ differences(mpoBefore, mpoHighlighted));
			assertEquals(order, onEdt(() -> rows(sheet)), "highlighting must keep every row in order");
			assertEquals(List.of(false, true, false), onEdt(() -> marks(sheet)), "only the incomplete task is marked");
			assertEquals(onEdt(() -> cacheRows(sheet)), order, "the Gantt side shares the same rows in the same order");
			assertEquals("C done", onEdt(() -> selectedNames(sheet)), "highlighting must not move the selection");
			Color marked = onEdt(() -> background(sheet, 1));
			assertNotEquals(onEdt(() -> background(sheet, 0)), marked, "the marked row must look different from a plain row");
			onEdt(() -> {
				sheet.changeSelection(1, 1, false, false);
				return null;
			});
			assertTrue(onEdt(() -> sheet.isTaskRowHighlighted(1)));
			assertNotEquals(marked, onEdt(() -> background(sheet, 1)), "a selected row keeps the selection look, distinct from the mark");
			onEdt(() -> {
				sheet.clearSelection();
				return null;
			});

			// Sorting by name descending must not move the mark to another task.
			onEdt(() -> {
				transformer.setTaskSortSpec(new TaskSortSpec(List.of(new TaskSortSpec.Key("Sorter.Name", false)), false));
				return null;
			});
			GuiAcceptanceSupport.await(() -> List.of("C done", "B open", "A done").equals(rowsOnEdt(sheet)),
				"descending name sort did not rebuild the table");
			assertEquals(List.of(false, true, false), onEdt(() -> marks(sheet)), "the mark follows the task, not the row index");
			assertEquals(List.of("B open"), onEdt(() -> markedNames(sheet)));
			onEdt(() -> {
				transformer.setTaskSortSpec(TaskSortSpec.outlineDefault());
				return null;
			});
			GuiAcceptanceSupport.await(() -> order.equals(rowsOnEdt(sheet)), "clearing the sort did not restore the outline order");

			// The ordinary filter of the same condition hides rows and does not depend on the highlight.
			onEdt(() -> {
				transformer.setUserFilterId(CONDITION);
				return null;
			});
			GuiAcceptanceSupport.await(() -> List.of("B open").equals(rowsOnEdt(sheet)), "the ordinary filter must still hide rows");
			assertEquals(List.of("B open"), onEdt(() -> markedNames(sheet)));
			onEdt(() -> {
				transformer.setUserFilterId(ViewTransformer.FILTER_NONE_ID);
				return null;
			});
			GuiAcceptanceSupport.await(() -> order.equals(rowsOnEdt(sheet)), "clearing the filter did not restore every row");
			assertEquals(CONDITION, transformer.getHighlightFilterId(), "clearing the filter keeps the highlight");

			// B 0 -> 100%: the mark disappears; Undo brings it back.
			int rowB = onEdt(() -> rows(sheet).indexOf("B open"));
			onEdt(() -> {
				sheet.changeSelection(rowB, percent, false, false);
				assertTrue(sheet.editCellAt(rowB, percent, null));
				sheet.getEditorComponent().requestFocusInWindow();
				return null;
			});
			GuiAcceptanceSupport.await(sheet::isEditing, "the table editor did not open");
			robot.keyPress(KeyEvent.VK_CONTROL);
			key(robot, KeyEvent.VK_A);
			robot.keyRelease(KeyEvent.VK_CONTROL);
			key(robot, KeyEvent.VK_1);
			key(robot, KeyEvent.VK_0);
			key(robot, KeyEvent.VK_0);
			key(robot, KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> b.getPercentComplete() == 1.0d, "the table edit did not commit 100%");
			GuiAcceptanceSupport.await(() -> marksOnEdt(sheet).equals(List.of(false, false, false)),
				"the completed task must lose its mark");
			clickCommand(window, "RibbonTopBarUndo");
			GuiAcceptanceSupport.await(() -> b.getPercentComplete() == 0.0d, "Undo did not restore progress");
			GuiAcceptanceSupport.await(() -> marksOnEdt(sheet).equals(List.of(false, true, false)),
				"Undo must bring the mark back");
			assertEquals(order, onEdt(() -> rows(sheet)));

			// Switching the highlight off through the ribbon leaves the document as it was.
			Snapshot settled = onEdt(() -> snapshot(project, undo, List.of(a, b, c)));
			assertEquals(before.tasks(), settled.tasks(), "Undo must restore the schedule values of the edited task");
			java.util.Map<String, String> mpoSettled = mpoEntries(project, files.resolve("settled.mpo"));
			chooseClear(window, robot);
			assertTrue(transformer.isNoneHighlight());
			assertEquals(List.of(false, false, false), onEdt(() -> marks(sheet)));
			assertEquals(settled, onEdt(() -> snapshot(project, undo, List.of(a, b, c))),
				"clearing the highlight must not change the document");

			// Read-only documents can still be viewed with a highlight, and nothing is written.
			project.setReadOnly(true);
			Snapshot readOnlyBefore = onEdt(() -> snapshot(project, undo, List.of(a, b, c)));
			chooseHighlight(window, robot, conditionName);
			assertEquals(List.of(false, true, false), onEdt(() -> marks(sheet)), "a read-only document can be highlighted");
			assertEquals(readOnlyBefore, onEdt(() -> snapshot(project, undo, List.of(a, b, c))));
			project.setReadOnly(false);
			chooseClear(window, robot);

			assertEquals(settled, onEdt(() -> snapshot(project, undo, List.of(a, b, c))), "toggling highlights must not change the document");
			java.util.Map<String, String> mpoAfter = mpoEntries(project, files.resolve("after.mpo"));
			assertEquals(mpoSettled, mpoAfter, "the saved MPO content must be identical with and without a highlight: "
				+ differences(mpoSettled, mpoAfter));
		} finally {
			shared.setHighlightFilterId(ViewTransformer.FILTER_NONE_ID);
			shared.setUserFilterId(previousFilter);
			shared.setTaskSortSpec(TaskSortSpec.outlineDefault());
		}
	}

	private record Snapshot(boolean dirty, List<String> undoNames, List<List<Object>> tasks) { }

	private static Snapshot snapshot(Project project, DataFactoryUndoController undo, List<NormalTask> tasks) {
		List<List<Object>> values = new ArrayList<>();
		for (NormalTask task : tasks)
			values.add(List.of(task.getName(), task.getStart(), task.getEnd(), task.getDuration(), task.getPercentComplete()));
		return new Snapshot(project.isDirty(), undo.getUndoNames(50), values);
	}

	/** Content of every entry of the saved MPO by name, so two saves can be compared without the container's own timestamps. */
	private static java.util.Map<String, String> mpoEntries(Project project, Path file) throws Exception {
		MpoFileImporter writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		java.util.Map<String, String> entries = new java.util.TreeMap<>();
		try (ZipFile zip = new ZipFile(file.toFile())) {
			var all = zip.entries();
			while (all.hasMoreElements()) {
				ZipEntry entry = all.nextElement();
				try (var in = zip.getInputStream(entry)) {
					// The wall-clock save time and the digest that covers it differ between any two saves.
					entries.put(entry.getName(), new String(in.readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1)
						.replaceAll("<CurrentDate>[^<]*</CurrentDate>", "<CurrentDate/>")
						.replaceAll("(?i)sha256=\"[0-9a-f]*\"", "sha256=\"\""));
				}
			}
		}
		return entries;
	}

	private static String differences(java.util.Map<String, String> left, java.util.Map<String, String> right) {
		List<String> names = new ArrayList<>();
		for (String name : new java.util.TreeSet<>(java.util.stream.Stream.concat(left.keySet().stream(), right.keySet().stream()).toList()))
			if (!java.util.Objects.equals(left.get(name), right.get(name))) {
				String l = left.getOrDefault(name, ""), r = right.getOrDefault(name, "");
				int at = 0;
				while (at < l.length() && at < r.length() && l.charAt(at) == r.charAt(at)) at++;
				names.add(name + "@" + at + " [" + l.substring(Math.max(0, at - 40), Math.min(l.length(), at + 60)) + " | "
					+ r.substring(Math.max(0, at - 40), Math.min(r.length(), at + 60)) + "]");
			}
		return String.join("; ", names);
	}

	private static NormalTask task(Project project, String name, double completion) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(8L * HOUR);
		if (completion > 0d) task.setPercentComplete(completion);
		return task;
	}

	private static List<String> rows(SpreadSheet sheet) {
		List<String> names = new ArrayList<>();
		for (int i = 0; i < sheet.getRowCount(); i++)
			if (sheet.getNodeAtViewRow(i) != null && sheet.getNodeAtViewRow(i).getImpl() instanceof NormalTask task)
				names.add(task.getName());
		return names;
	}

	private static List<String> rowsOnEdt(SpreadSheet sheet) {
		try {
			return onEdt(() -> rows(sheet));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static List<Boolean> marksOnEdt(SpreadSheet sheet) {
		try {
			return onEdt(() -> marks(sheet));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static List<String> cacheRows(SpreadSheet sheet) {
		List<String> names = new ArrayList<>();
		for (var node : sheet.getCache().getVisibleNodes().getElements())
			if (node.getNode().getImpl() instanceof NormalTask task) names.add(task.getName());
		return names;
	}

	private static List<Boolean> marks(SpreadSheet sheet) {
		List<Boolean> marks = new ArrayList<>();
		for (int i = 0; i < sheet.getRowCount(); i++) {
			var node = sheet.getNodeAtViewRow(i);
			if (node != null && node.getImpl() instanceof NormalTask) marks.add(sheet.isTaskRowHighlighted(i));
			else assertFalse(sheet.isTaskRowHighlighted(i), "only task rows are ever marked");
		}
		return marks;
	}

	private static List<String> markedNames(SpreadSheet sheet) {
		List<String> names = new ArrayList<>();
		List<String> rows = rows(sheet);
		for (int i = 0; i < rows.size(); i++) if (sheet.isTaskRowHighlighted(i)) names.add(rows.get(i));
		return names;
	}

	private static String selectedNames(SpreadSheet sheet) {
		List<String> rows = rows(sheet);
		List<String> selected = new ArrayList<>();
		for (int row : sheet.getSelectedRows()) selected.add(rows.get(row));
		return String.join(",", selected);
	}

	private static Color background(SpreadSheet sheet, int row) {
		return sheet.prepareRenderer(sheet.getCellRenderer(row, 1), row, 1).getBackground();
	}

	private static void chooseHighlight(GuiProjectWindow window, Robot robot, String conditionName) throws Exception {
		JPopupMenu popup = openHighlightPopup(window, robot);
		var item = UiComponentWalker.flatten(popup).stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> conditionName.equals(button.getText())).findFirst()
			.orElseThrow(() -> new AssertionError("The Highlight list has no entry " + conditionName));
		WindowAcceptanceAssertions.clickComponent(robot, item);
		GuiAcceptanceSupport.await(() -> !popup.isShowing(), "the Highlight list did not close");
	}

	private static void chooseClear(GuiProjectWindow window, Robot robot) throws Exception {
		JPopupMenu popup = openHighlightPopup(window, robot);
		var item = UiComponentWalker.flatten(popup).stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> "RibbonHighlightClear".equals(button.getActionCommand())).findFirst()
			.orElseThrow(() -> new AssertionError("The Highlight list has no No Highlight entry"));
		WindowAcceptanceAssertions.clickComponent(robot, item);
		GuiAcceptanceSupport.await(() -> !popup.isShowing(), "the Highlight list did not close");
	}

	private static JPopupMenu openHighlightPopup(GuiProjectWindow window, Robot robot) throws Exception {
		AbstractButton trigger = RibbonGuiSupport.findVisibleOrExpand(robot, window.window(), "RibbonHighlight");
		GuiAcceptanceSupport.await(trigger::isEnabled, "Highlight is disabled");
		JPopupMenu popup = (JPopupMenu) trigger.getClientProperty("MicroProject.ribbon.controlMenu");
		assertNotNull(popup, "Highlight must expose its list");
		WindowAcceptanceAssertions.clickComponent(robot, trigger);
		GuiAcceptanceSupport.await(popup::isShowing, "the Highlight list did not open");
		return popup;
	}

	private static void clickCommand(GuiProjectWindow window, String command) throws Exception {
		Robot robot = window.robot();
		var button = RibbonGuiSupport.findVisibleOrExpand(robot, window.window(), command);
		GuiAcceptanceSupport.await(button::isEnabled, "command is disabled: " + command);
		WindowAcceptanceAssertions.clickComponent(robot, button);
	}

	private static void key(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		FutureTask<T> task = new FutureTask<>(action);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}
}
