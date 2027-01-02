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
package com.microproject.ui.view.spreadsheet.editor;

import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.DateFormat;
import java.text.ParseException;
import java.util.Date;

import javax.swing.AbstractCellEditor;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.TableCellEditor;

import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.task.Task;
import com.microproject.util.Alert;
import com.microproject.ui.util.DateFieldSupport;
import com.microproject.ui.util.FlatUiSupport;

public class DateEditor extends AbstractCellEditor implements TableCellEditor {
	private static final long serialVersionUID = 6887343892697956803L;

	protected ExtDateField dateField;
	private JTable table;
	private int editingRow = -1;
	private int editingColumn = -1;
	private DateFormat editingFormat;
	private Date initialValue = null;
	private String initialFormattedText = null;
	/** The cell was empty: the text shown is only an offered default, not a stored value. */
	private boolean offeredDefault = false;
	/** The cell shows text in place of this date (#4211), so typing the same date is an entry too. */
	private boolean replacesTypedText = false;
	private boolean textEdited = false;
	public DateEditor() {
	}
	public static class ExtDateField extends com.microproject.ui.dialog.util.MicroProjectDateField implements KeyboardFocusable {
		public ExtDateField(DateFormat df) {
			super(df);
			useTableCellStyle();
			addMouseListener();
		}
		public ExtDateField() {
			useTableCellStyle();
			addMouseListener();
		}
		private void addMouseListener() {
			getTextField().addMouseListener(new MouseAdapter() {
				public void mousePressed(MouseEvent e) {
					if (e.getClickCount() == 2)
						GraphicManager.getInstance(ExtDateField.this).doInformationDialog(false);
				}
			});
			
		}
		public void requestFocus() { // override default needed otherwise key handling is wrong (backspace, arrows
			getTextField().requestFocus();
		}

		public JTextField getTextField() { // convenience method
			return (JTextField) getFormattedTextField();
		}
		
		public void selectAll(boolean keyboard) { // convenience method
			EditorSelectionSupport.selectAllWithOptionalRefocus(getTextField(), keyboard);
		}
		public String toString() {
			return getTextField().getText();
		}

	}
    public Component getTableCellEditorComponent(JTable table, Object value,
            boolean isSelected, int row, int col) {
		this.table = table;
		this.editingRow = row;
		this.editingColumn = col;
		Field field = ((SpreadSheetModel)table.getModel()).getFieldInViewColumn(col);
		DateFormat format = DateFieldSupport.dateFormatFor(field);
		this.editingFormat = format;

        dateField = new ExtDateField(format);
        dateField.setBorder(FlatUiSupport.tableEditorBorder());
        dateField.setBackground(ThemeColor.of(FlatUiSupport::tableBackground));
        dateField.getTextField().setBackground(ThemeColor.of(FlatUiSupport::tableBackground));
        offeredDefault = value == null;
        replacesTypedText = ((SpreadSheetModel) table.getModel()).getObjectInRow(row) instanceof Task task
        	&& field != null && task.getManualScheduleText().forField(field.getId()) != null;
        textEdited = false;
        if (value == null) {
			value = DateFieldSupport.defaultDateFor(field, DateFieldSupport.contextFor(
				((SpreadSheetModel) table.getModel()).getCache().getModel().getDataFactory()));
        }
        dateField.setValue(value);
        dateField.getTextField().setSelectedTextColor(ThemeColor.of(FlatUiSupport::tableSelectionForeground));
        dateField.getTextField().setSelectionColor(ThemeColor.of(FlatUiSupport::tableSelectionBackground));
        initialValue = (Date)value;
        initialFormattedText = dateField.getFormattedTextField().getText();
        // Re-formatting the offered text sets it again unchanged; typing passes through other
        // texts on the way, so an entry is a document change that leaves the offered text.
        dateField.getTextField().getDocument().addDocumentListener(new DocumentListener() {
        	public void insertUpdate(DocumentEvent e) { noteEdit(e); }
        	public void removeUpdate(DocumentEvent e) { }
        	public void changedUpdate(DocumentEvent e) { }
        	private void noteEdit(DocumentEvent e) {
        		try {
        			String now = e.getDocument().getText(0, e.getDocument().getLength());
        			if (!now.equals(initialFormattedText))
        				textEdited = true;
        		} catch (javax.swing.text.BadLocationException ex) {
        			textEdited = true;
        		}
        	}
        });
        return dateField;
    }
	@Override
	public Object getCellEditorValue() {
		return dateField.getValue();
	}
	/** Tab must not close a rejected draft (ordinary stop may cancel unchanged or invalid text). */
	public boolean acceptsNavigation() {
		String text = dateField.getTextField().getText();
		if (text == null || text.isBlank()) return true;
		try {
			parseDraft(text);
			return true;
		} catch (ParseException | IllegalArgumentException e) {
			warnInvalidDate(table);
			return false;
		}
	}

	private static void warnInvalidDate(JTable owner) {
		Alert.warn(Messages.getString("Message.invalidDate"), owner);
	}

	private Date parseDraft(String text) throws ParseException {
		return DateFieldSupport.parseYearless(text, editingFormat, findReferenceDate());
	}

	@Override
	public boolean stopCellEditing() {
		
		String text = dateField.getFormattedTextField().getText();
		Date date;
		if (text == null || text.isBlank()) { // an optional date may be cleared
			if (initialValue == null || offeredDefault) {
				cancelCellEditing();
				return true;
			}
			dateField.setValue(null);
			return super.stopCellEditing();
		} else {
			try {
				date = parseDraft(text);
			} catch (ParseException | IllegalArgumentException e) {
				// Cancellation synchronously removes the editor component. Keep the
				// originating table, not the detached date field (or a new active editor).
				JTable owner = table;
				cancelCellEditing();
				warnInvalidDate(owner);
				return true;
			}
		}
		if (offeredDefault) {
			// An empty cell stores nothing: typing the offered default is still an entry
			// (the text was changed on the way), leaving the offered text untouched is not.
			if (!textEdited) {
				cancelCellEditing();
				return true;
			}
		} else if (matchesInitialValue(date)) {
			if (!replacesTypedText || !textEdited) {
				cancelCellEditing();
				return true;
			}
			date = initialValue;
		}
			
		dateField.setValue(date);
		return super.stopCellEditing();
	}

	private Date findReferenceDate() {
		return DateFieldSupport.referenceDateFromPreviousRows(table, editingRow, editingColumn);
	}

	private boolean matchesInitialValue(Date date) {
		if (date == null || initialValue == null) {
			return date == null && initialValue == null;
		}
		if (date.equals(initialValue)) {
			return true;
		}
		if (editingFormat == null) {
			return false;
		}
		String formattedDate = editingFormat.format(date);
		String formattedInitialValue = initialFormattedText != null ? initialFormattedText : editingFormat.format(initialValue);
		return formattedDate.equals(formattedInitialValue);
	}
}
