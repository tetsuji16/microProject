/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.spreadsheet.renderer;

import com.microproject.ui.util.CalendarDisplayPreference;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.undo.DataFactoryUndoController;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.util.Date;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import static org.junit.jupiter.api.Assertions.*;

class DateRendererSecondaryGeometryTest {
	@Test
	void leapMonthDatePaintsTwoLinesWhenEnabledAndHasNoStaleSecondLineWhenTurnedOff() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var previous = CalendarDisplayPreference.current();
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("calendar renderer", undo), undo);
			project.initialize(false, false);
			project.createScriptedTask().setName("Date renderer fixture");
			project.recalculate();
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "calendar-date-renderer", null);
			var sheet = new SpreadSheet();
			try {
				sheet.setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
				SpreadSheetUtils.setFieldsAndContext(sheet, cache, SpreadSheetCategories.taskSpreadsheetCategory,
					"Spreadsheet.Task.entry", true);
				sheet.bindCellWrap(project, null);
				var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel();
				int column = -1;
				for (int index = 0; index < sheet.getColumnCount(); index++) {
					if ("Field.start".equals(model.getFieldInViewColumn(index).getId())) {
						column = index;
						break;
					}
				}
				assertTrue(column >= 0, "fixture has a production Start column");
				assertTrue(sheet.supportsStackedCalendarDates());

				var date = Date.from(Instant.parse("2025-07-25T12:00:00Z"));
				var renderer = new DateRenderer();
				CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
				int single = renderer.getTableCellRendererComponent(sheet, date, false, false, 0, column).getPreferredSize().height;
				assertFalse(renderer.hasSecondaryLine());
				CalendarDisplayPreference.select(CalendarDisplayPreference.CHINESE_LUNISOLAR);
				JLabel label = (JLabel) renderer.getTableCellRendererComponent(sheet, date, false, false, 0, column);
				assertTrue(renderer.hasSecondaryLine());
				assertTrue(label.getAccessibleContext().getAccessibleName().contains("2025"));
				int height = label.getPreferredSize().height;
				assertTrue(height >= single + label.getFontMetrics(label.getFont()).getHeight());
				label.setBackground(Color.WHITE);
				label.setForeground(Color.BLACK);
				label.setBorder(null);
				label.setOpaque(true);
				label.setSize(label.getPreferredSize().width + 20, height);
				var image = new BufferedImage(label.getWidth(), height, BufferedImage.TYPE_INT_RGB);
				var graphics = image.createGraphics();
				try { label.paint(graphics); } finally { graphics.dispose(); }
				assertTrue(containsInk(image, 0, height / 2), "primary line did not paint");
				assertTrue(containsInk(image, height / 2, height), "secondary line did not paint");
				CalendarDisplayPreference.select(CalendarDisplayPreference.GREGORIAN);
				renderer.getTableCellRendererComponent(sheet, date, false, false, 0, column);
				assertFalse(renderer.hasSecondaryLine());
				assertNull(renderer.getToolTipText());
				assertEquals(single, renderer.getPreferredSize().height);
				assertEquals(Instant.parse("2025-07-25T12:00:00Z"), date.toInstant());
			} finally {
				CalendarDisplayPreference.select(previous);
				sheet.cleanUp();
				cache.close();
				reference.close();
			}
		});
	}

	private static boolean containsInk(BufferedImage image, int top, int bottom) {
		for (int y = top; y < bottom; y++)
			for (int x = 0; x < image.getWidth(); x++)
				if ((image.getRGB(x, y) & 0x00ffffff) < 0x007f7f7f) return true;
		return false;
	}
}
