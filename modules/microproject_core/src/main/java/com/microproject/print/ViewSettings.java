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

import com.microproject.workspace.WorkspaceSetting;

/**
 * Base view settings for print layouts.
 * <p>
 * This class is serialized as part of {@link PrintSettings} via Java serialization
 * into the user preferences node. The {@code serialVersionUID} and field layout
 * must remain stable to preserve compatibility with previously saved settings.
 * </p>
 *
 * @see PrintSettings
 * @see GanttSettings
 */
public class ViewSettings implements WorkspaceSetting, Cloneable {

    /** Serialization identifier; must not change. */
    static final long serialVersionUID = 1290483817366362L;

    /**
     * Creates a shallow copy of this view settings object.
     *
     * @return a clone of this instance
     * @throws AssertionError if cloning is not supported (should not happen as this class implements Cloneable)
     */
    @Override
    public Object clone() {
        try {
            return super.clone();
        } catch (CloneNotSupportedException e) {
            return null;
        }
    }
}
