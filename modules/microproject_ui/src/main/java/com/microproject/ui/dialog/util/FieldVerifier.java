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
package com.microproject.ui.dialog.util;

import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;

import javax.swing.InputVerifier;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.undo.EditSupport;

import com.microproject.ui.dialog.FieldDialog;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldConverter;
import com.microproject.field.FieldParseException;
import com.microproject.field.ObjectRef;
import com.microproject.field.Select;
import com.microproject.field.CanBeDirty;
import com.microproject.persistence.data.DataObject;
import com.microproject.options.EditOption;
import com.microproject.undo.FieldEdit;
import com.microproject.undo.TaskConstraintEdit;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.util.Alert;
import com.microproject.ui.util.DateFieldSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport;
import com.microproject.util.FullWidthInput;

/**
 *
 */
@SuppressWarnings("deprecation")
public class FieldVerifier extends InputVerifier {
	protected FieldContext context = null;
	private final FieldContext configuredContext;
	protected Field field;
	protected ObjectRef objectRef = null;
	protected Object source;
	protected Object value;
	protected Exception exception = null;
	protected boolean updating = false;
	/** The user typed in the control since its value was last read or set, even if it shows the same text again. */
	private boolean typed;
	boolean testing = false;
	/**
	 * @param value the value that should be compared against the current field state
	 * 
	 */
	public FieldVerifier(Field field, ObjectRef objectRef, Object value/*,EditSupport undoableEditSupport*/) {
		this(field, objectRef, value, null);
	}

	public FieldVerifier(Field field, ObjectRef objectRef, Object value, FieldContext configuredContext) {
		super();
		this.field = field;
		this.objectRef = objectRef;
		this.configuredContext = configuredContext;
		setValue(value);
		this.source = this;
	}
	
	/**
	 * Get the top level component.  For dates and spinners, the verification is triggered on a grandchild.  We need the grandparent
	 * @param component
	 * @return
	 */
	static JComponent valueHoldingComponent(JComponent component) {
		Object p = component.getParent();
		// for spinners and dates, need to go up to grandparent to get the control which holds the value
		if (p instanceof LookupField lookupField)
			p = lookupField.getDisplay();
		else if (p instanceof Component parent)
			p = parent.getParent();
		if (p instanceof JComponent valueComponent && (p instanceof JSpinner || p instanceof ExtDateField))
			component = valueComponent;
		return component;
	}


	
	/** Whether the control shows something else than the value it was filled with. Changes nothing. */
	public boolean hasUnappliedText(JComponent component) {
		if (updating || !component.isEnabled()) return false;
		if (ImeTextInputSupport.isCompositionActive(component)) return true;
		if (component instanceof javax.swing.text.JTextComponent text && text.getText().isBlank() && isZero(value)) return false;
		if (component instanceof JFormattedTextField text) // the editor of a date or a number
			return typed || !text.getText().equals(shownFor(text));
		Object shown = ComponentFactory.getValueFromComponent(valueHoldingComponent(component), field);
		return !java.util.Objects.toString(shown, "").equals(java.util.Objects.toString(value, ""));
	}

	private String shownFor(JFormattedTextField text) {
		if (value == null || com.microproject.util.DateTime.getZeroDate().equals(value)) return "";
		try {
			return text.getFormatter() == null ? value.toString() : text.getFormatter().valueToString(value);
		} catch (ParseException notShown) {
			return "";
		}
	}

	/** Some numbers leave the control empty instead of showing zero. */
	private static boolean isZero(Object value) {
		return value instanceof Number number && number.doubleValue() == 0D;
	}

	public boolean verify(JComponent component) {
		// Text an input method has not confirmed is not an entry yet: keep the focus and leave the model alone.
		if (ImeTextInputSupport.isCompositionActive(component))
			return false;
		com.microproject.undo.UndoController.enterDialogEditScope(ComponentFactory.getParentFieldDialog(component)); // only edits made here belong to a dialog session
		try {
			boolean accepted = verifyInScope(component);
			if (accepted && !updating) typed = false;
			return accepted;
		} finally {
			com.microproject.undo.UndoController.exitDialogEditScope();
		}
	}

