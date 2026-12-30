/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.swing.event.PopupMenuListener;

import com.microproject.field.Field;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetColumnModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetPopupMenu;
import com.microproject.ui.view.spreadsheet.renderer.SpreadSheetColumnHeaderRenderer;

/** Swing fixture access that can create or mutate renderers even when it appears to read UI state. */
final class TaskGridFixtureSwing {
    private TaskGridFixtureSwing() {}

    static SpreadSheetPopupMenu popupWithListener(SpreadSheet sheet, PopupMenuListener listener) {
        return SwingUiDispatcher.callAndWait(() -> {
            SpreadSheetPopupMenu popup = sheet.getPopup();
            popup.addPopupMenuListener(listener);
            return popup;
        });
    }

    static void assertDefaultTaskHeadersFitOnOneLine(SpreadSheet sheet) {
        SwingUiDispatcher.runAndWait(() -> {
            SpreadSheetColumnModel columns = (SpreadSheetColumnModel) sheet.getColumnModel();
            for (int index = 0; index < columns.getColumnCount(); index++) {
                var column = columns.getColumn(index);
                String fieldId = ((Field) column.getIdentifier()).getId();
                assertFalse(columns.isHeaderWrap(index), fieldId + " must be unwrapped in the default task layout");
                var renderer = (SpreadSheetColumnHeaderRenderer) column.getHeaderRenderer();
                int headerWidth = renderer.singleLineWidth(sheet, column.getHeaderValue(), index);
                assertTrue(column.getWidth() >= headerWidth,
                    fieldId + " default width must fit its localized single-line header including renderer insets; width="
                        + column.getWidth() + " headerWidth=" + headerWidth);
            }
        });
    }
}
