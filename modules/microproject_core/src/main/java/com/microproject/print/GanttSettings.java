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
package com.microproject.print;

/**
 * View settings specific to the Gantt chart pane.
 * <p>
 * This class is serialized as part of {@link PrintSettings} via Java serialization
 * into the user preferences node. The {@code serialVersionUID} and field layout
 * must remain stable to preserve compatibility with previously saved settings.
 * </p>
 *
 * @see PrintSettings
 * @see ViewSettings
 */
public class GanttSettings extends ViewSettings {

    /** Serialization identifier; must not change. */
    static final long serialVersionUID = 6266268219362L;

    /** Whether the spreadsheet pane is visible in the print layout. */
    protected boolean spreadSheetVisible = true;

    /** Whether the Gantt chart pane is visible in the print layout. */
    protected boolean ganttVisible = true;

    /**
     * Returns whether the Gantt chart pane is visible.
     *
     * @return {@code true} if the Gantt chart pane is visible, {@code false} otherwise
     */
    public boolean isGanttVisible() {
        return ganttVisible;
    }

    /**
     * Sets whether the Gantt chart pane is visible.
     *
     * @param ganttVisible {@code true} to show the Gantt chart pane, {@code false} to hide it
     */
    public void setGanttVisible(boolean ganttVisible) {
        this.ganttVisible = ganttVisible;
    }

    /**
     * Returns whether the spreadsheet pane is visible.
     *
     * @return {@code true} if the spreadsheet pane is visible, {@code false} otherwise
     */
    public boolean isSpreadSheetVisible() {
        return spreadSheetVisible;
    }

    /**
     * Sets whether the spreadsheet pane is visible.
     *
     * @param spreadSheetVisible {@code true} to show the spreadsheet pane, {@code false} to hide it
     */
    public void setSpreadSheetVisible(boolean spreadSheetVisible) {
        this.spreadSheetVisible = spreadSheetVisible;
    }
}
