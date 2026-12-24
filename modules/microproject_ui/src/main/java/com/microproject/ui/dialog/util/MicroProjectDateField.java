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

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.event.KeyEvent;
import java.text.DateFormat;
import java.text.ParseException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.WeekFields;
import java.util.Date;
import java.util.Locale;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFormattedTextField;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.DateFormatter;

import com.github.lgooddatepicker.components.CalendarPanel;
import com.github.lgooddatepicker.components.DatePickerSettings;
import com.github.lgooddatepicker.optionalusertools.CalendarListener;
import com.github.lgooddatepicker.zinternaltools.CalendarSelectionEvent;
import com.github.lgooddatepicker.zinternaltools.YearMonthChangeEvent;

import com.microproject.util.DateTime;
import com.microproject.options.EditOption;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport;
import com.microproject.ui.util.DateFieldSupport;

/**
 * Lightweight date input component that keeps the established date-field API
 * surface without depending on NachoCalendar.
 */
public class MicroProjectDateField extends JPanel {
	private final DateFormat dateFormat;
	private final JFormattedTextField textField;
	private final JButton popupButton;
	private boolean showWeekNumbers;

	public MicroProjectDateField() {
		this(EditOption.getInstance().getDateFormat());
	}

	public MicroProjectDateField(boolean showWeekNumbers) {
		this();
		this.showWeekNumbers = showWeekNumbers;
	}

	public MicroProjectDateField(DateFormatter formatter) {
		this(formatter != null && formatter.getFormat() instanceof DateFormat
			? (DateFormat) formatter.getFormat()
			: EditOption.getInstance().getDateFormat());
		if (formatter != null) {
			textField.setFormatterFactory(new javax.swing.text.DefaultFormatterFactory(formatter));
		}
	}

	public MicroProjectDateField(DateFormat dateFormat) {
		super(new BorderLayout(4, 0));
		this.dateFormat = dateFormat;
		this.textField = new PhysicalInputFormattedTextField(new DateFormatter(dateFormat));
		this.popupButton = new JButton("...");
		styleCalendarButton(popupButton);
		initialize();
	}

	public MicroProjectDateField(Locale locale) {
		this(DateFormat.getDateInstance(DateFormat.SHORT, locale));
	}

	private void initialize() {
		textField.setColumns(10);
		textField.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
		textField.setOpaque(true);
		popupButton.setFocusable(false);
		popupButton.setMargin(new java.awt.Insets(0, 6, 0, 6));
		popupButton.addActionListener(e -> showPopup());
		add(textField, BorderLayout.CENTER);
		add(popupButton, BorderLayout.EAST);
		// The field must paint a solid background. When transparent the date digits
		// show whatever is behind the (modal) dialog -- e.g. the spreadsheet/Gantt --
		// which makes them look "hidden behind other characters". See issue reported
		// for the Task Information dialog date section.
		setOpaque(true);
	}

	private void showPopup() {
		JPopupMenu popup = new JPopupMenu();
		JPanel panel = createCalendarPanel(popup);
		popup.add(panel);
		popup.show(popupButton, 0, popupButton.getHeight());
	}

	/**
	 * Builds the month popup (issue #1978). The day grid comes from the calendar
	 * component and this field keeps only the text transaction.
	 */
	JPanel createCalendarPanel(JPopupMenu popup) {
		Date initial = coerceDateValue();
		// Stored schedule values are GMT-read milliseconds and the field text is
		// formatted in the date format's zone, so the popup must use that zone too.
		ZoneId zone = dateFormat.getTimeZone().toZoneId();
		LocalDate selected = initial.toInstant().atZone(zone).toLocalDate();
		Locale locale = Locale.getDefault(Locale.Category.FORMAT);
		DatePickerSettings settings = new DatePickerSettings(locale);
		// The text field keeps its own transaction (IME input, year-less dates and
		// the spreadsheet editor's commit rules), so the popup only offers days.
		settings.setVisibleDateTextField(false);
		settings.setVisibleClearButton(false);
		settings.setVisibleTodayButton(false);
		settings.setWeekNumbersDisplayed(showWeekNumbers, true);
		settings.setFirstDayOfWeek(WeekFields.of(locale).getFirstDayOfWeek());
		applyThemeColors(settings);
		CalendarPanel calendar = new CalendarPanel(settings);
		calendar.setSelectedDate(selected);
		// Registered after the initial selection: the listener below writes the
		// field value, and opening the popup must not change it.
		calendar.addCalendarListener(new CalendarListener() {
			@Override
			public void selectedDateChanged(CalendarSelectionEvent event) {
				LocalDate date = event.getNewDate();
				if (date == null) {
					return;
				}
				setValue(Date.from(date.atStartOfDay(zone).toInstant()));
				popup.setVisible(false);
				SwingUtilities.invokeLater(() -> textField.requestFocusInWindow());
			}

			@Override
			public void yearMonthChanged(YearMonthChangeEvent event) {
				// The calendar repaints itself; the field value is unchanged.
			}
		});
		JPanel panel = new JPanel(new BorderLayout());
		panel.add(calendar, BorderLayout.CENTER);
		return panel;
	}

