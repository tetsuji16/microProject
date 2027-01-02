package com.microproject.ui.view.spreadsheet.renderer;

import static com.microproject.ui.LayoutDiagnostics.describe;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;

/** Issue #3135: the text of a task sheet cell stays put when the cell is selected or edited. */
class CellTextPositionTest {
	private static final List<String> FIELDS = List.of("Field.name", "Field.duration", "Field.percentComplete");

	@Test
	void selectingACellDoesNotMoveItsText() throws Exception {
		withTaskSheet(sheet -> {
			for (String field : FIELDS) {
				int column = column(sheet, field);
				Rectangle plain = ink(rendered(sheet, column, false), sheet, column);
				assertEquals(plain, ink(rendered(sheet, column, true), sheet, column), () -> field + describe(sheet));
			}
		});
	}

	@Test
	void editingACellDoesNotMoveItsText() throws Exception {
		withTaskSheet(sheet -> {
			for (String field : FIELDS) {
				int column = column(sheet, field);
				Rectangle plain = ink(rendered(sheet, column, false), sheet, column);
				assertTrue(sheet.editCellAt(0, column), field);
				try {
					Component editor = sheet.getEditorComponent();
					collapseSelection(editor);
					Rectangle editing = ink(editor, sheet, column);
					assertEquals(plain.x, editing.x, 1, field + " left edge");
					assertEquals(plain.y, editing.y, () -> field + " top edge" + describe(editor));
					assertEquals(plain.x + plain.width, editing.x + editing.width, 1, field + " right edge");
				} finally {
					sheet.getCellEditor().cancelCellEditing();
				}
			}
		});
	}

	/** Issue #4164: a font that nearly fills the row used to sit one pixel lower in the editor than in the cell. */
	@ParameterizedTest
	@ValueSource(strings = { "Dialog", "SansSerif", "Serif", "Monospaced", "Noto Sans JP" })
	void editingDoesNotMoveTheTextDownWhateverTheFontHeight(String family) throws Exception {
		List<String> moved = new ArrayList<>();
		for (int size = 9; size <= 16; size++) {
			Font font = new FontUIResource(family, Font.PLAIN, size);
			withTaskSheet(font, sheet -> {
				for (int height : new int[] { sheet.getRowHeight(0), 20, 24, 41 }) {
					sheet.setRowHeight(0, height);
					for (String field : FIELDS) {
						int column = column(sheet, field);
						Rectangle plain = ink(rendered(sheet, column, false), sheet, column);
						assertTrue(sheet.editCellAt(0, column), field);
						Rectangle editing;
						try {
							Component editor = sheet.getEditorComponent();
							collapseSelection(editor);
							editing = ink(editor, sheet, column);
						} finally {
							sheet.getCellEditor().cancelCellEditing();
						}
						Rectangle cancelled = ink(rendered(sheet, column, false), sheet, column);
						if (plain.y != editing.y || plain.height != editing.height || !plain.equals(cancelled))
							moved.add(field + " " + font.getSize() + " pt, font height "
								+ sheet.getFontMetrics(font).getHeight() + " in row " + sheet.getRowHeight(0) + ": "
								+ plain + " -> " + editing + " -> " + cancelled);
					}
				}
			});
		}
		assertEquals(List.of(), moved);
	}

	private static void collapseSelection(Component component) {
		if (component instanceof JTextField text)
			text.select(0, 0);
		else if (component instanceof NameCellComponent name)
			collapseSelection(name.getTextComponent());
	}

	private static Component rendered(SpreadSheet sheet, int column, boolean selected) {
		if (selected)
			sheet.changeSelection(0, column, false, false);
		else
			sheet.clearSelection();
		assertEquals(selected, CellUtility.isActiveCell(sheet, 0, column, selected), "active cell");
		return sheet.getCellRenderer(0, column).getTableCellRendererComponent(
			sheet, sheet.getValueAt(0, column), selected, selected, 0, column);
	}

	/** Bounds of what is drawn inside the cell, leaving out the two outer pixels where the frame and grid lie. */
	private static Rectangle ink(Component cell, SpreadSheet sheet, int column) {
		Rectangle bounds = sheet.getCellRect(0, column, false);
		cell.setBounds(0, 0, bounds.width, bounds.height);
		// JTable validates the shared renderer for every paint; without this it keeps the indent of its last use.
		cell.invalidate();
		layout(cell);
		BufferedImage image = new BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		// Equal contrast keeps antialiased edges comparable on selection and edit backgrounds.
		Color foreground = cell.getForeground();
		Color background = cell.getBackground();
		try {
			cell.setForeground(Color.BLACK);
			cell.setBackground(Color.WHITE);
			cell.paint(graphics);
		} finally {
			cell.setForeground(foreground);
			cell.setBackground(background);
			graphics.dispose();
		}
		Rectangle ink = null;
		for (int y = 2; y < bounds.height - 2; y++)
			for (int x = 2; x < bounds.width - 2; x++)
				if (differs(image.getRGB(x, y), Color.WHITE.getRGB())) {
					if (ink == null) ink = new Rectangle(x, y, 1, 1);
					else ink.add(new Rectangle(x, y, 1, 1));
				}
		assertTrue(ink != null, "nothing was drawn in column " + column);
		return ink;
	}

	// Anti-aliased glyph fringes fade into different backgrounds, so only clearly visible pixels count.
	private static boolean differs(int left, int right) {
		int difference = 0;
		for (int shift = 0; shift <= 16; shift += 8)
			difference += Math.abs((left >> shift & 0xff) - (right >> shift & 0xff));
		return difference > 120;
	}

	private static void layout(Component component) {
		component.doLayout();
		if (component instanceof java.awt.Container container)
			for (Component child : container.getComponents())
				layout(child);
	}

	private static int column(SpreadSheet sheet, String fieldId) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			var field = model.getFieldInViewColumn(column);
			if (field != null && fieldId.equals(field.getId()))
				return column;
		}
		throw new AssertionError("missing column " + fieldId);
	}

	private interface SheetCheck {
		void run(SpreadSheet sheet) throws Exception;
	}

	private static void withTaskSheet(SheetCheck check) throws Exception {
		withTaskSheet(null, check);
	}

	private static void withTaskSheet(Font font, SheetCheck check) throws Exception {
		boolean wasDark = ThemeManager.isDark();
		List<Throwable> failures = new ArrayList<>();
		try {
			ThemeManager.applyTheme(false);
			SwingUtilities.invokeAndWait(() -> {
				// The theme installs the application font again when the test ends.
				if (font != null)
					for (String key : List.of("defaultFont", "Label.font", "Table.font", "TextField.font"))
						UIManager.put(key, font);
				var undo = new DataFactoryUndoController();
				Project project = Project.createProject(ResourcePool.createRourcePool("cell-text", undo), undo);
				project.initialize(false, false);
				NormalTask task = project.createScriptedTask();
				task.setName("Alpha task");
				var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
				try {
					var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "cell-text", null);
					cache.update();
					SpreadSheet sheet = new SpreadSheet();
					sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
					SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
						"Spreadsheet.Task.summary", true);
					check.run(sheet);
				} catch (Exception | AssertionError failure) {
					failures.add(failure);
				} finally {
					reference.close();
				}
			});
		} finally {
			ThemeManager.applyTheme(wasDark);
		}
		if (!failures.isEmpty())
			throw new AssertionError(failures.get(0).getMessage(), failures.get(0));
	}
}