	/** A task, project or resource takes the very calendar picked in the list; its name can also mean another one (#4114). */
	private boolean choosesCalendarObject(Object chosen) {
		return chosen instanceof com.microproject.model.calendar.WorkingCalendar && ("Field.taskCalendar".equals(field.getId())
			|| objectRef.getObject() instanceof com.microproject.model.task.Project || choosesResourceCalendar());
	}

	private boolean choosesResourceCalendar() {
		return "Field.baseCalendar".equals(field.getId()) && objectRef.getObject() instanceof ResourceImpl;
	}

	private boolean verifyInScope(JComponent component) {
		if (updating) {
			return true;
		}

		FieldDialog parentFieldDialog = ComponentFactory.getParentFieldDialog(component);
		if (parentFieldDialog != null)
			parentFieldDialog.clearDirtyComponent(component);
		
		
		JComponent c = component;
		component = valueHoldingComponent(component);
		boolean unapplied = hasUnappliedText(c);
		
		component.setForeground(ThemeColor.of(FlatUiSupport::infoForeground));
		c.setForeground(ThemeColor.of(FlatUiSupport::infoForeground));
		
		context = editContext();
		Object newValue = ComponentFactory.getValueFromComponent(component, field);
		if (component instanceof JSpinner spinner && !rejectInvalidSpinnerText(spinner, c, parentFieldDialog))
			return false;
		if (field.isDate() && c instanceof JTextField textField && textField.getText().isBlank()
				&& field.getValue(objectRef, context) == null)
			return true;
		
		// The shown text can read as another value than the one it stands for, such as "33%" for a third.
		if ((component instanceof JSpinner || component instanceof ExtDateField) && !unapplied) return true;

		// A nullable plain text value is displayed as an empty string. Leaving that
		// unchanged presentation must not write the model or add a phantom FieldEdit.
		// A real clear of a previously nonempty value still reaches the setter.
		if (value == null && "".equals(newValue) && !unapplied
				&& component instanceof javax.swing.text.JTextComponent
				&& !(component instanceof JFormattedTextField)) return true;

		// avoid validating unchanged controls
		if (newValue == value || (newValue != null && newValue.equals(value))) { //unchanged
			if (component instanceof JSpinner || component instanceof ExtDateField) { // if a spinner, check for modified text
				String text = ((JTextField)c).getText();
				try {
					if (component instanceof ExtDateField) {
						if (text.trim().length() > 0) {
							newValue = DateFieldSupport.parseYearless(text, ((ExtDateField) component).getDateFormat(), null);
						} else {
							((JTextField)c).setText(""); // put in empty text
							newValue = null;
						}
					} else {
						newValue = com.microproject.field.FieldTextParser.parseWholeText(field.getFormat(), FullWidthInput.normalize(text));
					}
				} catch (ParseException e1) {
					exception = new FieldParseException(field.syntaxErrorForField());
					component.setForeground(ThemeColor.of(FlatUiSupport::errorForeground));
					c.setForeground(ThemeColor.of(FlatUiSupport::errorForeground));
					if (parentFieldDialog != null)
						parentFieldDialog.setDirtyComponent(c);

					return false;
				}
			} else {
				return true;
			}
		}
		if (!choosesCalendarObject(newValue) && newValue != null && value != null
			&& newValue.toString().equals(value.toString()))
			return true;
		// A null string value displayed as an empty field is not an edit.
		if (value == null && newValue != null && newValue.toString().isBlank()
				&& !field.hasOptions() && !field.isDate() && !field.isMoney())
			return true;
		
		if (parentFieldDialog instanceof com.microproject.ui.dialog.ResourceInformationDialog resource
				&& newValue instanceof String text) {
			try {
				if (resource.stageText(field,objectRef.getObject(),context,value,text)) { setValue(text); return true; }
			} catch (FieldParseException invalid) {
				exception=invalid;
				component.setForeground(ThemeColor.of(FlatUiSupport::errorForeground));
				resource.setDirtyComponent(c); return false;
			}
		}
		if (!com.microproject.ui.view.collaboration.CollaborationHelper.tryLockFieldTarget(objectRef, c, "edit")) {
			// #2455: another editor holds the task. Show the model value again and change nothing.
			ComponentFactory.updateValueOfComponent(c, field, objectRef);
			setValue(ComponentFactory.getValueFromComponent(component, field));
			return true;
		}
		exception = null;
		List<FieldState> priorStates = captureFieldStates();
		com.microproject.model.task.Project owner = owningProject();
		long priorRevision = owner == null ? 0L : owner.getMutationState().revision();
		try {
			if (field.hasOptions())  {
				if (newValue == null)
					newValue = Select.EMPTY;
				if (choosesResourceCalendar() && writeThroughResourceSheet((ResourceImpl) objectRef.getObject(), newValue)) {
					setValue(newValue);
					return true;
				}
				Object oldValue = field.getValue(objectRef, context);
				Task constraintTask = ("Field.constraintType".equals(field.getId())
					|| "Field.constraintDate".equals(field.getId()))
					&& objectRef.getObject() instanceof Task task ? task : null;
				int oldConstraintType = constraintTask == null ? 0 : constraintTask.getConstraintType();
				long oldConstraintDate = constraintTask == null ? 0L : constraintTask.getConstraintDate();
				if (choosesCalendarObject(newValue))
					field.setValue(objectRef, source, newValue, context);
				else field.setText(objectRef,newValue.toString(),context);
				Object updatedValue = field.getValue(objectRef, context);
				EditSupport undoableEditSupport = objectRef.getDataFactory().getUndoController().getEditSupport();
				if (undoableEditSupport != null && !java.util.Objects.equals(oldValue, updatedValue)) {
					if (constraintTask != null) {
						undoableEditSupport.postEdit(new TaskConstraintEdit(constraintTask, oldConstraintType, oldConstraintDate,
							constraintTask.getConstraintType(), constraintTask.getConstraintDate(), this));
					} else {
						undoableEditSupport.postEdit(new FieldEdit(field, objectRef, updatedValue, oldValue, this, context));
					}
				}
			} else {
				if (field.isDate()) {
					if (newValue instanceof String dateText) {
						try { // the converter's strict reading; refused text is reported by setText below
							newValue = FieldConverter.convert(dateText, Date.class, null);
						} catch (FieldParseException e) {
						}
					}
					if (newValue == null || newValue.toString().trim().equals("")) // empty text on date is a null date
						newValue = com.microproject.util.DateTime.getZeroDate();
					if (isDayPrecisionRepeat(newValue)) {
						setValue(value);
						return true;
					}
					newValue = withDefaultWorkingTime(newValue);
					if (parentFieldDialog instanceof com.microproject.ui.dialog.ProjectInformationDialog
							&& "Field.finishDate".equals(field.getId()) && newValue instanceof Date finish
							&& !(finish instanceof com.microproject.model.task.Project.FinishFieldValue))
						newValue = new com.microproject.model.task.Project.FinishFieldValue(finish.getTime(), null);
				}
				if ("Field.constraintDate".equals(field.getId()) && newValue instanceof java.util.Date date
						&& objectRef.getObject() instanceof Task task
						&& task.getEffectiveWorkCalendar().adjustInsideCalendar(date.getTime(), false) == task.getConstraintDate()) {
					setValue(newValue);
					return true;
				}
				if (newValue != value){
					Object oldValue=field.getValue(objectRef, context);
					if (newValue instanceof com.microproject.model.task.Project.FinishFieldValue
							&& oldValue instanceof Date previous
							&& objectRef.getObject() instanceof com.microproject.model.task.Project project)
						oldValue = new com.microproject.model.task.Project.FinishFieldValue(previous.getTime(), project.getCivilFinishDay());
					Task constraintDateTask = "Field.constraintDate".equals(field.getId())
						&& objectRef.getObject() instanceof Task task ? task : null;
					int oldConstraintType = constraintDateTask == null ? 0 : constraintDateTask.getConstraintType();
					long oldConstraintDate = constraintDateTask == null ? 0L : constraintDateTask.getConstraintDate();
					ScheduleUndo scheduleUndo = ScheduleUndo.begin(field, objectRef, context);
					if (field.isMoney())
						field.setText(objectRef,""+newValue,context);
					else		
						field.setValue(objectRef,source,newValue,context);
					EditSupport undoableEditSupport=objectRef.getDataFactory().getUndoController().getEditSupport();
					if (undoableEditSupport!=null){
						if (scheduleUndo != null) {
							scheduleUndo.post(this);
						} else if (constraintDateTask != null) {
							undoableEditSupport.postEdit(new TaskConstraintEdit(constraintDateTask, oldConstraintType,
								oldConstraintDate, constraintDateTask.getConstraintType(),
								constraintDateTask.getConstraintDate(), this));
						} else {
							undoableEditSupport.postEdit(new FieldEdit(field,objectRef,newValue,oldValue,this,context));
						}
					}
				}
				
			}
		} catch (FieldParseException e) {
			rollback(owner, priorRevision, priorStates, e);
			exception = e;
			component.setForeground(ThemeColor.of(FlatUiSupport::errorForeground));
			c.setForeground(ThemeColor.of(FlatUiSupport::errorForeground));
			if (parentFieldDialog != null)
				parentFieldDialog.setDirtyComponent(c);
			return false;
		} catch (RuntimeException | Error failure) {
			rollback(owner, priorRevision, priorStates, failure);
			throw failure;
		}
		if (newValue instanceof com.microproject.model.task.Project.FinishFieldValue
				&& parentFieldDialog != null) {
			ComponentFactory.updateValueOfComponent(component, field, objectRef);
			return true;
		}
		setValue(newValue); // set to new value for next time
		return true;
	}

