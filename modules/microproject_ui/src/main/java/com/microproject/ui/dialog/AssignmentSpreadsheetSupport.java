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
package com.microproject.ui.dialog;

import java.awt.Component;

import javax.swing.JScrollPane;

import com.microproject.association.AssociationList;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.i18n.Messages;

/** Canonical creation, refresh, and document-cache wiring for assignment lists. */
final class AssignmentSpreadsheetSupport {
	private static final String RELEASED = AssignmentSpreadsheetSupport.class.getName() + ".released";

	enum Perspective {
		TASK_ASSIGNMENTS(false, "View.TaskInformation.Assignments",
				UsageDetailView.resourceAssignmentSpreadsheetCategory, true, false, false, true),
		RESOURCE_ASSIGNMENTS(true, "View.ResourceInformation.Assignments",
				UsageDetailView.taskAssignmentSpreadsheetCategory, false, true, true, false);

		private final boolean taskRows;
		private final String viewName;
		private final String category;
		private final boolean leftAssociation;
		private final boolean modifyColumns;
		private final boolean documentCacheUsesTaskRows;
		private final boolean fireUpdateAll;

		Perspective(boolean taskRows, String viewName, String category, boolean leftAssociation,
				boolean modifyColumns, boolean documentCacheUsesTaskRows, boolean fireUpdateAll) {
			this.taskRows = taskRows;
			this.viewName = viewName;
			this.category = category;
			this.leftAssociation = leftAssociation;
			this.modifyColumns = modifyColumns;
			this.documentCacheUsesTaskRows = documentCacheUsesTaskRows;
			this.fireUpdateAll = fireUpdateAll;
		}
	}

	private AssignmentSpreadsheetSupport() {
	}

	static SpreadSheet create(Component owner, Perspective perspective) {
		DocumentFrame document = GraphicManager.getInstance(owner).getCurrentFrame();
		NodeModelCache cache = document.createCache(perspective.taskRows, Messages.getString(perspective.viewName));
		try {
			cache.update();
			SpreadSheet sheet = SpreadSheetUtils.createFilteredSpreadsheet(cache,
					perspective.category, UsageDetailView.getUsageAssignmentSpreadsheetId(perspective.taskRows),
					perspective.leftAssociation, new String[] { MenuActionConstants.ACTION_DELETE });
			if (perspective.modifyColumns) {
				sheet.setCanModifyColumns(true);
				sheet.setCanSelectFieldArray(true);
			}
			return sheet;
		} catch (RuntimeException | Error failure) {
			cache.close();
			throw failure;
		}
	}

	static JScrollPane scrollPane(SpreadSheet sheet) {
		return SpreadSheetUtils.makeSpreadsheetScrollPane(sheet);
	}

	static void update(SpreadSheet sheet, AssociationList assignments, Perspective perspective) {
		if (released(sheet)) return;
		SpreadSheetUtils.updateFilteredSpreadsheet(sheet, assignments == null ? new AssociationList() : assignments);
		if (perspective.fireUpdateAll)
			((SpreadSheetModel) sheet.getModel()).fireUpdateAll();
	}

	static void selectDocument(SpreadSheet sheet, DocumentFrame document, Perspective perspective) {
		if (released(sheet) || document == null)
			return;
		NodeModelCache previous = sheet.getCache();
		NodeModelCache cache = document.createCache(perspective.documentCacheUsesTaskRows,
				Messages.getString(perspective.viewName));
		try {
			sheet.setCache(cache);
		} finally {
			// The dialog owns both private views. Keep the installed view if a table
			// notification throws after rebind; otherwise release the uninstalled one.
			if (sheet.getCache() == cache) {
				if (previous != null && previous != cache) previous.close();
			} else {
				cache.close();
			}
		}
	}

	/** A hidden information dialog is reusable; only its actual disposal releases this view. */
	static void release(SpreadSheet sheet) {
		if (sheet == null) return;
		Runnable release = () -> {
			if (released(sheet)) return;
			sheet.putClientProperty(RELEASED, Boolean.TRUE);
			if (sheet.getCache() != null) sheet.getCache().close();
		};
		// The reference cache's binding list belongs to the UI thread.
		if (javax.swing.SwingUtilities.isEventDispatchThread()) release.run();
		else javax.swing.SwingUtilities.invokeLater(release);
	}

	private static boolean released(SpreadSheet sheet) {
		return sheet == null || Boolean.TRUE.equals(sheet.getClientProperty(RELEASED));
	}
}
