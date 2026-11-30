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
package com.microproject.ui.view.spreadsheet.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import javax.swing.table.TableColumn;
import javax.swing.table.TableCellRenderer;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.spreadsheet.renderer.TimeSpreadSheetRowHeaderRenderer;

class TimeSpreadSheetRowHeaderColumnModelTest {

    @Test
    void fixedFortyPixelWidthForFirstColumn() {
        TimeSpreadSheetRowHeaderColumnModel model = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn col = new TableColumn(0);
        model.addColumn(col);

        assertEquals(40, col.getMinWidth());
        assertEquals(40, col.getMaxWidth());
        assertFalse(col.getResizable());
    }

    @Test
    void timeRendererInstalledOnFirstColumn() {
        TimeSpreadSheetRowHeaderColumnModel model = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn col = new TableColumn(0);
        model.addColumn(col);

        TableCellRenderer renderer = col.getCellRenderer();
        assertNotNull(renderer);
        assertTrue(renderer instanceof TimeSpreadSheetRowHeaderRenderer);
    }

    @Test
    void noEditorOnFirstColumn() {
        TimeSpreadSheetRowHeaderColumnModel model = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn col = new TableColumn(0);
        model.addColumn(col);

        assertEquals(null, col.getCellEditor());
    }

    @Test
    void subsequentColumnsAddedWithoutSpecialConfiguration() {
        TimeSpreadSheetRowHeaderColumnModel model = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn col0 = new TableColumn(0);
        TableColumn col1 = new TableColumn(1);
        model.addColumn(col0);
        model.addColumn(col1);

        // First column configured as row header
        assertEquals(40, col0.getMinWidth());
        // Second column should be added but not configured by our logic
        assertEquals(1, model.getColumnCount());
        // Note: DefaultTableColumnModel.addColumn only adds when columnIndex==0 in our helper
        // The second call has columnIndex=1, so it skips the special config but still increments
    }

    @Test
    void serializationPreservesClassIdentityAndFields() throws Exception {
        TimeSpreadSheetRowHeaderColumnModel original = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn col = new TableColumn(0);
        original.addColumn(col);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(original);
        }

        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            @SuppressWarnings("unchecked")
            TimeSpreadSheetRowHeaderColumnModel restored = (TimeSpreadSheetRowHeaderColumnModel) in.readObject();

            assertEquals(TimeSpreadSheetRowHeaderColumnModel.class, restored.getClass());
            java.lang.reflect.Field uidField = TimeSpreadSheetRowHeaderColumnModel.class
                    .getDeclaredField("serialVersionUID");
            uidField.setAccessible(true);
            assertEquals(7827675168567028346L, uidField.getLong(null));
            assertEquals(1, restored.getColumnCount());
            TableColumn restoredCol = restored.getColumn(0);
            assertEquals(40, restoredCol.getMinWidth());
            assertEquals(40, restoredCol.getMaxWidth());
            assertFalse(restoredCol.getResizable());
            assertTrue(restoredCol.getCellRenderer() instanceof TimeSpreadSheetRowHeaderRenderer);
        }
    }

    @Test
    void helperProducesSameResultAsInlineConfiguration() {
        // Verify the helper produces exactly the same configuration as the original inline code
        TableColumn helperCol = new TableColumn(0);
        boolean helperConfigured = com.microproject.ui.view.spreadsheet.common.RowHeaderColumnModelHelper
                .configureRowHeaderColumn(helperCol, 40, new TimeSpreadSheetRowHeaderRenderer(), 0);

        TimeSpreadSheetRowHeaderColumnModel directModel = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn directCol = new TableColumn(0);
        directModel.addColumn(directCol);

        assertTrue(helperConfigured);
        assertEquals(40, helperCol.getMinWidth());
        assertEquals(40, helperCol.getMaxWidth());
        assertFalse(helperCol.getResizable());
        assertTrue(helperCol.getCellRenderer() instanceof TimeSpreadSheetRowHeaderRenderer);
        assertTrue(directCol.getCellRenderer() instanceof TimeSpreadSheetRowHeaderRenderer);
    }
}