	/** Uses the command of the resource sheet, which settles all documents of the pool and records the step itself (#4117). */
	private boolean writeThroughResourceSheet(ResourceImpl resource, Object chosen) throws FieldParseException {
		NodeModel rows = resource.getResourcePool() == null ? null : resource.getResourcePool().getResourceOutline();
		Node row = rows == null ? null : rows.search(resource);
		if (row == null) return false;
		rows.setFieldValue(field, row, source, chosen, context, NodeModel.NORMAL);
		return true;
	}

	/**
	 * Task scheduling fields edited in a dialog follow the same rules as the task sheet, so they are applied with a
	 * task-sheet context.  The context is created per edit and never shared.
	 */
	private FieldContext editContext() {
		if (configuredContext != null)
			return configuredContext;
		if (objectRef != null && objectRef.getObject() instanceof Task && ScheduleUndo.usesTaskSheetRules(field)) {
			FieldContext taskSheetContext = new FieldContext();
			taskSheetContext.setTaskSheetUpdate(true);
			return taskSheetContext;
		}
		return null;
	}

	/** Spinner text which is not a number is a field parse error; it must never be applied as null. */
	private boolean rejectInvalidSpinnerText(JSpinner spinner, JComponent c, FieldDialog parentFieldDialog) {
		String text = getSpinnerText(spinner);
		if (text == null || text.isBlank())
			return true;
		try {
			com.microproject.ui.view.spreadsheet.editor.SpinEditor.parseValue(spinner, field);
			return true;
		} catch (ParseException | RuntimeException e) {
			exception = new FieldParseException(field.syntaxErrorForField());
			spinner.setForeground(ThemeColor.of(FlatUiSupport::errorForeground));
			c.setForeground(ThemeColor.of(FlatUiSupport::errorForeground));
			if (parentFieldDialog != null)
				parentFieldDialog.setDirtyComponent(c);
			return false;
		}
	}

