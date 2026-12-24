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
package com.microproject.ui.view.views;

import com.microproject.field.Field;
import java.util.List;

/**
 * Interface for components that support find and replace operations. Implementations
 * provide a search context, available fields, and optional replace behavior.
 */
public interface Searchable {

    /**
     * Finds the next match for the given search context. Returns true if a match
     * was found and the context was updated to point to it.
     */
    boolean findNext(SearchContext context);

    /**
     * Creates a new search context appropriate for this searchable component.
     */
    SearchContext createSearchContext();

    /**
     * Returns the list of fields available for searching.
     */
    List<Field> getAvailableFields();

    /**
     * Replaces the search text of {@code context} with {@code replacement} in the
     * current match ({@code all} false) or in every match ({@code all} true);
     * returns the number of replacements.
     */
    default int replace(SearchContext context, String replacement, boolean all) {
        return 0;
    }
}

