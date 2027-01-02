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
package com.microproject.ui.frame;

import java.util.ArrayList;
import java.util.List;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.ui.dialog.TimelineDialogBox;
import com.microproject.ui.dialog.TimelineItemFormat;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;

/**
 * Task &gt; Font group and Format Painter for one document frame. Moved out of
 * {@link DocumentFrame} unchanged; the frame still exposes the same
 * package-private entry points and delegates here (#1870).
 */
final class TaskTextFormatController {
	private final DocumentFrame frame;
	private TaskFormatPainterService.TaskTextFormat formatPainterStyle;
	private Task formatPainterSource;
	private boolean formatPainterContinuous;

	TaskTextFormatController(DocumentFrame frame) {
		this.frame = frame;
	}

	private Project project() {
		return frame.getProject();
	}

	boolean canStartFormatPainter() {
		if (formatPainterStyle != null)
			return true;
		if (project() == null || project().isReadOnly() || frame.getActiveSpreadSheet() == null)
			return false;
		ActiveTaskSelectionResolver.Selection selection = frame.resolveTaskSelection(true, false);
		return selection.isEligible(1) && selection.nodes().size() == 1;
	}

	void startOrPromoteFormatPainter() {
		if (formatPainterStyle != null) {
			if (!formatPainterContinuous) {
				formatPainterContinuous = true;
				frame.getMenuManager().setActionSelected("RibbonFormatPainter", true);
			} else {
				cancelFormatPainter();
			}
			return;
		}
		frame.finishAnyOperations();
		if (project() == null || project().isReadOnly())
			return;
		ActiveTaskSelectionResolver.Selection selection = frame.resolveTaskSelection(true, false);
		if (!selection.isEligible(1) || selection.nodes().size() != 1
				|| !(selection.nodes().getFirst().getImpl() instanceof Task source)
				|| source.getProject() != project() || source.isReadOnly())
			return;
		formatPainterSource = source;
		formatPainterStyle = TaskFormatPainterService.capture(source);
		formatPainterContinuous = false;
		frame.getMenuManager().setActionSelected("RibbonFormatPainter", true);
		GraphicManager.traceUi("format-painter armed sourceTask=" + source.getUniqueId());
	}

	/** The writable tasks of the active table selection that the Task &gt; Font group formats. */
	private List<Node> selectedFormattableSpreadsheetNodes() {
		if (project() == null || project().isReadOnly() || frame.getActiveSpreadSheet() == null)
			return List.of();
		ActiveTaskSelectionResolver.Selection selection = frame.resolveTaskSelection(true, false);
		if (!selection.isEligible(1))
			return List.of();
		List<Node> nodes = new ArrayList<>(selection.nodes().size());
		for (Node node : selection.nodes()) {
			if (!(node.getImpl() instanceof Task task) || task.getProject() != project() || task.isReadOnly())
				return List.of();
			nodes.add(node);
		}
		return nodes;
	}

	/**
	 * The writable selected tasks: those of the Timeline chooser while the Timeline view is active,
	 * otherwise the selected rows of the active table.
	 */
	List<Task> selectedFormattableTasks() {
		if (project() == null || project().isReadOnly())
			return List.of();
		if (timelineIsActive()) {
			TimelineDialogBox timeline = frame.getEmbeddedTimelineDialog();
			if (timeline == null)
				return List.of();
			List<Task> tasks = timeline.getSelectedTasks();
			for (Task task : tasks)
				if (task.getProject() != project() || task.isReadOnly())
					return List.of();
			return tasks;
		}
		List<Task> tasks = new ArrayList<>();
		for (Node node : selectedFormattableSpreadsheetNodes())
			tasks.add((Task) node.getImpl());
		return tasks;
	}

	private boolean timelineIsActive() {
		return MenuActionConstants.ACTION_TIMELINE.equals(frame.getRibbonContextViewId());
	}

	/** The Timeline whose items the Font group formats, or null while it formats the tasks of a table. */
	private TimelineDialogBox formattedTimeline() {
		return timelineIsActive() ? frame.getEmbeddedTimelineDialog() : null;
	}

	/** What the Font group formats: the selected tasks, on the Timeline only those shown as an item. */
	private List<Task> fontTargets() {
		List<Task> tasks = selectedFormattableTasks();
		return timelineIsActive() ? tasks.stream().filter(Task::isDisplayOnTimeline).toList() : tasks;
	}

