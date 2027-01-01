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
import com.microproject.ui.dialog.TimelineTaskStyle;
import com.microproject.ui.view.TimelineVisibilityCommand;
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
	 * The writable tasks the Font group formats: the selected tasks of the Timeline chooser while the
	 * Timeline view is active, otherwise the selected rows of the active table.
	 */
	List<Task> selectedFormattableTasks() {
		if (project() == null || project().isReadOnly())
			return List.of();
		if (MenuActionConstants.ACTION_TIMELINE.equals(frame.getRibbonContextViewId())) {
			TimelineDialogBox timeline = frame.getEmbeddedTimelineDialog();
			if (timeline == null)
				return List.of();
			List<Task> tasks = timeline.getSelectedTasks();
			var live = TimelineVisibilityCommand.editableTargets(project(),tasks);
			return live.size() == tasks.size() ? tasks : List.of();
		}
		List<Task> tasks = new ArrayList<>();
		for (Node node : selectedFormattableSpreadsheetNodes())
			tasks.add((Task) node.getImpl());
		return tasks;
	}

	private TimelineDialogBox activeTimelineStyleOwner() {
		return MenuActionConstants.ACTION_TIMELINE.equals(frame.getRibbonContextViewId())
			? frame.getEmbeddedTimelineDialog() : null;
	}

	private TaskFormatPainterService.TaskTextFormat currentFormat(Task task) {
		var timeline=activeTimelineStyleOwner();
		return timeline == null ? TaskFormatPainterService.capture(task) : fromTimelineStyle(timeline.getSettings().taskStyle(task));
	}

	private static TaskFormatPainterService.TaskTextFormat fromTimelineStyle(TimelineTaskStyle style) {
		return new TaskFormatPainterService.TaskTextFormat(style.family(), style.size(), style.color(), style.bold(),
			style.italic(), style.strikethrough(), style.underline(), style.background());
	}

	private List<Task> selectedStyleTargets() {
		List<Task> tasks = selectedFormattableTasks();
		return activeTimelineStyleOwner() == null || tasks.stream().allMatch(Task::isDisplayOnTimeline) ? tasks : List.of();
	}

	boolean canFormatSelectedTaskText() {
		return !selectedStyleTargets().isEmpty();
	}

	/** True when every selected task is bold (the pressed state of the Bold button). */
	boolean isSelectedTaskTextBold() {
		List<Task> nodes = selectedStyleTargets();
		return !nodes.isEmpty() && nodes.stream().allMatch(task -> currentFormat(task).bold());
	}

	/** True when every selected task is italic (the pressed state of the Italic button). */
	boolean isSelectedTaskTextItalic() {
		List<Task> nodes = selectedStyleTargets();
		return !nodes.isEmpty() && nodes.stream().allMatch(task -> currentFormat(task).italic());
	}

	/** Bold on the selected tasks unless all of them already are, then off. One undoable edit. */
	void toggleSelectedTaskBold() {
		boolean value = !isSelectedTaskTextBold();
		applyToSelectedTaskText(format -> format.withBold(value), "task-font-bold");
	}

	/** Italic on the selected tasks unless all of them already are, then off. One undoable edit. */
	void toggleSelectedTaskItalic() {
		boolean value = !isSelectedTaskTextItalic();
		applyToSelectedTaskText(format -> format.withItalic(value), "task-font-italic");
	}

	/** Asks for a color and applies it as the text color of the selected tasks. One undoable edit. */
	void chooseSelectedTaskFontColor() {
		List<Task> nodes = selectedStyleTargets();
		if (nodes.isEmpty())
			return;
		var originalTimeline = activeTimelineStyleOwner();
		Integer current = currentFormat(nodes.getFirst()).color();
		java.awt.Color chosen = com.microproject.ui.util.ColorPalette.chooseColor(frame,
			Messages.getString("TaskInformationDialog.FontColor"), current == null ? java.awt.Color.BLACK : new java.awt.Color(current));
		if (chosen != null && (originalTimeline == null || sameTimelineSelection(originalTimeline,nodes))) {
			Integer rgb = chosen.getRGB() & 0xFFFFFF;
			applySelectedTaskFontColor(rgb);
		}
	}

	void applySelectedTaskFontColor(Integer rgb) {
		applyToSelectedTaskText(format -> format.withColor(rgb), "task-font-color");
	}

	/** True when every selected task is underlined (the pressed state of the Underline button). */
	boolean isSelectedTaskTextUnderline() {
		List<Task> nodes = selectedStyleTargets();
		return !nodes.isEmpty() && nodes.stream().allMatch(task -> currentFormat(task).underline());
	}

	/** True when every selected task is on the timeline (the pressed state of Add to Timeline). */
	boolean isSelectedTaskOnTimeline() {
		List<Task> nodes = selectedFormattableTasks();
		return !nodes.isEmpty() && nodes.stream().allMatch(Task::isDisplayOnTimeline);
	}

	/** Underline on the selected tasks unless all of them already are, then off. One undoable edit. */
	void toggleSelectedTaskUnderline() {
		boolean value = !isSelectedTaskTextUnderline();
		applyToSelectedTaskText(format -> format.withUnderline(value), "task-font-underline");
	}

	/** Asks for a color and applies it as the cell background fill of the selected tasks. One undoable edit. */
	void chooseSelectedTaskBackground() {
		List<Task> nodes = selectedStyleTargets();
		if (nodes.isEmpty())
			return;
		var originalTimeline = activeTimelineStyleOwner();
		Integer current = currentFormat(nodes.getFirst()).background();
		java.awt.Color chosen = com.microproject.ui.util.ColorPalette.chooseColor(frame,
			Messages.getString("TaskFill.title"), current == null ? java.awt.Color.WHITE : new java.awt.Color(current));
		if (chosen != null && (originalTimeline == null || sameTimelineSelection(originalTimeline,nodes))) {
			Integer rgb = chosen.getRGB() & 0xFFFFFF;
			applySelectedTaskBackground(rgb);
		}
	}

	void applySelectedTaskBackground(Integer rgb) {
		applyToSelectedTaskText(format -> format.withBackground(rgb), "task-font-fill");
	}

	/** Font family of the lead selected task, or null without a formattable selection. */
	String selectedTaskFontFamily() {
		List<Task> nodes = selectedStyleTargets();
		return nodes.isEmpty() ? null : currentFormat(nodes.getFirst()).family();
	}

	/** Font size of the lead selected task, or 0 without a formattable selection. */
	int selectedTaskFontSize() {
		List<Task> nodes = selectedStyleTargets();
		return nodes.isEmpty() ? 0 : currentFormat(nodes.getFirst()).size();
	}

	void setSelectedTaskFontFamily(String family) {
		applyToSelectedTaskText(format -> format.withFamily(family), "task-font-family");
	}

	void setSelectedTaskFontSize(int size) {
		applyToSelectedTaskText(format -> format.withSize(size), "task-font-size");
	}

	private boolean sameTimelineSelection(TimelineDialogBox timeline, List<Task> before) {
		if (frame.getGraphicManager().getCurrentFrame() != frame || activeTimelineStyleOwner() != timeline) return false;
		var now = selectedStyleTargets();
		if (before.size() != now.size()) return false;
		var identities = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Task, Boolean>());
		identities.addAll(before);
		return now.stream().allMatch(identities::remove);
	}

	private void applyToSelectedTaskText(java.util.function.UnaryOperator<TaskFormatPainterService.TaskTextFormat> change,
			String reason) {
		var timeline = activeTimelineStyleOwner();
		var captured = timeline == null ? List.<Task>of() : selectedStyleTargets();
		frame.finishAnyOperations();
		if (timeline != activeTimelineStyleOwner()) return;
		List<Task> nodes = selectedStyleTargets();
		if (nodes.isEmpty()) return;
		if (timeline != null) {
			if (!sameTimelineSelection(timeline,captured)) return;
			boolean chooseFill = "task-font-fill".equals(reason);
			timeline.changeSelectedTaskStyle(nodes, format -> {
				var changed = change.apply(fromTimelineStyle(format));
				return new TimelineTaskStyle(changed.family(),changed.size(),changed.color(),changed.bold(),changed.italic(),
					changed.strikethrough(),changed.underline(),changed.background(),format.fillOverride()
						|| chooseFill && (changed.background() != null || format.background() != null));
			});
			return;
		}
		if (!CollaborationHelper.tryLockNodes(project(), nodes, frame, reason)) return;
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