	private static String getSpinnerText(JSpinner spinner) {
		return spinner.getEditor() instanceof JSpinner.DefaultEditor editor ? editor.getTextField().getText() : null;
	}

	private boolean isWorkingTimeField(Object newValue) {
		return newValue instanceof java.util.Date && field.isDate() && (field.isStartValue() || field.isEndValue())
				&& (!(objectRef != null && objectRef.getObject() instanceof com.microproject.model.task.Project)
					|| backwardFinishDayProject() != null);
	}

	private com.microproject.model.task.Project backwardFinishDayProject() {
		return "Field.finishDate".equals(field.getId()) && objectRef != null
				&& objectRef.getObject() instanceof com.microproject.model.task.Project project
				&& !project.isForward() && !com.microproject.options.CalendarOption.getInstance().isShowTimeInDates()
			? project : null;
	}

	private static boolean isMidnight(java.util.Date date) {
		return date.getTime() == com.microproject.util.DateTime.dayFloor(date.getTime());
	}

	/** A day-precision control re-reporting the day of the stored date/time is not an edit. */
	private boolean isDayPrecisionRepeat(Object newValue) {
		return isWorkingTimeField(newValue) && value instanceof java.util.Date stored
				&& isMidnight((java.util.Date) newValue)
				&& com.microproject.util.DateTime.dayFloor(stored.getTime()) == ((java.util.Date) newValue).getTime();
	}

