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

import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.FormLayout;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.TimeUnit;
import com.microproject.ui.dialog.util.CalendarLabels;
import com.microproject.ui.dialog.util.ComponentFactory;
import com.microproject.ui.dialog.util.ExtDateField;
import com.microproject.model.calendar.DocumentCalendars;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.task.RecurringTaskSpec;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectContext;
import com.microproject.i18n.Messages;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.util.Alert;
import com.microproject.util.DateTime;

public final class RecurringTaskDialog extends AbstractDialog {
	private static final long serialVersionUID = 1L;

	private final JTextField nameField = new JTextField();
	private final ExtDateField startDateField = ComponentFactory.createDateField();
	private final JTextField durationField = new JTextField();
	private final JComboBox<PatternOption> patternBox = new JComboBox<PatternOption>();
	private final JTextField intervalField = new JTextField("1");
	private final JComboBox<CalendarChoice> calendarBox = new JComboBox<CalendarChoice>();
	private final JCheckBox[] weekdayBoxes = new JCheckBox[7];
	private final JRadioButton endByDateButton = new JRadioButton(Messages.getString("RecurringTaskDialog.EndByDate"));
	private final JRadioButton endAfterOccurrencesButton = new JRadioButton(Messages.getString("RecurringTaskDialog.EndAfterOccurrences"));
	private final ExtDateField endDateField = ComponentFactory.createDateField();
	private final JSpinner occurrenceSpinner = new JSpinner(new SpinnerNumberModel(5, 1, 999, 1));
	private final JLabel monthlyHint = new JLabel(Messages.getString("RecurringTaskDialog.MonthlyHint"));
	private RecurringTaskSpec spec;
	private final DurationDefaults durationDefaults;
	private final ProjectContext context;
	private final Project project;

	public static RecurringTaskDialog getInstance(Frame owner, Project project) {
		return new RecurringTaskDialog(owner, project);
	}

	public static RecurringTaskDialog getInstance(Frame owner) {
		return new RecurringTaskDialog(owner, null);
	}

	private RecurringTaskDialog(Frame owner, Project project) {
		super(owner, Messages.getString("RecurringTaskDialog.Title"), true);
		this.project = project;
		durationDefaults = project == null ? DurationDefaults.PRODUCT_DEFAULTS : project.getDurationDefaults();
		context = project == null ? ProjectContext.detached() : project.context();
		long defaultDuration = Duration.setAsEstimated(Duration.getInstance(1.0D, TimeUnit.DAYS, durationDefaults), true);
		durationField.setText(DurationFormat.getProjectInstance().format(new Duration(defaultDuration), durationDefaults));
		startDateField.setValue(new Date(context.makeValidStart(context.today(), true)));
		endDateField.setValue(new Date(context.makeValidEnd(context.today(), true)));
		patternBox.addItem(new PatternOption(RecurringTaskSpec.PatternType.DAILY, Messages.getString("RecurringTaskDialog.PatternDaily")));
		patternBox.addItem(new PatternOption(RecurringTaskSpec.PatternType.WEEKLY, Messages.getString("RecurringTaskDialog.PatternWeekly")));
		patternBox.addItem(new PatternOption(RecurringTaskSpec.PatternType.MONTHLY, Messages.getString("RecurringTaskDialog.PatternMonthly")));
		patternBox.addActionListener(e -> updateEnabledState());
		// #2687: the project's calendar first, then the document's base calendars.
		calendarBox.addItem(new CalendarChoice(null, Messages.getString("RecurringTaskDialog.CalendarDefault")));
		List<WorkingCalendar> calendars = DocumentCalendars.choices(project);
		for (WorkingCalendar calendar : calendars)
			calendarBox.addItem(new CalendarChoice(calendar, CalendarLabels.label(calendar, calendars)));
		ButtonGroup group = new ButtonGroup();
		group.add(endByDateButton);
		group.add(endAfterOccurrencesButton);
		endAfterOccurrencesButton.setSelected(true);
		endByDateButton.addActionListener(e -> updateEnabledState());
		endAfterOccurrencesButton.addActionListener(e -> updateEnabledState());
		initializeWeekdayBoxes();
		updateEnabledState();
	}

	public RecurringTaskSpec getSpec() {
		return spec;
	}

	/**
	 * #863: the content is one bounded form, so the dialog keeps its packed size
	 * instead of showing an empty band when the user grows the window.
	 */
	@Override
	protected boolean isFixedSizeForm() {
		return true;
	}

