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
package com.microproject.ui.view.spreadsheet.selection;

import javax.swing.DefaultListSelectionModel;
import javax.swing.ListSelectionModel;

import com.microproject.ui.view.spreadsheet.selection.event.SpreadSheetNodeSelectionListener;

/**
 * List selection model for the spreadsheet that delegates to a
 * {@link SpreadSheetSelectionModel} and optionally attaches a node selection
 * listener for row selection. The serialVersionUID is part of the persisted
 * format contract and must not be changed.
 */
public class SpreadSheetListSelectionModel extends DefaultListSelectionModel {

    private static final long serialVersionUID = -2476392997297902195L;

    protected final SpreadSheetSelectionModel selectionModel;
    protected final boolean row;

    /**
     * Creates a list selection model for the given spreadsheet selection model.
     *
     * @param selectionModel the backing spreadsheet selection model
     * @param row true for row selection, false for column selection
     */
    public SpreadSheetListSelectionModel(SpreadSheetSelectionModel selectionModel, boolean row) {
        super();
        this.selectionModel = selectionModel;
        this.row = row;
        if (row) {
            addListSelectionListener(new SpreadSheetNodeSelectionListener());
        }
    }

    public SpreadSheetSelectionModel getSelectionModel() {
        return selectionModel;
    }

    public ListSelectionModel getOtherListSelectionModel() {
        return selectionModel.getSelection(!row);
    }

    public boolean isRow() {
        return row;
    }
}