	/** A date picked with day precision takes the default start/finish time of the working day. */
	private Object withDefaultWorkingTime(Object newValue) throws FieldParseException {
		if (!isWorkingTimeField(newValue) || !isMidnight((java.util.Date) newValue))
			return newValue;
		long time = ((java.util.Date) newValue).getTime();
		if (time == com.microproject.util.DateTime.getZeroDate().getTime())
			return newValue; // a cleared date stays the zero-date sentinel
		com.microproject.model.task.Project backwardFinishProject = backwardFinishDayProject();
		if (backwardFinishProject != null) {
			// A civil finish day denotes its last working instant, not the midnight at its start.
			// Do not replace the project calendar with the application's default working hours.
			long nextDay = com.microproject.util.DateTime.midnightNextDay(time);
			var calendar = backwardFinishProject.getEffectiveWorkCalendar();
			long end = calendar.adjustInsideCalendar(nextDay, true);
			if (end <= time)
				throw new FieldParseException(field.syntaxErrorForField());
			if (end == nextDay) {
				// Midnight is the exclusive end of the civil day. For a date-only
				// entry, prefer the configured finish clock when it is valid on
				// the chosen day rather than silently displaying the next date.
				var option = backwardFinishProject.getCalendarOption();
				if (option == null)
					option = com.microproject.options.CalendarOption.getDefaultInstance();
				long configured = option.makeValidEnd(time, true);
				long adjusted = calendar.adjustInsideCalendar(configured, true);
				if (adjusted > time && adjusted < nextDay)
					end = adjusted;
				else {
					var zone = com.microproject.ui.util.DateFieldSupport.dateFormatFor(field).getTimeZone().toZoneId();
					var day = java.time.Instant.ofEpochMilli(time).atZone(zone).toLocalDate();
					return new com.microproject.model.task.Project.FinishFieldValue(end,
						new com.microproject.model.task.Project.CivilFinishDay(day, zone, end));
				}
			}
			return new java.util.Date(end);
		}
		var context = com.microproject.ui.util.DateFieldSupport.contextFor(objectRef == null ? null : objectRef.getDataFactory());
		return new java.util.Date(field.isEndValue() ? context.makeValidEnd(time, false) : context.makeValidStart(time, false));
	}

	/** Undo bookkeeping for task-sheet schedule edits; Duration posts its own edit, so nothing is added for it. */
	private static final class ScheduleUndo {
		private final com.microproject.model.task.Project project;
		private final com.microproject.model.task.ProjectTaskSnapshot before;
		private final java.util.Map<Task, Integer> calculationStates;

		private com.microproject.undo.ScheduleEdit.TaskEntry taskEntry;

		private ScheduleUndo(com.microproject.model.task.Project project, com.microproject.model.task.ProjectTaskSnapshot before,
				java.util.Map<Task, Integer> calculationStates) {
			this.project = project;
			this.before = before;
			this.calculationStates = calculationStates;
		}

		static boolean usesTaskSheetRules(Field field) {
			String id = field.getId();
			return com.microproject.model.task.TaskSheetScheduleWorkflow.isScheduleField(id)
					|| com.microproject.model.task.TaskSheetScheduleWorkflow.PERCENT_COMPLETE_FIELD_ID.equals(id);
		}