	/** The format the Font group shows for a target. */
	private TaskFormatPainterService.TaskTextFormat shownFormat(Task task) {
		TimelineDialogBox timeline = formattedTimeline();
		if (timeline == null)
			return TaskFormatPainterService.capture(task);
		TimelineItemFormat.Look look = timeline.itemLook(task);
		return new TaskFormatPainterService.TaskTextFormat(look.family(), look.size(), look.color(), look.bold(),
			look.italic(), false, look.underline(), look.background());
	}

	private boolean allShown(java.util.function.Predicate<TaskFormatPainterService.TaskTextFormat> condition) {
		List<Task> nodes = fontTargets();
		return !nodes.isEmpty() && nodes.stream().map(this::shownFormat).allMatch(condition);
	}

	boolean canFormatSelectedTaskText() {
		return !fontTargets().isEmpty();
	}

	/** True when every selected task is bold (the pressed state of the Bold button). */
	boolean isSelectedTaskTextBold() {
		return allShown(TaskFormatPainterService.TaskTextFormat::bold);
	}

	/** True when every selected task is italic (the pressed state of the Italic button). */
	boolean isSelectedTaskTextItalic() {
		return allShown(TaskFormatPainterService.TaskTextFormat::italic);
	}

	/** Bold on the selected tasks unless all of them already are, then off. One undoable edit. */
	void toggleSelectedTaskBold() {
		boolean value = !isSelectedTaskTextBold();
		applyToSelectedTaskText(format -> format.withBold(value), item -> item.withBold(value), "task-font-bold");
	}

	/** Italic on the selected tasks unless all of them already are, then off. One undoable edit. */
	void toggleSelectedTaskItalic() {
		boolean value = !isSelectedTaskTextItalic();
		applyToSelectedTaskText(format -> format.withItalic(value), item -> item.withItalic(value), "task-font-italic");
	}

	/** Asks for a color and applies it as the text color of the selected tasks. One undoable edit. */
	void chooseSelectedTaskFontColor() {
		TimelineDialogBox timeline = formattedTimeline();
		List<Task> nodes = fontTargets();
		if (nodes.isEmpty())
			return;
		Integer current = shownFormat(nodes.getFirst()).color();
		java.awt.Color chosen = com.microproject.ui.util.ColorPalette.chooseColor(frame,
			Messages.getString("TaskInformationDialog.FontColor"), current == null ? java.awt.Color.BLACK : new java.awt.Color(current));
		if (chosen != null) {
			Integer rgb = chosen.getRGB() & 0xFFFFFF;
			if (timeline == null)
				applySelectedTaskFontColor(rgb);
			else // the items the color was chosen for, whatever has the focus after the dialog
				timeline.formatItems(nodes, item -> item.withColor(rgb));
		}
	}

	void applySelectedTaskFontColor(Integer rgb) {
		applyToSelectedTaskText(format -> format.withColor(rgb), item -> item.withColor(rgb), "task-font-color");
	}

	/** True when every selected task is underlined (the pressed state of the Underline button). */
	boolean isSelectedTaskTextUnderline() {
		return allShown(TaskFormatPainterService.TaskTextFormat::underline);
	}

	/** True when every selected task is on the timeline (the pressed state of Add to Timeline). */
	boolean isSelectedTaskOnTimeline() {
		List<Task> nodes = selectedFormattableTasks();
		return !nodes.isEmpty() && nodes.stream().allMatch(Task::isDisplayOnTimeline);
	}

	/** Underline on the selected tasks unless all of them already are, then off. One undoable edit. */
	void toggleSelectedTaskUnderline() {
		boolean value = !isSelectedTaskTextUnderline();
		applyToSelectedTaskText(format -> format.withUnderline(value), item -> item.withUnderline(value), "task-font-underline");
	}

	/** Asks for a color and applies it as the cell background fill of the selected tasks. One undoable edit. */
	void chooseSelectedTaskBackground() {
		TimelineDialogBox timeline = formattedTimeline();
		List<Task> nodes = fontTargets();
		if (nodes.isEmpty())
			return;
		Integer current = shownFormat(nodes.getFirst()).background();
		java.awt.Color chosen = com.microproject.ui.util.ColorPalette.chooseColor(frame,
			Messages.getString("TaskFill.title"), current == null ? java.awt.Color.WHITE : new java.awt.Color(current));
		if (chosen != null) {
			Integer rgb = chosen.getRGB() & 0xFFFFFF;
			if (timeline == null)
				applySelectedTaskBackground(rgb);
			else // the items the color was chosen for, whatever has the focus after the dialog
				timeline.formatItems(nodes, item -> item.withBackground(rgb));
		}
	}

