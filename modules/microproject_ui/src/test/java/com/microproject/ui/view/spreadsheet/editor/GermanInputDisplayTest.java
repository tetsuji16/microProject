/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;

import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

class GermanInputDisplayTest {
	@Test
	void germanTextSurvivesCellEditing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SimpleEditor editor = new SimpleEditor();
			JTextField field = (JTextField) editor.getTableCellEditorComponent(new JTable(), "", true, 0, 0);
			String text = "Änderung für Größe und Straße";
			field.setText(text);
			assertEquals(text, editor.getCellEditorValue());
		});
	}

	@Test
	void germanDecimalPercentIsParsedAndDisplayed() throws Exception {
		Locale original = Locale.getDefault();
		Locale originalFormat = Locale.getDefault(Locale.Category.FORMAT);
		Locale originalDisplay = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			Locale.setDefault(Locale.GERMANY);
			SwingUtilities.invokeAndWait(() -> {
				PercentEditor editor = new PercentEditor();
				JTextField field = (JTextField) editor.getTableCellEditorComponent(new JTable(), 0.0d, true, 0, 0);
				field.setText("12,5");
				assertEquals(0.125d, ((Double) editor.getCellEditorValue()).doubleValue(), 0.000001d);
				field = (JTextField) editor.getTableCellEditorComponent(new JTable(), 0.5d, true, 0, 0);
				assertEquals("50\u00a0%", field.getText());
			});
		} finally {
			Locale.setDefault(original);
			Locale.setDefault(Locale.Category.FORMAT, originalFormat);
			Locale.setDefault(Locale.Category.DISPLAY, originalDisplay);
		}
	}
}
