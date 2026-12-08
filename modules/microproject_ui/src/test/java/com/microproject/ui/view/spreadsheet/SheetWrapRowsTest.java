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
package com.microproject.ui.view.spreadsheet;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Dimension;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.table.TableColumn;

import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.ui.view.views.RowHeights;

class SheetWrapRowsTest {
    @Test
    void resizeAndFarScrollVisitOnlyViewportRowsOfTenThousandVisibleRows() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fixture sheet = new Fixture();
            JViewport viewport = new JViewport();
            viewport.setSize(500, 480);
            viewport.setView(sheet);
            viewport.setViewSize(new Dimension(500, 400_000));
            SheetWrapRows wrap = new SheetWrapRows(sheet);
            wrap.attach();
            assertTrue(wrap.measure() < 45);
            assertTrue(sheet.geometry.heightOf(0) > 20);
            assertEquals(20, sheet.geometry.heightOf(8_000));

            viewport.setViewPosition(new Point(0, sheet.geometry.yOf(8_000)));
            int callsBeforeScroll = sheet.calls;
            assertTrue(wrap.measure() < 45);
            assertTrue(sheet.calls - callsBeforeScroll < 45);
            assertTrue(sheet.geometry.heightOf(8_000) > 20);
            assertEquals(8_000, sheet.geometry.rowAt(viewport.getViewPosition().y));

            int beforeResize = sheet.calls;
            sheet.columns.getColumn(0).setWidth(190);
            wrap.invalidate();
            assertTrue(wrap.measure() < 45);
            assertTrue(sheet.calls - beforeResize < 45, "width changes must not inspect all projected rows");
            assertEquals(8_000, sheet.geometry.rowAt(viewport.getViewPosition().y));
            assertEquals(20, sheet.geometry.heightOf(8_000), "widening removed its intrinsic height");
            sheet.columns.getColumn(0).setWidth(75);
            wrap.invalidate();
            assertTrue(wrap.measure() < 45);
            assertEquals(42, sheet.geometry.heightOf(8_000), "narrowing remeasures the same anchored row");

            sheet.columns.setWrappedCellFields(java.util.Set.of());
            wrap.measure();
            assertEquals(20, sheet.geometry.heightOf(0));
            assertEquals(8_000, sheet.geometry.rowAt(viewport.getViewPosition().y));
            assertEquals(56, sheet.geometry.heightOf(8_001), "an explicit height survives toggling Wrap Text off");
            assertEquals(20, sheet.geometry.heightOf(8_000));
            wrap.dispose();
        });
    }

    private static final class Fixture extends SpreadSheet {
        private final RowHeights geometry = new RowHeights(20, 10_000);
        private final SpreadSheetColumnModel columns;
        private int calls;

        Fixture() {
            geometry.setRowKeys(IntStream.range(0, 10_000).boxed().toList());
            geometry.setRowHeight(8_001, 56);
            Field id = new Field();
            id.setId("Field.id");
            Field text = new Field();
            text.setId("Field.text");
            columns = new SpreadSheetColumnModel(new ArrayList<>(List.of(id, text))) {
                @Override public void addColumn(TableColumn column) {
                    // Bypass editor creation: the measurement count is instrumented at the very
                    // same table boundary that production uses to prepare and measure cell text.
                    addTestColumn(column);
                }
                private void addTestColumn(TableColumn column) {
                    column.setIdentifier(text);
                    tableColumns.add(column);
                }
            };
            columns.addColumn(new TableColumn(1));
            columns.setWrappedCellFields(java.util.Set.of("Field.text"));
            setColumnModel(columns);
        }


        @Override RowHeights wrapGeometry() { return geometry; }
        @Override int measureWrappedCell(int row, int column) {
            calls++;
            return columns.getColumn(column).getWidth() <= 100 ? 42 : 0;
        }
        @Override boolean publishMeasuredRowHeights(Map<?, Integer> measured) {
            return geometry.setAutomaticHeights(measured);
        }
    }
}
