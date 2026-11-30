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
package com.microproject.ui.view.spreadsheet.common;

import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;

/**
 * Shared helper for row header column models. Encapsulates the common logic for
 * configuring the first column (row header) with fixed width, non-resizable,
 * and a specific renderer. Used by both {@link SpreadSheetRowHeaderColumnModel}
 * and {@link com.microproject.ui.view.spreadsheet.time.TimeSpreadSheetRowHeaderColumnModel}
 * to avoid duplicated code while preserving each class's serialization identity.
 */
public final class RowHeaderColumnModelHelper {

    private RowHeaderColumnModelHelper() {
    }

    /**
     * Configures a column as a row header column if it is the first column.
     *
     * @param tc the table column to configure
     * @param width the fixed width in pixels
     * @param renderer the cell renderer to use
     * @param columnIndex the current column index (0 for first column)
     * @return true if the column was configured (columnIndex was 0), false otherwise
     */
    public static boolean configureRowHeaderColumn(TableColumn tc, int width,
                                                    TableCellRenderer renderer, int columnIndex) {
        if (columnIndex == 0) {
            tc.setMinWidth(width);
            tc.setMaxWidth(width);
            tc.setResizable(false);
            tc.setCellRenderer(renderer);
            tc.setCellEditor(null);
            return true;
        }
        return false;
    }
}