		/** An entry that rewrites more than its own value, in one task or each of the selected ones (#3357). */
		private static ScheduleUndo beginTaskEntry(ObjectRef objectRef) {
			Collection<?> targets = objectRef.getCollection() != null ? objectRef.getCollection()
					: java.util.Collections.singletonList(objectRef.getObject());
			List<NormalTask> tasks = new ArrayList<>();
			for (Object target : targets) {
				Object value = target instanceof com.microproject.node.Node node ? node.getImpl() : target;
				if (!(value instanceof NormalTask task) || task.getProject() == null
						|| (!tasks.isEmpty() && tasks.get(0).getProject() != task.getProject()))
					return null;
				tasks.add(task);
			}
			if (tasks.isEmpty())
				return null;
			com.microproject.model.task.Project project = tasks.get(0).getProject();
			ScheduleUndo undo = new ScheduleUndo(project, null, null);
			undo.taskEntry = com.microproject.undo.ScheduleEdit.beginTaskEntry(project, tasks);
			return undo;
		}

		static ScheduleUndo begin(Field field, ObjectRef objectRef, FieldContext context) {
			if (com.microproject.undo.ScheduleEdit.needsTaskSnapshot(field.getId()))
				return beginTaskEntry(objectRef);
			if (!FieldContext.isTaskSheetUpdate(context) || objectRef.getCollection() != null
					|| !(objectRef.getObject() instanceof NormalTask task) || task.getProject() == null)
				return null;
			com.microproject.model.task.Project project = task.getProject();
			if (com.microproject.model.task.TaskSheetScheduleWorkflow.DURATION_FIELD_ID.equals(field.getId()))
				return new ScheduleUndo(project, null, null); // the Duration workflow posts its own edit
			return new ScheduleUndo(project, com.microproject.model.task.ProjectTaskSnapshot.capture(project),
					states(project));
		}

		private static java.util.Map<Task, Integer> states(com.microproject.model.task.Project project) {
			java.util.Map<Task, Integer> states = new java.util.IdentityHashMap<>();
			for (Task task : project.getTaskList())
				states.put(task, task.getCalculationStateCount());
			return states;
		}

		void post(Object source) {
			if (taskEntry != null) {
				taskEntry.post(project, source);
				return;
			}
			if (before == null)
				return;
			com.microproject.undo.ScheduleEdit.postProjectSnapshotEdit(project, before, calculationStates,
					states(project), source);
		}
	}

	private List<FieldState> captureFieldStates() {
		List<ObjectRef> targets = new ArrayList<>();
		if (objectRef.getNode() != null || objectRef.getObject() != null)
			targets.add(objectRef);
		if (("Field.constraintDate".equals(field.getId()) || "Field.constraintType".equals(field.getId()))
				&& objectRef.getObject() instanceof NormalTask task && task.getProject() != null) {
			for (Object projectTask : task.getProject().getTaskList()) {
				if (projectTask != task)
					targets.add(new SingleObjectRef(projectTask, objectRef));
			}
		}
		Collection<?> collection = objectRef.getCollection();
		if (collection != null) {
			for (Object object : collection)
				targets.add(new SingleObjectRef(object, objectRef));
		}
		List<FieldState> states = new ArrayList<>(targets.size());
		for (ObjectRef target : targets) {
			Object entity = target.getNode() == null ? target.getObject() : target.getNode().getImpl();
			Boolean dirty = entity instanceof DataObject dataObject ? dataObject.isDirty()
					: entity instanceof CanBeDirty canBeDirty ? canBeDirty.isDirty() : null;
			TaskScheduleState schedule = entity instanceof NormalTask normalTask
					? new TaskScheduleState(normalTask.getConstraintType(), normalTask.getConstraintDate(),
							normalTask.getStart(), normalTask.getEnd(), normalTask.getActualStart()) : null;
			states.add(new FieldState(target, field.getValue(target, context), entity, dirty, schedule));
		}
		return states;
	}

	private com.microproject.model.task.Project owningProject() {
		Object object = objectRef == null ? null : objectRef.getObject();
		return object instanceof com.microproject.model.task.Project project ? project
			: object instanceof Task task ? task.getProject() : null;
	}

	/**
	 * Restores the values from before the edit. When the edit was already announced, views hold its
	 * revision, so the restored values are published as the next one (#409).
	 */
	private void rollback(com.microproject.model.task.Project project, long priorRevision,
			List<FieldState> states, Throwable originalFailure) {
		if (project == null || project.getMutationState().revision() == priorRevision) {
			rollback(states, originalFailure);
			return;
		}
		try {
			project.runModelMutation(markApplied -> {
				rollback(states, originalFailure);
				return true;
			});
		} catch (RuntimeException | Error publicationFailure) {
			if (publicationFailure != originalFailure) originalFailure.addSuppressed(publicationFailure);
		}
	}

