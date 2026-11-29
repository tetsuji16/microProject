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
package com.microproject.ui.view.spreadsheet.renderer;

import java.awt.Color;
import java.awt.Font;

import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.format.SheetTextStyleCategory;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.view.TaskFontStyle;
import com.microproject.ui.view.spreadsheet.time.TimeSpreadSheet;

/** Applies the ROW_AND_COLUMN_TITLES category to sheet header cells. */
final class SheetTextStyleRendererSupport {
	private SheetTextStyleRendererSupport() {
	}

	private static Project projectFor(JTable table) {
		if (table instanceof TimeSpreadSheet time)
			return time.getProject();
		if (SwingUtilities.getAncestorOfClass(DocumentFrame.class, table) instanceof DocumentFrame frame)
			return frame.getProject();
		return null;
	}

	static SheetTextFormat titlesFor(JTable table) {
		Project project = projectFor(table);
		return project == null ? null : project.getSheetTextStyles().get(SheetTextStyleCategory.ROW_AND_COLUMN_TITLES);
	}

	static void applyTitles(JLabel component, JTable table) {
		SheetTextFormat titles = titlesFor(table);
		if (titles == null)
			return;
		Font base = component.getFont();
		component.setFont(TaskFontStyle.resolveFont(base, titles));
		Color color = TaskFontStyle.resolveColor(null, component.getForeground(), titles);
		if (color != null)
			component.setForeground(color);
	}
}
