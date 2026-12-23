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
package com.microproject.ui.toolbar;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

import com.microproject.node.transform.TransformList;
import com.microproject.node.transform.ViewConfiguration;
import com.microproject.node.transform.ViewTransformer;

/** The model restores the selection from the transformer id that matches its own type (#952). */
class TransformSelectionMappingTest {
	@Test
	void eachModelTypeReadsItsOwnTransformerId() {
		String filter = secondId("user_filters");
		String sorter = secondId("user_sorters");
		String grouper = secondId("user_groupers");
		ViewTransformer transformer = new ViewTransformer();
		transformer.setUserFilterId(filter);
		transformer.setUserSorterId(sorter);
		transformer.setUserGrouperId(grouper);
		ViewConfiguration view = new ViewConfiguration();
		view.setTransform(transformer);

		assertSelected(TransformComboBoxModel.FILTER, view, "user_filters", filter);
		assertSelected(TransformComboBoxModel.SORTER, view, "user_sorters", sorter);
		assertSelected(TransformComboBoxModel.GROUPER, view, "user_groupers", grouper);
	}

	private static String secondId(String type) {
		return TransformList.getInstance(type).getFactories().get(1).getId();
	}

	private static void assertSelected(int modelType, ViewConfiguration view, String type, String id) {
		TransformComboBoxModel model = new TransformComboBoxModel(modelType);
		model.setView(view, true);
		assertNotNull(model.getSelectedItem());
		assertSame(TransformList.getInstance(type).getFactory(id), model.getSelectedItem());
	}
}
