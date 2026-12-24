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
import java.util.List;

import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.table.TableColumn;
import javax.swing.table.TableCellRenderer;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.spreadsheet.renderer.TimeSpreadSheetRowHeaderRenderer;

class TimeSpreadSheetRowHeaderColumnModelTest {

    @Test
    void theFirstColumnHasItsLeastWidthUntilTheFieldsAreKnown() {
        TimeSpreadSheetRowHeaderColumnModel model = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn col = new TableColumn(0);
        model.addColumn(col);

        assertEquals(TimeSpreadSheetRowHeaderColumnModel.MIN_WIDTH, col.getMinWidth());
        assertEquals(TimeSpreadSheetRowHeaderColumnModel.MIN_WIDTH, col.getMaxWidth());
        assertFalse(col.getResizable());
    }

    @Test
    void theWidthFollowsTheLongestField() {
        TimeSpreadSheetRowHeaderColumnModel model = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn col = new TableColumn(0);
        model.addColumn(col);
        JTable table = new JTable();
        for (List<String> fields : List.of(List.of("Work"), List.of("Work", "Remaining Overtime"), List.of("実績作業時間"),
                List.of("A field name that is much too long for the heading column"), List.of("Work"))) {
            int width = model.fitWidth(table, fields);
            int text = 0;
            for (String field : fields) {
                JLabel label = (JLabel) col.getCellRenderer().getTableCellRendererComponent(table, field, false, false, 0, 0);
                text = Math.max(text, label.getFontMetrics(label.getFont()).stringWidth(field));
            }
            assertEquals(Math.max(72, Math.min(160, text + 12)), width, fields.toString());
            assertEquals(width, col.getMinWidth());
            assertEquals(width, col.getMaxWidth());
            assertEquals(width, col.getWidth());
        }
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
    void columnsAfterTheFirstAreIgnoredByTheRowHeaderModel() {
        TimeSpreadSheetRowHeaderColumnModel model = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn col0 = new TableColumn(0);
        TableColumn col1 = new TableColumn(1);
        model.addColumn(col0);
        model.addColumn(col1);

        // First column configured as row header
        assertEquals(TimeSpreadSheetRowHeaderColumnModel.MIN_WIDTH, col0.getMinWidth());
        // Only the column at index 0 becomes the row header; the model ignores later columns
        assertEquals(1, model.getColumnCount());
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
            assertEquals(TimeSpreadSheetRowHeaderColumnModel.MIN_WIDTH, restoredCol.getMinWidth());
            assertEquals(TimeSpreadSheetRowHeaderColumnModel.MIN_WIDTH, restoredCol.getMaxWidth());
            assertFalse(restoredCol.getResizable());
            assertTrue(restoredCol.getCellRenderer() instanceof TimeSpreadSheetRowHeaderRenderer);
        }
    }

    @Test
    void helperProducesSameResultAsInlineConfiguration() {
        // Verify the helper produces exactly the same configuration as the original inline code
        TableColumn helperCol = new TableColumn(0);
        boolean helperConfigured = com.microproject.ui.view.spreadsheet.common.RowHeaderColumnModelHelper
                .configureRowHeaderColumn(helperCol, TimeSpreadSheetRowHeaderColumnModel.MIN_WIDTH, new TimeSpreadSheetRowHeaderRenderer(), 0);

        TimeSpreadSheetRowHeaderColumnModel directModel = new TimeSpreadSheetRowHeaderColumnModel();
        TableColumn directCol = new TableColumn(0);
        directModel.addColumn(directCol);

        assertTrue(helperConfigured);
        assertEquals(TimeSpreadSheetRowHeaderColumnModel.MIN_WIDTH, helperCol.getMinWidth());
        assertEquals(TimeSpreadSheetRowHeaderColumnModel.MIN_WIDTH, helperCol.getMaxWidth());
        assertFalse(helperCol.getResizable());
        assertTrue(helperCol.getCellRenderer() instanceof TimeSpreadSheetRowHeaderRenderer);
        assertTrue(directCol.getCellRenderer() instanceof TimeSpreadSheetRowHeaderRenderer);
    }
}
