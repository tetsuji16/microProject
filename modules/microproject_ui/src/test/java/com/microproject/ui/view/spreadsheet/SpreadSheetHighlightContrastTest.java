/*******************************************************************************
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
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Dictionary;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.view.configuration.SpreadSheetFieldArray;

/**
 * Issue #3207: the fill of View &gt; Data Highlight must keep its text readable in both themes,
 * including read-only cells and text colors chosen for a task.
 */
class SpreadSheetHighlightContrastTest {
	private static final Color LIGHT_HIGHLIGHT = new Color(255, 235, 132);
	private boolean originalDark;

	@BeforeEach
	void setUp() {
		FlatLafSupport.initialize();
		originalDark = ThemeManager.isDark();
	}

	@AfterEach
	void restore() {
		ThemeManager.applyTheme(originalDark);
	}

	@Test
	void highlightedTextIsReadableInBothThemesAndFollowsASwitch() throws Exception {
		ThemeManager.applyTheme(false);
		Fixture[] fixture = new Fixture[1];
		SwingUtilities.invokeAndWait(() -> fixture[0] = createFixture());
		SwingUtilities.invokeAndWait(() -> {
			assertReadable(fixture[0], "light");
		});
		for (boolean dark : new boolean[] { true, false }) {
			ThemeManager.applyTheme(dark);
			SwingUtilities.invokeAndWait(() -> {
				SwingUtilities.updateComponentTreeUI(fixture[0].sheet);
				layout(fixture[0].sheet);
				assertReadable(fixture[0], dark ? "dark" : "light");
			});
		}
	}

	@Test
	void paperKeepsTheLightFill() throws Exception {
		ThemeManager.applyTheme(true);
		SwingUtilities.invokeAndWait(() -> MicroProjectTheme.onPaper(() -> assertEquals(
				LIGHT_HIGHLIGHT.getRGB(), SpreadSheet.HIGHLIGHT_BACKGROUND.getRGB())));
	}