	/** Keeps physical printable input from being lost during editor focus transitions. */
	private static final class PhysicalInputFormattedTextField extends JFormattedTextField {
		private static final long serialVersionUID = 1L;

		private PhysicalInputFormattedTextField(DateFormatter formatter) {
			super(formatter);
		}

		@Override
		protected void processKeyEvent(KeyEvent event) {
			if (ImeTextInputSupport.isPlainTypedCharacter(event, this)) {
				// DateFormatter eagerly reparses every partial edit.  That can turn the
				// first digit of a physical multi-character ISO date into a different
				// valid date before the remaining digits arrive.  Keep the text transaction
				// raw until DateEditor.stopCellEditing performs the strict conversion.
				replaceSelection(String.valueOf(event.getKeyChar()));
				event.consume();
				return;
			}
			super.processKeyEvent(event);
		}
	}

	/**
	 * Gives every label of the calendar panel the look-and-feel colors. The
	 * library ships its own light palette, so recoloring only the day grid would
	 * leave the weekday header and week-number column dark on dark and put the
	 * foreground color on an unchanged light selection fill.
	 */
	private static void applyThemeColors(DatePickerSettings settings) {
		Color background = ThemeColor.of(() -> UIManager.getColor("Panel.background"));
		Color foreground = ThemeColor.of(() -> UIManager.getColor("Label.foreground"));
		settings.setColor(DatePickerSettings.DateArea.BackgroundOverallCalendarPanel, background);
		settings.setColor(DatePickerSettings.DateArea.CalendarBackgroundNormalDates, background);
		settings.setColor(DatePickerSettings.DateArea.BackgroundMonthAndYearMenuLabels, background);
		settings.setColor(DatePickerSettings.DateArea.BackgroundMonthAndYearNavigationButtons, background);
		settings.setColor(DatePickerSettings.DateArea.BackgroundTopLeftLabelAboveWeekNumbers, background);
		settings.setColor(DatePickerSettings.DateArea.CalendarTextNormalDates, foreground);
		settings.setColor(DatePickerSettings.DateArea.CalendarTextWeekdays, foreground);
		settings.setColor(DatePickerSettings.DateArea.CalendarTextWeekNumbers, foreground);
		settings.setColor(DatePickerSettings.DateArea.TextMonthAndYearMenuLabels, foreground);
		// The light theme keeps the library's own fills.
		Color lightSelection = settings.getColor(DatePickerSettings.DateArea.CalendarBackgroundSelectedDate);
		settings.setColor(DatePickerSettings.DateArea.CalendarBackgroundSelectedDate,
			ThemeColor.of(() -> isDark(background) ? UIManager.getColor("List.selectionBackground") : lightSelection));
		// The weekday and week-number headers are not part of DateArea: the
		// library keeps its light blue fill for them, so the themed light text
		// would otherwise sit unreadable on that fill (issue #2038).
		Color lightWeekdays = settings.getColorBackgroundWeekdayLabels();
		settings.setColorBackgroundWeekdayLabels(ThemeColor.of(() -> isDark(background) ? background : lightWeekdays), true);
		Color lightWeekNumbers = settings.getColorBackgroundWeekNumberLabels();
		settings.setColorBackgroundWeekNumberLabels(ThemeColor.of(() -> isDark(background) ? background : lightWeekNumbers), true);
	}

	private static boolean isDark(Color color) {
		return 0.299 * color.getRed() + 0.587 * color.getGreen() + 0.114 * color.getBlue() < 128;
	}

	private static void styleCalendarButton(JButton button) {
		button.putClientProperty("JButton.buttonType", "toolBarButton");
		button.setFocusable(false);
	}

	private Date coerceDateValue() {
		Object value = getValue();
		if (value instanceof Date date) {
			return date;
		}
		if (value instanceof String text) {
			try {
				return DateFieldSupport.parseYearless(text, dateFormat, null);
			} catch (ParseException ignored) {
				// Fall through to "today".
			}
		}
		return new Date(DateTime.midnightToday());
	}

	public JFormattedTextField getFormattedTextField() {
		return textField;
	}

	public JTextField getTextField() {
		return textField;
	}

	public DateFormat getDateFormat() {
		return dateFormat;
	}

	public Object getValue() {
		Object value = textField.getValue();
		if (value == null) {
			String text = textField.getText();
			return text == null || text.isBlank() ? null : text;
		}
		return value;
	}

	public void setValue(Object value) {
		if (value instanceof String text) {
			textField.setText(text);
			textField.setValue(text);
		} else {
			textField.setValue(value);
		}
	}

	public Date getDateValue() {
		Object value = getValue();
		if (value instanceof Date date) {
			return date;
		}
		if (value instanceof String text && !text.isBlank()) {
			try {
				return DateFieldSupport.parseYearless(text, dateFormat, null);
			} catch (ParseException ignored) {
				return null;
			}
		}
		return null;
	}

	@Override
	public void setEnabled(boolean enabled) {
		super.setEnabled(enabled);
		textField.setEnabled(enabled);
		popupButton.setEnabled(enabled);
	}
}
