/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.time;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.AbstractButton;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.spreadsheet.SpreadSheet;

/** The time side table of a usage view has no column selection button; the field table keeps it. */
class TimeSpreadSheetColumnButtonTest {
	@Test
	void timeTableHasNoColumnButtonButFieldTableKeepsIt() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			CornerTimeSheet time = new CornerTimeSheet();
			JScrollPane timePane = new JScrollPane(time);
			time.installCorner();
			assertFalse(timePane.getCorner(JScrollPane.UPPER_RIGHT_CORNER) instanceof AbstractButton,
				"the columns of the time side table are periods and cannot be hidden");

			CornerFieldSheet fields = new CornerFieldSheet();
			JScrollPane fieldsPane = new JScrollPane(fields);
			fields.installCorner();
			assertNotNull(fieldsPane.getCorner(JScrollPane.UPPER_RIGHT_CORNER));
			assertTrue(fieldsPane.getCorner(JScrollPane.UPPER_RIGHT_CORNER) instanceof AbstractButton);
		});
	}

	private static final class CornerTimeSheet extends TimeSpreadSheet {
		private static final long serialVersionUID = 1L;

		CornerTimeSheet() {
			super(null);
		}

		void installCorner() {
			configureEnclosingScrollPane();
		}
	}

	private static final class CornerFieldSheet extends SpreadSheet {
		private static final long serialVersionUID = 1L;

		void installCorner() {
			configureEnclosingScrollPane();
		}
	}
}
