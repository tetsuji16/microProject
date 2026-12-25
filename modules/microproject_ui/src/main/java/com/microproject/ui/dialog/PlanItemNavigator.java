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

import java.awt.Frame;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.SwingUtilities;

import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.view.spreadsheet.SpreadSheet;

/**
 * Selects a task or resource named by a dialog in the document window behind it. The dialog
 * stays open, and nothing is selected, unless that window shows the same project, no table is
 * being edited and the row is visible. Navigation changes no project data.
 */
final class PlanItemNavigator {
	/** The parts of the document window that navigation needs. */
	interface Window {
		Project project();
		/** The table that has the current view, or null. */
		SpreadSheet currentSheet();
		SpreadSheet showTaskSheet();
		SpreadSheet showResourceSheet();
		/** Remembers the views now shown; running the result brings them back. */
		Runnable rememberView();
	}

	private PlanItemNavigator() { }

	/** The document window of the dialog's owner, or null when there is none. */
	static Window windowOf(Frame owner) {
		GraphicManager manager = GraphicManager.getInstance(owner);
		DocumentFrame frame = manager == null ? null : manager.getCurrentFrame();
		if (frame == null || manager.getFrame() != owner) return null;
		return new Window() {
			@Override public Project project() {
				return frame.getProject();
			}

			@Override public SpreadSheet currentSheet() {
				return frame.getActiveSpreadSheet();
			}

			@Override public Runnable rememberView() {
				return frame.captureViews();
			}

			@Override public SpreadSheet showTaskSheet() {
				if (frame.getActiveTopView() != frame.getGanttView()) frame.activateTaskSheetView();
				return frame.getTopSpreadSheet();
			}

			@Override public SpreadSheet showResourceSheet() {
				frame.activateResourceView();
				return frame.getTopSpreadSheet();
			}
		};
	}

	/** Runs {@code close} and focuses the table once the task's row is selected. */
	static boolean revealTask(Window window, Project project, Task task, Runnable close) {
		if (!canLeave(window, project)) return false;
		Node node = find(project.getTaskModel(), task);
		return node != null && select(window, window::showTaskSheet, node, close);
	}

	/** Runs {@code close} and focuses the sheet once the resource's row is selected. */
	static boolean revealResource(Window window, Project project, Resource resource, Runnable close) {
		if (!canLeave(window, project)) return false;
		Node node = find(project.getResourceModel(), resource);
		return node != null && select(window, window::showResourceSheet, node, close);
	}

	private static boolean canLeave(Window window, Project project) {
		if (window == null || window.project() != project) return false;
		SpreadSheet current = window.currentSheet();
		return current == null || !current.isEditing();
	}

	private static Node find(NodeModel model, Object item) {
		Node node = model.search(item);
		return node == null || node.getImpl() != item ? null : node;
	}

	/** The row can be looked up only in the shown sheet, so a hidden one brings the old views back. */
	private static boolean select(Window window, Supplier<SpreadSheet> show, Node node, Runnable close) {
		Runnable restore = window.rememberView();
		SpreadSheet sheet = show.get();
		if (sheet == null || sheet.isEditing() || sheet.taskNodeToViewRow(node) < 0) {
			restore.run();
			return false;
		}
		sheet.restoreTaskRowSelection(List.of(node));
		close.run();
		SwingUtilities.invokeLater(sheet::requestFocusInWindow);
		return true;
	}
}
