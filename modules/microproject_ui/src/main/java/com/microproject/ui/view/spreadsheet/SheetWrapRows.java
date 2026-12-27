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

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;
import javax.swing.event.TableModelListener;
import javax.swing.table.TableModel;

import com.microproject.ui.view.views.RowHeights;

/** Coalesces row measurement on the EDT; no table renderer can modify the row geometry. */
final class SheetWrapRows {
    private static final int RETAINED_MEASUREMENTS = 512;

    private final SpreadSheet sheet;
    private final Map<Object, Integer> measured = new LinkedHashMap<>(64, .75f, true);
    private final ChangeListener viewportChanged = event -> schedule();
    private final TableModelListener modelChanged = event -> invalidate();
    private final HierarchyListener hierarchyChanged = event -> {
        if ((event.getChangeFlags() & (HierarchyEvent.PARENT_CHANGED | HierarchyEvent.SHOWING_CHANGED)) != 0)
            bindViewport();
    };
    private final PropertyChangeListener modelProperty = event -> bindModel();
    private final PropertyChangeListener fontProperty = event -> invalidate();
    private JViewport viewport;
    private TableModel model;
    private boolean pending;
    private boolean attached;

    SheetWrapRows(SpreadSheet sheet) {
        this.sheet = sheet;
    }

    void attach() {
        if (attached) return;
        attached = true;
        sheet.addHierarchyListener(hierarchyChanged);
        sheet.addPropertyChangeListener("model", modelProperty);
        sheet.addPropertyChangeListener("font", fontProperty);
        sheet.addPropertyChangeListener("locale", fontProperty);
        bindModel();
        bindViewport();
    }

    void dispose() {
        attached = false;
        if (viewport != null) viewport.removeChangeListener(viewportChanged);
        viewport = null;
        if (model != null) model.removeTableModelListener(modelChanged);
        model = null;
        sheet.removeHierarchyListener(hierarchyChanged);
        sheet.removePropertyChangeListener("model", modelProperty);
        sheet.removePropertyChangeListener("font", fontProperty);
        sheet.removePropertyChangeListener("locale", fontProperty);
        measured.clear();
    }

    private void bindViewport() {
        JViewport target = sheet.getParent() instanceof JViewport view ? view : null;
        if (viewport != target) {
            if (viewport != null) viewport.removeChangeListener(viewportChanged);
            viewport = target;
            if (target != null) target.addChangeListener(viewportChanged);
        }
        schedule();
    }

    private void bindModel() {
        if (model != null) model.removeTableModelListener(modelChanged);
        model = sheet.getModel();
        model.addTableModelListener(modelChanged);
        invalidate();
    }

    void invalidate() {
        if (!attached) return;
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::invalidate);
            return;
        }
        measured.clear();
        schedule();
    }

    private void schedule() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::schedule);
            return;
        }
        if (!attached || pending) return;
        pending = true;
        SwingUtilities.invokeLater(() -> {
            pending = false;
            if (attached) measure();
        });
    }

    int measure() {
        RowHeights heights = sheet.wrapGeometry();
        Rectangle visible = viewport == null ? sheet.getVisibleRect() : viewport.getViewRect();
        int count = heights.getRowCount();
        int anchor = count == 0 ? -1 : Math.max(0, Math.min(count - 1, heights.rowAt(visible.y)));
        int offset = anchor < 0 ? 0 : visible.y - heights.yOf(anchor);
        boolean japaneseFallback = com.microproject.ui.view.spreadsheet.renderer.SheetCellFonts.isEnabled();
        if (!(sheet.getColumnModel() instanceof SpreadSheetColumnModel columns)
                || (!columns.hasWrappedCells() && !sheet.measuresSecondaryCalendarDates() && !japaneseFallback)
                || !heights.hasRowKeys()) {
            measured.clear();
            publish(heights, anchor, offset);
            return 0;
        }
        if (visible.height <= 0 || visible.width <= 0) return 0;
        int first = Math.max(0, anchor - 2);
        // Include enough unmeasured default rows to fill a viewport after existing rows shrink.
        int last = Math.max(heights.rowAt(visible.y + visible.height) + 3,
                anchor + (visible.height + heights.getDefaultHeight() - 1) / heights.getDefaultHeight() + 2);
        last = Math.min(count, last);
        var wrapped = new ArrayList<Integer>();
        var dates = new ArrayList<Integer>();
        var fallback = new ArrayList<Integer>();
        boolean secondaryDates = sheet.measuresSecondaryCalendarDates();
        for (int column = 0; column < columns.getColumnCount(); column++) {
            if (secondaryDates && sheet.isCalendarDateColumn(column)) dates.add(column);
            if (columns.isCellWrap(column)) wrapped.add(column);
            else if (japaneseFallback && !(secondaryDates && sheet.isCalendarDateColumn(column))) fallback.add(column);
        }
        int visited = 0;
        for (int row = first; row < last; row++) {
            int height = 0;
            for (int column : wrapped) height = Math.max(height, sheet.measureWrappedCell(row, column));
            for (int column : dates) height = Math.max(height, sheet.measureSecondaryCalendarCell(row, column));
            for (int column : fallback) height = Math.max(height, sheet.measureJapaneseFallbackCell(row, column));
            Object key = heights.rowKeyAt(row);
            if (height > 0) measured.put(key, height);
            else measured.remove(key);
            visited++;
        }
        while (measured.size() > Math.max(RETAINED_MEASUREMENTS, visited))
            measured.remove(measured.keySet().iterator().next());
        publish(heights, anchor, offset);
        return visited;
    }

    private void publish(RowHeights heights, int anchor, int offset) {
        if (sheet.publishMeasuredRowHeights(Map.copyOf(measured)) && viewport != null && anchor >= 0) {
            Point point = viewport.getViewPosition();
            int top = heights.yOf(anchor) + Math.min(Math.max(0, offset), heights.heightOf(anchor) - 1);
            if (point.y != top) viewport.setViewPosition(new Point(point.x, top));
        }
    }
}