	@Override
	public JComponent createContentPanel() {
		FormLayout layout = new FormLayout(
			"max(70dlu;pref), 3dlu, 180dlu:grow",
			FlatUiSupport.preferredFormRows(9));
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		builder.append(FlatUiSupport.fieldLabel(Messages.getString("RecurringTaskDialog.Name")), nameField);
		builder.nextLine(2);
		builder.append(FlatUiSupport.fieldLabel(Messages.getString("RecurringTaskDialog.Start")), startDateField);
		builder.nextLine(2);
		builder.append(FlatUiSupport.fieldLabel(Messages.getString("RecurringTaskDialog.Duration")), durationField);
		builder.nextLine(2);
		builder.append(FlatUiSupport.fieldLabel(Messages.getString("RecurringTaskDialog.Pattern")), patternBox);
		builder.nextLine(2);
		builder.append(FlatUiSupport.fieldLabel(Messages.getString("RecurringTaskDialog.Interval")), intervalField);
		builder.nextLine(2);
		builder.append(FlatUiSupport.fieldLabel(Messages.getString("RecurringTaskDialog.Calendar")), calendarBox);
		builder.nextLine(2);
		builder.append(FlatUiSupport.fieldLabel(Messages.getString("RecurringTaskDialog.Weekdays")), createWeekdayPanel());
		builder.nextLine(2);
		builder.append(FlatUiSupport.fieldLabel(Messages.getString("RecurringTaskDialog.End")), createRangePanel());
		builder.nextLine(2);
		builder.append("", monthlyHint);
		JScrollPane scrollPane = new JScrollPane(builder.getPanel(),
				JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		scrollPane.setBorder(null);
		scrollPane.setPreferredSize(new Dimension(520, 280));
		scrollPane.setMinimumSize(new Dimension(420, 180));
		return scrollPane;
	}

	@Override
	protected boolean bind(boolean get) {
		if (get)
			return true;
		ValidationResult result = validateAndBuildSpec(readSpecInput(), durationDefaults, context,
			calendar -> DocumentCalendars.offers(project, calendar));
		if (!result.isValid()) {
			Alert.error(Messages.getString(result.getErrorKey()), this);
			return false;
		}
		spec = result.getSpec();
		return true;
	}

	@Override
	public ButtonPanel createButtonPanel() {
		createOkCancelButtons(Messages.getString("RecurringTaskDialog.Create"), Messages.getString("ButtonText.Cancel"));
		ButtonPanel panel = new ButtonPanel();
		panel.addButton(ok);
		panel.addButton(cancel);
		return panel;
	}

	private void initializeWeekdayBoxes() {
		String[] weekdays = new SimpleDateFormat("EEE", Locale.getDefault()).getDateFormatSymbols().getShortWeekdays();
		for (int i = 0; i < weekdayBoxes.length; i++) {
			int day = i + 1;
			String label = weekdays[day];
			if (label == null || label.trim().length() == 0)
				label = Integer.toString(day);
			weekdayBoxes[i] = new JCheckBox(label);
			if (day == Calendar.MONDAY)
				weekdayBoxes[i].setSelected(true);
		}
	}

	private JComponent createWeekdayPanel() {
		JPanel panel = new JPanel();
		for (JCheckBox box : weekdayBoxes)
			panel.add(box);
		return panel;
	}

	private JComponent createRangePanel() {
		JPanel panel = new JPanel(new GridBagLayout());
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.anchor = GridBagConstraints.LINE_START;
		constraints.gridx = 0;
		constraints.gridy = 0;
		constraints.insets = new Insets(0, 0, 4, 6);
		panel.add(endByDateButton, constraints);

		constraints.gridx = 1;
		constraints.weightx = 1.0;
		constraints.fill = GridBagConstraints.HORIZONTAL;
		constraints.insets = new Insets(0, 0, 4, 0);
		panel.add(endDateField, constraints);

		constraints.gridx = 0;
		constraints.gridy = 1;
		constraints.weightx = 0.0;
		constraints.fill = GridBagConstraints.NONE;
		constraints.insets = new Insets(0, 0, 0, 6);
		panel.add(endAfterOccurrencesButton, constraints);

		constraints.gridx = 1;
		constraints.insets = new Insets(0, 0, 0, 0);
		panel.add(occurrenceSpinner, constraints);
		return panel;
	}

	private Set<Integer> readWeeklyDays() {
		LinkedHashSet<Integer> result = new LinkedHashSet<Integer>();
		for (int i = 0; i < weekdayBoxes.length; i++) {
			if (weekdayBoxes[i].isSelected())
				result.add(Integer.valueOf(i + 1));
		}
		return result;
	}

	private void updateEnabledState() {
		PatternOption option = (PatternOption) patternBox.getSelectedItem();
		boolean weekly = option != null && option.type == RecurringTaskSpec.PatternType.WEEKLY;
		boolean monthly = option != null && option.type == RecurringTaskSpec.PatternType.MONTHLY;
		for (JCheckBox box : weekdayBoxes)
			box.setEnabled(weekly);
		endDateField.setEnabled(endByDateButton.isSelected());
		occurrenceSpinner.setEnabled(endAfterOccurrencesButton.isSelected());
		monthlyHint.setVisible(monthly);
	}

	private SpecInput readSpecInput() {
		PatternOption option = (PatternOption) patternBox.getSelectedItem();
		return new SpecInput(
			readTrimmedName(),
			startDateField.getDateValue(),
			durationField.getText(),
			option == null ? null : option.type,
			readWeeklyDays(),
			endByDateButton.isSelected(),
			endDateField.getDateValue(),
			((Number) occurrenceSpinner.getValue()).intValue(),
			readCalendar(),
				intervalField.getText());
	}

	private WorkCalendar readCalendar() {
		CalendarChoice choice = (CalendarChoice) calendarBox.getSelectedItem();
		return choice == null ? null : choice.calendar;
	}

	private String readTrimmedName() {
		return nameField.getText() == null ? "" : nameField.getText().trim();
	}

	static ValidationResult validateAndBuildSpec(SpecInput input) {
		return validateAndBuildSpec(input, DurationDefaults.PRODUCT_DEFAULTS);
	}

	static ValidationResult validateAndBuildSpec(SpecInput input, DurationDefaults durationDefaults) {
		return validateAndBuildSpec(input, durationDefaults, calendar -> true);
	}

	static ValidationResult validateAndBuildSpec(SpecInput input, DurationDefaults durationDefaults,
			Predicate<WorkCalendar> calendarExists) {
		return validateAndBuildSpec(input, durationDefaults, ProjectContext.detached(), calendarExists);
	}

	/** @param calendarExists whether the document still offers a calendar (#2687) */
	static ValidationResult validateAndBuildSpec(SpecInput input, DurationDefaults durationDefaults,
			ProjectContext context, Predicate<WorkCalendar> calendarExists) {
		if (input.calendar != null && !calendarExists.test(input.calendar))
			return ValidationResult.error("RecurringTaskDialog.ErrorCalendar");
		if (input.name.length() == 0)
			return ValidationResult.error("RecurringTaskDialog.ErrorName");
		if (input.startDate == null)
			return ValidationResult.error("RecurringTaskDialog.ErrorStart");
		Duration duration = parseDuration(input.durationText, durationDefaults);
		if (duration == null)
			return ValidationResult.error("RecurringTaskDialog.ErrorDuration");
		int interval = parseInterval(input.intervalText);
		if (interval <= 0)
			return ValidationResult.error("RecurringTaskDialog.ErrorInterval");
		if (input.patternType == RecurringTaskSpec.PatternType.WEEKLY && input.weeklyDays.isEmpty())
			return ValidationResult.error("RecurringTaskDialog.ErrorWeekdays");

		long start = context.makeValidStart(DateTime.gmt(input.startDate), true);
		RangeSelection range = resolveRangeSelection(input, start, context);
		if (!range.isValid())
			return ValidationResult.error(range.getErrorKey());

		try {
			return ValidationResult.success(new RecurringTaskSpec(
				input.name,
				start,
				duration.getEncodedMillis(),
				input.patternType,
				range.getRangeType(),
				range.getEndDate(),
				range.getOccurrences(),
				input.weeklyDays,
					input.calendar,
					interval));
		} catch (IllegalArgumentException e) {
			return ValidationResult.error(mapSpecValidationError(e.getMessage()));
		}
	}

	/** @return the positive interval, or 0 when the text is empty, not an integer, or not positive */
	private static int parseInterval(String text) {
		if (text == null)
			return 0;
		try {
			int value = Integer.parseInt(text.trim());
			return value > 0 ? value : 0;
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private static Duration parseDuration(String durationText, DurationDefaults defaults) {
		java.text.ParsePosition position = new java.text.ParsePosition(0);
		Duration duration = (Duration) DurationFormat.getProjectInstance().parseObject(durationText, position, defaults);
		return duration != null && position.getIndex() == durationText.length() ? duration : null;
	}

	private static RangeSelection resolveRangeSelection(SpecInput input, long start, ProjectContext context) {
		if (!input.endByDate) {
			if (input.occurrences <= 0)
				return RangeSelection.error("RecurringTaskDialog.ErrorOccurrences");
			return RangeSelection.success(RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES, 0L, input.occurrences);
		}
		if (input.endDate == null)
			return RangeSelection.error("RecurringTaskDialog.ErrorEndDate");
		long endDate = context.makeValidEnd(DateTime.gmt(input.endDate), true);
		if (endDate < start)
			return RangeSelection.error("RecurringTaskDialog.ErrorEndBeforeStart");
		return RangeSelection.success(RecurringTaskSpec.RangeType.END_BY_DATE, endDate, input.occurrences);
	}

	private static String mapSpecValidationError(String message) {
		if ("occurrenceCount must be positive".equals(message))
			return "RecurringTaskDialog.ErrorOccurrences";
		if ("endDate must not be before start".equals(message))
			return "RecurringTaskDialog.ErrorEndBeforeStart";
		if ("weeklyDays must not be empty".equals(message))
			return "RecurringTaskDialog.ErrorWeekdays";
		if ("patternType is required".equals(message))
			return "RecurringTaskDialog.ErrorDuration";
		return "RecurringTaskDialog.ErrorDuration";
	}

	private static final class PatternOption {
		private final RecurringTaskSpec.PatternType type;
		private final String label;

		private PatternOption(RecurringTaskSpec.PatternType type, String label) {
			this.type = type;
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	private static final class CalendarChoice {
		private final WorkCalendar calendar;
		private final String label;

		private CalendarChoice(WorkCalendar calendar, String label) {
			this.calendar = calendar;
			this.label = label == null ? "" : label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	static final class SpecInput {
		private final String name;
		private final Date startDate;
		private final String durationText;
		private final RecurringTaskSpec.PatternType patternType;
		private final Set<Integer> weeklyDays;
		private final boolean endByDate;
		private final Date endDate;
		private final int occurrences;
		private final WorkCalendar calendar;
		private final String intervalText;

		SpecInput(
			String name,
			Date startDate,
			String durationText,
			RecurringTaskSpec.PatternType patternType,
			Set<Integer> weeklyDays,
			boolean endByDate,
			Date endDate,
			int occurrences) {
			this(name, startDate, durationText, patternType, weeklyDays, endByDate, endDate, occurrences, null);
		}

		SpecInput(
			String name,
			Date startDate,
			String durationText,
			RecurringTaskSpec.PatternType patternType,
			Set<Integer> weeklyDays,
			boolean endByDate,
			Date endDate,
			int occurrences,
			WorkCalendar calendar) {
			this(name, startDate, durationText, patternType, weeklyDays, endByDate, endDate, occurrences, calendar, "1");
		}

		SpecInput(
			String name,
			Date startDate,
			String durationText,
			RecurringTaskSpec.PatternType patternType,
			Set<Integer> weeklyDays,
			boolean endByDate,
			Date endDate,
			int occurrences,
			WorkCalendar calendar,
			String intervalText) {
			this.name = name == null ? "" : name;
			this.startDate = startDate;
			this.durationText = durationText;
			this.patternType = patternType;
			this.weeklyDays = weeklyDays == null
				? Collections.<Integer>emptySet()
				: new LinkedHashSet<Integer>(weeklyDays);
			this.endByDate = endByDate;
			this.endDate = endDate;
			this.occurrences = occurrences;
			this.calendar = calendar;
			this.intervalText = intervalText;
		}
	}

	static final class ValidationResult {
		private final RecurringTaskSpec spec;
		private final String errorKey;

		private ValidationResult(RecurringTaskSpec spec, String errorKey) {
			this.spec = spec;
			this.errorKey = errorKey;
		}

		static ValidationResult success(RecurringTaskSpec spec) {
			return new ValidationResult(spec, null);
		}

		static ValidationResult error(String errorKey) {
			return new ValidationResult(null, errorKey);
		}

		boolean isValid() {
			return spec != null;
		}

		RecurringTaskSpec getSpec() {
			return spec;
		}

		String getErrorKey() {
			return errorKey;
		}
	}

	private static final class RangeSelection {
		private final RecurringTaskSpec.RangeType rangeType;
		private final long endDate;
		private final int occurrences;
		private final String errorKey;

		private RangeSelection(
			RecurringTaskSpec.RangeType rangeType,
			long endDate,
			int occurrences,
			String errorKey) {
			this.rangeType = rangeType;
			this.endDate = endDate;
			this.occurrences = occurrences;
			this.errorKey = errorKey;
		}

		static RangeSelection success(RecurringTaskSpec.RangeType rangeType, long endDate, int occurrences) {
			return new RangeSelection(rangeType, endDate, occurrences, null);
		}

		static RangeSelection error(String errorKey) {
			return new RangeSelection(null, 0L, 0, errorKey);
		}

		boolean isValid() {
			return errorKey == null;
		}

		RecurringTaskSpec.RangeType getRangeType() {
			return rangeType;
		}

		long getEndDate() {
			return endDate;
		}

		int getOccurrences() {
			return occurrences;
		}

		String getErrorKey() {
			return errorKey;
		}
	}
}
