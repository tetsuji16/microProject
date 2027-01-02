/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.Locale;
import java.util.ResourceBundle;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiJourney.InputMechanism;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.gantt.GanttUI;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetColumnModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.ui.view.spreadsheet.renderer.WrappedCellLabel;
import com.microproject.undo.DataFactoryUndoController;

/** The same rendered task name remains fully visible when focus moves, without scrolling (#2237). */
class WrapTextFocusGuiAcceptanceTest {
	@Test
	@GuiJourney(InputMechanism.CELL_NAVIGATION)
	void nameTailAndGanttHitStayVisibleAcrossMouseAndKeyboardSelection(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "physical selection requires a desktop");
		Project project = project();
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			var robot = app.robot();
			var doc = onEdt(app.manager()::getCurrentFrame);
			var sheet = onEdt(doc::getTopSpreadSheet);
			int name = onEdt(() -> nameColumn(sheet));
			int width = onEdt(() -> setBreakpointWidth(sheet, name));
			int base = onEdt(() -> sheet.getRowHeight(0));
			click(robot, onEdt(() -> cell(sheet, 1, name)));
			var menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
			var format = GuiAcceptanceSupport.findShowingButtonByText(app.window(), menu.getString("GanttChartFormat.contextualTitle"));
			click(robot, screenBounds(format));
			GuiAcceptanceSupport.await(() -> onEdt(format::isSelected), "Gantt Format must be active");
			click(robot, screenBounds(RibbonGuiSupport.findVisibleOrExpand(robot, app.window(), "RibbonWrapText")));
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isColumnCellWrap("Field.name")
				&& sheet.getRowHeight(0) > base), "real Wrap Text must increase the row height");
			int referenceHeight = onEdt(() -> sheet.getRowHeight(0));
			int lineHeight = onEdt(() -> renderer(sheet, name).getFontMetrics(renderer(sheet, name).getFont()).getHeight());
			var reference = snapshot(doc, sheet, robot, name, referenceHeight, lineHeight);
			capture(robot, app, "wrap-focus-reference");
			assertTrue(reference.ink.cardinality() > 18,
				() -> "reference final line must contain glyphs, found " + reference.ink.cardinality());

			click(robot, onEdt(() -> cell(sheet, 0, name)));
			control(robot, KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> onEdt(() -> !sheet.isColumnCellWrap("Field.name")
				&& sheet.getRowHeight(0) == base && doc.getUndoController().canRedo()), "one Undo must restore the unwrapped row");
			control(robot, KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isColumnCellWrap("Field.name")
				&& sheet.getRowHeight(0) > base && !doc.getUndoController().canRedo()), "one Redo must restore wrapping");

			var a0 = snapshot(doc, sheet, robot, name, referenceHeight, lineHeight);
			click(robot, onEdt(() -> cell(sheet, 1, name)));
			var b = snapshot(doc, sheet, robot, name, referenceHeight, lineHeight);
			click(robot, onEdt(() -> cell(sheet, 0, name)));
			var a1 = snapshot(doc, sheet, robot, name, referenceHeight, lineHeight);
			key(robot, KeyEvent.VK_DOWN);
			var keyboardB = snapshot(doc, sheet, robot, name, referenceHeight, lineHeight);
			key(robot, KeyEvent.VK_UP);
			var keyboardA = snapshot(doc, sheet, robot, name, referenceHeight, lineHeight);

			// A wrapped display still edits the entire task name in the established single-line
			// editor. Entering and escaping that editor must not change either schedule geometry
			// or the wrapped display's final line (#4164).
			String originalName = onEdt(() -> sheet.getValueAt(0, name).toString());
			key(robot, KeyEvent.VK_F2);
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isEditing()
				&& sheet.getEditorComponent() instanceof NameCellComponent),
				"F2 must open the wrapped Name cell's editor");
			var editor = onEdt(() -> (NameCellComponent)sheet.getEditorComponent());
			GuiAcceptanceSupport.await(() -> onEdt(() -> editor.getTextComponent().isFocusOwner()),
				"the single-line name editor must own the physical focus");
			assertTrue(onEdt(() -> editor.getTextComponent() instanceof javax.swing.JTextField));
			assertEquals(originalName, onEdt(() -> ((javax.swing.JTextField)editor.getTextComponent()).getText()));
			assertEquals(referenceHeight, onEdt(() -> sheet.getRowHeight(0)), "editing must keep the wrapped row height");
			assertEquals(reference.nextCellY, onEdt(() -> sheet.getCellRect(1, name, true).y));
			capture(robot, app, "wrap-focus-editing");
			key(robot, KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> onEdt(() -> !sheet.isEditing()), "Escape must cancel the name edit");
			assertEquals(originalName, onEdt(() -> sheet.getValueAt(0, name).toString()));
			var canceled = snapshot(doc, sheet, robot, name, referenceHeight, lineHeight);
			sameGeometry(reference, canceled, width, "wrapped row after edit cancellation");

			capture(robot, app, "wrap-focus-final");
			assertEquals(0, a0.activeRow);
			assertEquals(1, b.activeRow);
			assertEquals(0, a1.activeRow);
			assertEquals(1, keyboardB.activeRow);
			assertEquals(0, keyboardA.activeRow);
			assertAll("same viewport, name tail and next Gantt bar across mouse/keyboard selection",
				() -> sameGeometry(reference, a0, width, "A before moving"),
				() -> sameGeometry(reference, b, width, "B after clicking next name"),
				() -> sameGeometry(reference, a1, width, "A after clicking back"),
				() -> sameGeometry(reference, keyboardB, width, "B after pressing Down"),
				() -> sameGeometry(reference, keyboardA, width, "A after pressing Up"));

			Path mpo = temp.resolve("wrap-focus.mpo");
			try (var output = Files.newOutputStream(mpo)) {
				assertTrue(new MpoFileImporter().saveProject(project, output));
			}
			var fields = readMpo(mpo).getFieldArray();
			assertEquals(java.util.List.of("Field.name"), java.util.stream.IntStream.range(1, fields.size())
				.filter(fields::isCellWrap).mapToObj(i -> fields.get(i).getId()).toList());
		}
	}

	@Test
	void opensTheOlderSampleMpoWithoutRewritingIt(@TempDir Path temp) throws Exception {
		Path source = Path.of(System.getProperty("microproject.project.dir", "."), "samples", "CCPM sample English.mpo");
		Path older = Files.copy(source, temp.resolve("older.mpo"));
		byte[] original = Files.readAllBytes(older);
		var fields = readMpo(older).getFieldArray();
		assertTrue(fields.size() > 1, "the historical fixture has saved columns");
		assertTrue(java.util.stream.IntStream.range(1, fields.size()).noneMatch(fields::isCellWrap));
		assertArrayEquals(original, Files.readAllBytes(older), "opening alone must not migrate the original archive");
	}

	private static Project readMpo(Path path) throws Exception {
		var importer = new MpoFileImporter();
		importer.setFileName(path.toString());
		importer.importFile();
		return importer.getProject();
	}

	private record Snapshot(int activeRow, int width, int rowHeight, int nextCellY, int nextBarY,
			boolean hitsNextTask, Rectangle visible, BitSet ink) { }

	private static Snapshot snapshot(DocumentFrame doc, SpreadSheet sheet, Robot robot, int name,
			int referenceHeight, int lineHeight) {
		var bounds = onEdt(() -> cell(sheet, 0, name));
		int top = referenceHeight - lineHeight - 3;
		var strip = new Rectangle(bounds.x + 8, bounds.y + top, bounds.width - 12, lineHeight);
		var ink = new BitSet(strip.width * strip.height);
		int insideRow = Math.max(0, Math.min(strip.height, bounds.height - top - 3));
		if (insideRow > 0) {
			var pixels = robot.createScreenCapture(new Rectangle(strip.x, strip.y, strip.width, insideRow));
			for (int y = 0; y < insideRow; y++) for (int x = 0; x < strip.width; x++) {
				int rgb = pixels.getRGB(x, y);
				if ((rgb >> 16 & 255) < 130 && (rgb >> 8 & 255) < 130 && (rgb & 255) < 130)
					ink.set(y * strip.width + x);
			}
		}
		return onEdt(() -> {
			var gantt = doc.getGanttView().getGantt();
			var node = gantt.getCache().getVisibleNodes().getElementAt(1);
			int x = (int) gantt.getCoord().toX(node.getStart() + (node.getEnd() - node.getStart()) / 2);
			double barY = ((GanttUI) gantt.getUI()).getBarY(1) + ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).offset() + ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).height() / 2;
			var hit = gantt.getUI().getNodeAt(x, barY);
			var next = sheet.getCellRect(1, name, true);
			boolean alignedHit = Math.abs(barY - (next.y + next.height / 2.0)) < 12
				&& gantt.getVisibleRect().contains(x, (int) barY) && hit != null && hit.getObject() == node;
			return new Snapshot(sheet.getSelection().getActiveRow(), bounds.width, bounds.height,
				next.y, gantt.getRowHeights().yOf(1), alignedHit, sheet.getVisibleRect(), ink);
		});
	}

	private static void sameGeometry(Snapshot reference, Snapshot actual, int width, String step) {
		var preservedTail = (BitSet) actual.ink.clone();
		preservedTail.and(reference.ink);
		assertAll(step,
			() -> assertEquals(width, actual.width, "selection must not change width"),
			() -> assertEquals(reference.visible, actual.visible, "no scrolling"),
			() -> assertEquals(reference.rowHeight, actual.rowHeight, "row height must not depend on selection"),
			() -> assertEquals(reference.nextCellY, actual.nextCellY, "following task top must stay fixed"),
			() -> assertEquals(actual.nextCellY, actual.nextBarY, "Gantt/table use the same geometry"),
			() -> assertTrue(actual.hitsNextTask, "hit must resolve the next task's visible bar"),
			() -> assertTrue(preservedTail.cardinality() * 5 >= reference.ink.cardinality() * 4,
				() -> "last-line raster must retain the reference glyphs, found " + preservedTail.cardinality()
					+ " of " + reference.ink.cardinality()));
	}

	private static int setBreakpointWidth(SpreadSheet sheet, int name) {
		var column = sheet.getColumnModel().getColumn(name);
		var component = renderer(sheet, name);
		var original = component.getBorder();
		try {
			int margin = sheet.getColumnModel().getColumnMargin();
			int fontHeight = component.getFontMetrics(component.getFont()).getHeight();
			for (int width = 115; width <= 270; width++) {
				component.setBorder(FlatUiSupport.spreadsheetActiveCellBorder());
				int active = WrappedCellLabel.height(component, width - margin, sheet.getLocale());
				component.setBorder(FlatUiSupport.tableCellBorder());
				int normal = WrappedCellLabel.height(component, width - margin, sheet.getLocale());
				// Choose a line-break threshold for the actual font/locale/DPI; the
				// old rendering incorrectly used these paint-border widths for layout.
				if (active > sheet.getRowHeight() && normal - active >= fontHeight) {
					column.setPreferredWidth(width);
					column.setWidth(width);
					((SpreadSheetColumnModel) sheet.getColumnModel()).markWidthManuallyAdjusted("Field.name");
					return width;
				}
			}
		} finally {
			component.setBorder(original);
		}
		throw new AssertionError("fixture must find an actual one-line threshold for the two outline widths");
	}

	private static NameCellComponent renderer(SpreadSheet sheet, int name) {
		return (NameCellComponent) sheet.prepareRenderer(sheet.getCellRenderer(0, name), 0, name);
	}

	private static int nameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++)
			if (sheet.getColumnModel().getColumn(column).getIdentifier() instanceof Field field && field.isNameField())
				return column;
		throw new AssertionError("missing Name column");
	}

	private static Rectangle cell(SpreadSheet sheet, int row, int name) {
		Rectangle bounds = sheet.getCellRect(row, name, true);
		Point point = sheet.getLocationOnScreen();
		bounds.translate(point.x, point.y);
		return bounds;
	}

	private static void control(Robot robot, int key) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		key(robot, key);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
	}

	private static void key(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.waitForIdle();
	}

	private static void capture(Robot robot, GuiProjectWindow app, String name) throws Exception {
		Path dir = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		Files.createDirectories(dir);
		ImageIO.write(robot.createScreenCapture(screenBounds(app.window())), "png",
			dir.resolve(name + "-" + Locale.getDefault().toLanguageTag() + ".png").toFile());
	}

	private static Project project() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("wrap-focus", undo), undo);
		project.initialize(false, false);
		for (int index = 0; index < 4; index++) {
			var task = project.createScriptedTask();
			task.setName(Locale.getDefault().getLanguage().equals("ja")
				? "計画を確認し、長いタスク名を指定した列幅で複数行に折り返して表示する作業 TailMark" + index
				: "Verify the full task name is wrapped across several lines in a moderately narrow column " + index);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
			task.setDuration(CalendarOption.getInstance().getMillisPerDay() * 4);
		}
		project.recalculate();
		return project;
	}
}
