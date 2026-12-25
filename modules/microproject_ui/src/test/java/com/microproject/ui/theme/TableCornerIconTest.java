/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.theme;

import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Test;
import org.netbeans.swing.etable.ETable;

import com.formdev.flatlaf.util.UIScale;

/** The column button above a table's scroll bar is only as wide as the bar (#3236). */
class TableCornerIconTest {
	@Test
	void theColumnButtonIconFitsAboveTheScrollBar() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (boolean dark : new boolean[] { false, true }) {
				ThemeManager.applyTheme(dark);
				CornerTable table = new CornerTable();
				JScrollPane pane = new JScrollPane(table);
				table.installCorner();
				AbstractButton button = (AbstractButton) pane.getCorner(JScrollPane.UPPER_TRAILING_CORNER);
				int bar = pane.getVerticalScrollBar().getPreferredSize().width;
				// One unit of air on each side; both sizes scale together, so this holds at 150% too.
				for (Icon icon : new Icon[] { button.getIcon(), button.getDisabledIcon() })
					assertTrue(icon.getIconWidth() <= bar - 2 * UIScale.scale(1),
						icon.getIconWidth() + " in a bar of " + bar);
				assertTrue(button.getIcon() == UIManager.getIcon("Table.columnSelection"));
			}
			ThemeManager.applyTheme(false);
		});
	}

	/** Installs the corner without a native window. */
	private static final class CornerTable extends ETable {
		private static final long serialVersionUID = 1L;

		void installCorner() {
			configureEnclosingScrollPane();
		}
	}
}