	private static void assertReadable(Fixture fixture, String theme) {
		SpreadSheet sheet = fixture.sheet;
		BufferedImage image = paint(sheet);
		saveEvidence(image, theme);
		List<String> unreadable = new ArrayList<>();
		int checked = 0;
		Color highlight = null;
		Color selected = null;
		Color normal = null;
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			for (int row : new int[] { fixture.highlightedRow, fixture.coloredRow, fixture.darkColoredRow }) {
				assertTrue(sheet.isTaskRowHighlighted(row), "precondition: row " + row + " is highlighted");
				Rectangle cell = sheet.getCellRect(row, column, false);
				Color fill = fill(image, cell);
				highlight = fill;
				double contrast = textContrast(image, cell, fill);
				if (contrast == 0)
					continue;
				checked++;
				// An icon can outshine the text of the name cell, so its color is checked too.
				contrast = Math.min(contrast, ColorLuminance.contrast(
						sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column).getForeground(), fill));
				if (contrast < 4.5)
					unreadable.add(sheet.getColumnName(column) + " row " + row + " " + String.format("%.2f", contrast));
			}
			if (selected == null)
				selected = fill(image, sheet.getCellRect(fixture.selectedRow, column, false));
			if (normal == null)
				normal = fill(image, sheet.getCellRect(fixture.normalRow, column, false));
		}
		assertTrue(checked > 3, "precondition: the highlighted rows show text, " + checked);
		assertTrue(unreadable.isEmpty(), theme + " text below 4.5:1 on the highlight " + highlight + ": " + unreadable);
		if ("light".equals(theme))
			assertEquals(LIGHT_HIGHLIGHT, highlight, "the light fill stays as it is");
		else
			assertTrue(ColorLuminance.isDark(highlight), "the dark theme needs a dark fill: " + highlight);
		assertNotEquals(highlight, selected, "highlighted and selected rows must differ");
		assertNotEquals(highlight, normal, "highlighted and normal rows must differ");
	}

	/**
	 * Paints every cell as the table does. The sheet has no window here, so composite renderers
	 * such as the name cell are laid out by hand.
	 */
	private static BufferedImage paint(SpreadSheet sheet) {
		BufferedImage image = new BufferedImage(sheet.getWidth(), sheet.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		try {
			for (int row = 0; row < sheet.getRowCount(); row++)
				for (int column = 0; column < sheet.getColumnCount(); column++) {
					Rectangle cell = sheet.getCellRect(row, column, true);
					Component component = sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column);
					component.setSize(cell.width, cell.height);
					component.doLayout();
					Graphics2D inCell = (Graphics2D) graphics.create(cell.x, cell.y, cell.width, cell.height);
					try {
						component.paint(inCell);
					} finally {
						inCell.dispose();
					}
				}
		} finally {
			graphics.dispose();
		}
		return image;
	}

	/** The most frequent color inside the cell's frame. */
	private static Color fill(BufferedImage image, Rectangle cell) {
		Map<Integer, Integer> counts = new HashMap<>();
		for (int y = cell.y + 2; y < cell.y + cell.height - 2; y++)
			for (int x = cell.x + 2; x < cell.x + cell.width - 2; x++)
				counts.merge(image.getRGB(x, y), 1, Integer::sum);
		return new Color(counts.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey());
	}

	/** The strongest contrast of any painted pixel against the fill; 0 for a cell without content. */
	private static double textContrast(BufferedImage image, Rectangle cell, Color fill) {
		double best = 0;
		for (int y = cell.y + 3; y < cell.y + cell.height - 3; y++)
			for (int x = cell.x + 3; x < cell.x + cell.width - 3; x++)
				if (image.getRGB(x, y) != fill.getRGB())
					best = Math.max(best, ColorLuminance.contrast(new Color(image.getRGB(x, y)), fill));
		return best;
	}

	private static void saveEvidence(BufferedImage image, String theme) {
		String directory = System.getProperty("highlight.evidence", System.getenv("HIGHLIGHT_EVIDENCE"));
		if (directory == null)
			return;
		try {
			new File(directory).mkdirs();
			ImageIO.write(image.getSubimage(0, 0, image.getWidth(), Math.min(image.getHeight(), 120)), "png", new File(directory, "highlight-" + theme + ".png"));
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	private static void layout(SpreadSheet sheet) {
		sheet.setSize(sheet.getPreferredSize());
		sheet.doLayout();
	}

	private static Fixture createFixture() {
		Dictionary.getInstance();
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("highlight-sheet-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		List<NormalTask> tasks = new ArrayList<>();
		for (String name : List.of("Highlighted", "Yellow text", "Navy text", "Selected", "Normal")) {
			NormalTask task = project.newNormalTaskInstance();
			task.setName(name);
			task.setDuration(8L * 3_600_000L);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
			tasks.add(task);
		}
		for (NormalTask task : tasks.subList(0, 4))
			task.setPercentComplete(1.0D);
		tasks.get(1).setFontColor(0xFFE000);
		tasks.get(2).setFontColor(0x000080);
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "highlight-sheet-test", null);
		reference.update();
		SpreadSheet sheet = new SpreadSheet();
		sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
		var fields = new SpreadSheetFieldArray();
		for (String field : List.of("Field.id", "Field.name", "Field.duration", "Field.start", "Field.totalSlack"))
			fields.addField(field);
		sheet.setCache(cache, fields, fields.getCellStyle(), fields.getActionList());
		((ViewNodeModelCache) cache).getViewTransformer().setHighlightFilterId("Filter.CompletedTasks");
		layout(sheet);
		int[] rows = tasks.stream().mapToInt(task -> sheet.taskNodeToViewRow(cache.getModel().search(task))).toArray();
		sheet.setRowSelectionInterval(rows[3], rows[3]);
		sheet.addColumnSelectionInterval(0, sheet.getColumnCount() - 1);
		return new Fixture(sheet, rows[0], rows[1], rows[2], rows[3], rows[4]);
	}

	private record Fixture(SpreadSheet sheet, int highlightedRow, int coloredRow, int darkColoredRow,
			int selectedRow, int normalRow) { }
}