	private void rollback(List<FieldState> states, Throwable originalFailure) {
		FieldContext rollbackContext = new FieldContext();
		rollbackContext.setNoUpdate(true);
		rollbackContext.setNoDirty(true);
		for (FieldState state : states) {
			try {
				Object currentValue = field.getValue(state.objectRef(), rollbackContext);
				if (!java.util.Objects.equals(currentValue, state.value()))
					field.setValue(state.objectRef(), source, state.value(), rollbackContext);
			} catch (FieldParseException | RuntimeException | Error rollbackFailure) {
				originalFailure.addSuppressed(rollbackFailure);
			} finally {
				if (state.entity() instanceof NormalTask normalTask && state.schedule() != null) {
					TaskScheduleState schedule = state.schedule();
					normalTask.restoreMpoScheduleSnapshot(schedule.constraintType(), schedule.constraintDate(),
							schedule.start(), schedule.finish(), schedule.actualStart());
				}
				if (state.dirty() != null) {
					if (state.entity() instanceof DataObject dataObject)
						dataObject.setDirty(state.dirty());
					else if (state.entity() instanceof CanBeDirty canBeDirty)
						canBeDirty.setDirty(state.dirty());
				}
			}
		}
	}

	private record FieldState(ObjectRef objectRef, Object value, Object entity, Boolean dirty,
			TaskScheduleState schedule) {}

	private record TaskScheduleState(int constraintType, long constraintDate, long start, long finish, long actualStart) {}

	private static final class SingleObjectRef implements ObjectRef {
		private final Object object;
		private final ObjectRef parent;
		private SingleObjectRef(Object object, ObjectRef parent) { this.object = object; this.parent = parent; }
		@Override public com.microproject.node.Node getNode() { return null; }
		@Override public com.microproject.node.model.WalkersNodeModel getNodeModel() { return null; }
		@Override public Object getObject() { return object; }
		@Override public Collection<?> getCollection() { return null; }
		@Override public com.microproject.node.model.NodeModelDataFactory getDataFactory() { return parent.getDataFactory(); }
	}

	
	public boolean shouldYieldFocus(JComponent arg0) {
		// Nothing is wrong with a half-composed entry, so keep the focus without reporting an error.
		if (ImeTextInputSupport.isCompositionActive(arg0))
			return false;
		if (testing) // sempaphore to protect infinite focus loop when popping up error dialog.  Does not need to be synchronized since the verifier is not shared
			return true;
		testing = true;
		boolean result = super.shouldYieldFocus(arg0);
		if (result == false)
			Alert.error(exception.getMessage(),arg0);
		testing = false;
		return result;
	}
	/**
	 * @param value The value to set.
	 */
	void setValue(Object value) {
		this.value = value;
		typed = false;
	}

	/** A formatted editor explicitly restored its committed value (Escape). */
	void discardTypedText() {
		typed = false;
	}

	/** Records a change of the text by the user; entering or leaving a number rewrites it as well, for a focus event. */
	void textChanged(java.awt.AWTEvent cause) {
		if (updating) return;
		if (cause instanceof java.awt.event.InputMethodEvent input) {
			// Swing rewrites preedit text on every input-method event, including cancellation.
			// Only committed characters are a user edit (important for rounded numeric editors).
			if (input.getCommittedCharacterCount() > 0) typed = true;
		} else if (cause instanceof java.awt.event.InputEvent) typed = true;
	}

	/** A generic listener class that will validate on an event */
	public static class VerifierListener implements ActionListener {
	    public void actionPerformed(ActionEvent e){
	    	JComponent c = (JComponent)e.getSource();
	    	InputVerifier v = c.getInputVerifier();
	    	if (v != null) // on init, it is null
	    		v.verify(c);
	    }
	}
	public final void setUpdating(boolean doNotVerify) {
		this.updating = doNotVerify;
	}
	final Object getValue() {
		return value;
	}

	/**
	 * @return
	 */
	final boolean isUpdating() {
		return updating;
	}
	public final Exception getException() {
		return exception;
	}
}

