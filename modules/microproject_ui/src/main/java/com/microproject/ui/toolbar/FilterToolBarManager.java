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

import java.awt.Dimension;


import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuManager;
import com.microproject.node.transform.ViewConfiguration;

public class FilterToolBarManager implements MenuActionConstants{
	public static FilterToolBarManager create(MenuManager menuManager) {
		return new FilterToolBarManager(menuManager);
	}
	//best place to this?
	protected TransformComboBox filtersComboBox;
	protected TransformComboBox sortersComboBox;
	protected TransformComboBox groupersComboBox;

	private FilterToolBarManager(MenuManager menuManager) {
		filtersComboBox=new TransformComboBox(menuManager,ACTION_CHOOSE_FILTER,TransformComboBoxModel.FILTER);
		sortersComboBox=new TransformComboBox(menuManager,ACTION_CHOOSE_SORT,TransformComboBoxModel.SORTER);
		groupersComboBox=new TransformComboBox(menuManager,ACTION_CHOOSE_GROUP,TransformComboBoxModel.GROUPER);
		setComboSize(filtersComboBox);
		setComboSize(sortersComboBox);
		setComboSize(groupersComboBox);
		
		HelpUtil.addDocHelp(filtersComboBox,"Filters");
		HelpUtil.addDocHelp(sortersComboBox,"Sorts");
		HelpUtil.addDocHelp(groupersComboBox,"Grouping");
				
	}
	
	private void setComboSize(TransformComboBox combo){
		Dimension size = new Dimension(150,28);
		combo.setMinimumSize(size);
		combo.setMaximumSize(size);
		combo.setPreferredSize(size);
	}
	
	private boolean boundToDocumentView;

	/** The live projection owns this state; passive activation must never replay stale controls into it. */
	public void bindDocumentView(ViewConfiguration view) {
		boundToDocumentView = true;
		filtersComboBox.bindDocumentView(view);
		sortersComboBox.bindDocumentView(view);
		groupersComboBox.bindDocumentView(view);
	}

	public void setComboBoxesViewName(String viewName){
		boundToDocumentView = false;
		ViewConfiguration view=ViewConfiguration.getView(viewName);
		filtersComboBox.setView(view);
		sortersComboBox.setView(view);
		groupersComboBox.setView(view);
	}
	
	public void setEnabled(boolean enable) {
		filtersComboBox.setEnabled(enable);
		sortersComboBox.setEnabled(enable);
		groupersComboBox.setEnabled(enable);
	}
	
	public void transformBasedOnValue() {
		if (boundToDocumentView) return;
		filtersComboBox.transformBasedOnValue();
		sortersComboBox.transformBasedOnValue();
		groupersComboBox.transformBasedOnValue();
	}
	public void clear() {
		if (boundToDocumentView) return;
		if (filtersComboBox.getItemCount() > 0)
			filtersComboBox.setSelectedIndex(0);
		if (sortersComboBox.getItemCount() > 0)
			sortersComboBox.setSelectedIndex(0);
		if (groupersComboBox.getItemCount() > 0)
			groupersComboBox.setSelectedIndex(0);
	}

}