	void applySelectedTaskBackground(Integer rgb) {
		applyToSelectedTaskText(format -> format.withBackground(rgb), item -> item.withBackground(rgb), "task-font-fill");
	}

	/** Font family of the lead selected task, or null without a formattable selection. */
	String selectedTaskFontFamily() {
		List<Task> nodes = fontTargets();
		return nodes.isEmpty() ? null : shownFormat(nodes.getFirst()).family();
	}

	/** Font size of the lead selected task, or 0 without a formattable selection. */
	int selectedTaskFontSize() {
		List<Task> nodes = fontTargets();
		return nodes.isEmpty() ? 0 : shownFormat(nodes.getFirst()).size();
	}

	void setSelectedTaskFontFamily(String family) {
		applyToSelectedTaskText(format -> format.withFamily(family), item -> item.withFamily(family), "task-font-family");
	}

	void setSelectedTaskFontSize(int size) {
		applyToSelectedTaskText(format -> format.withSize(size), item -> item.withSize(size), "task-font-size");
	}

	/** Changes the format of the selected tasks or, on the Timeline, of their items and not of the tasks. */
	private void applyToSelectedTaskText(java.util.function.UnaryOperator<TaskFormatPainterService.TaskTextFormat> change,
			java.util.function.UnaryOperator<TimelineItemFormat> itemChange, String reason) {
		TimelineDialogBox timeline = formattedTimeline();
		if (timeline != null) {
			List<Task> items = fontTargets();
			frame.finishAnyOperations();
			timeline.formatItems(items, itemChange);
			return;
		}
		frame.finishAnyOperations();
		List<Task> nodes = selectedFormattableTasks();
		if (nodes.isEmpty() || !CollaborationHelper.tryLockNodes(project(), nodes, frame, reason))
			return;
		TaskFormatPainterService.applyChange(project(), nodes, change, frame.getUndoController());
	}

	void cancelFormatPainter() {
		if (formatPainterStyle == null)
			return;
		formatPainterStyle = null;
		formatPainterSource = null;
		formatPainterContinuous = false;
		frame.getMenuManager().setActionSelected("RibbonFormatPainter", false);
		GraphicManager.traceUi("format-painter cancelled");
	}

	void applyFormatPainterToSelection(SelectionNodeEvent event) {
		if (formatPainterStyle == null || event == null || event.getNodes() == null || event.getNodes().isEmpty())
			return;
		ActiveTaskSelectionResolver.Selection selection = ActiveTaskSelectionResolver.resolve(
			new ArrayList<>(event.getNodes()), false, false, false);
		if (!selection.isEligible(1)) {
			if (!formatPainterContinuous)
				cancelFormatPainter();
			return;
		}
		List<Task> targets = new ArrayList<>(selection.nodes().size());
		List<Node> targetNodes = new ArrayList<>(selection.nodes().size());
		boolean selectedOtherTask = false;
		for (Node node : selection.nodes()) {
			if (!(node.getImpl() instanceof Task task) || task.getProject() != project() || task.isReadOnly()) {
				if (!formatPainterContinuous)
					cancelFormatPainter();
				return;
			}
			if (task == formatPainterSource)
				continue;
			selectedOtherTask = true;
			if (TaskFormatPainterService.capture(task).equals(formatPainterStyle))
				continue;
			targets.add(task);
			targetNodes.add(node);
		}
		if (targets.isEmpty()) {
			if (selectedOtherTask && !formatPainterContinuous)
				cancelFormatPainter();
			return;
		}
		if (project() == null || project().isReadOnly()
				|| !CollaborationHelper.tryLockNodes(project(), targetNodes, frame,
					"format-painter")) {
			if (!formatPainterContinuous)
				cancelFormatPainter();
			return;
		}
		List<Long> changed = TaskFormatPainterService.apply(project(), targets, formatPainterStyle,
			frame.getUndoController());
		GraphicManager.traceUi("format-painter applied targets=" + changed.size()
			+ " continuous=" + formatPainterContinuous);
		if (!formatPainterContinuous)
			cancelFormatPainter();
	}
}
