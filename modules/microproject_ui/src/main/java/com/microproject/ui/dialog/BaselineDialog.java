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
package com.microproject.ui.dialog;

import java.awt.Frame;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.function.Predicate;

import javax.swing.ButtonGroup;
import javax.swing.JComboBox;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JRadioButton;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.CellConstraints;
import com.microproject.ui.layout.FormLayout;
import com.microproject.configuration.Settings;
import com.microproject.model.snapshot.SnapshottableImpl;
import com.microproject.i18n.Messages;
import com.microproject.ui.util.FlatUiSupport;

public final class BaselineDialog extends AbstractDialog {
	private static final long serialVersionUID = 1L;
	boolean hasTasksSelected;
	boolean allowRollup;
    boolean entire = true;
	public static class Form {
		int baselineNumber = 0; // baselines start at 1
		boolean entireProject = true;
		boolean rollupToSummaryTasks;
		boolean rollupFromSubtasks;
		/**
		 * @return Returns the baselineNumber.
		 */
		public int getBaselineNumber() {
			return baselineNumber;
		}
		/**
		 * @param baselineNumber The baselineNumber to set.
		 */
		public void setBaselineNumber(int baselineNumber) {
			this.baselineNumber = baselineNumber;
		}
		/**
		 * @return Returns the entireProject.
		 */
		public boolean isEntireProject() {
			return entireProject;
		}
		/**
		 * @param entireProject The entireProject to set.
		 */
		public void setEntireProject(boolean entireProject) {
			this.entireProject = entireProject;
		}
		public boolean isRollupToSummaryTasks() { return rollupToSummaryTasks; }
		public void setRollupToSummaryTasks(boolean value) { rollupToSummaryTasks = value; }
		public boolean isRollupFromSubtasks() { return rollupFromSubtasks; }
		public void setRollupFromSubtasks(boolean value) { rollupFromSubtasks = value; }
	}
	private Form form;
	private Predicate<Form> beforeAccept;
	
	// use property utils to copy to project like struts

	JComboBox baseline;
	JRadioButton entireProject;
	JRadioButton selectedTasks;
	JCheckBox rollupToSummaryTasks;
	JCheckBox rollupFromSubtasks;
	ButtonGroup radioGroup;

	public final void setHasTasksSelected(boolean hasTasksSelected) {
		this.hasTasksSelected = hasTasksSelected;
    	selectedTasks.setEnabled(hasTasksSelected);
    	if (!hasTasksSelected) {
    		entire = true;
    	}
    		
	}
	protected boolean bind(boolean get) {
		if (form == null)
			return false;
		if (get) {
			selectedTasks.setSelected(!entire);
			entireProject.setSelected(entire);
			baseline.setSelectedIndex(form.getBaselineNumber());
			if (rollupToSummaryTasks != null) rollupToSummaryTasks.setSelected(form.isRollupToSummaryTasks());
			if (rollupFromSubtasks != null) rollupFromSubtasks.setSelected(form.isRollupFromSubtasks());
			updateRollupEnabled();
		} else {
			form.setEntireProject(entire);
			form.setBaselineNumber(baseline.getSelectedIndex());
			if (rollupToSummaryTasks != null) form.setRollupToSummaryTasks(rollupToSummaryTasks.isSelected());
			if (rollupFromSubtasks != null) form.setRollupFromSubtasks(rollupFromSubtasks.isSelected());
		}
		return true;
	}
	public static BaselineDialog getInstance(Frame owner, Form project, boolean save, boolean hasTasksSelected) {
		BaselineDialog instance = new BaselineDialog(owner, project, hasTasksSelected);
		instance.allowRollup = save;
		instance.setTitle(Messages.getString( save ? "Text.SaveBaseline" : "Text.ClearBaseline")); //$NON-NLS-1$ //$NON-NLS-2$
		instance.addDocHelp(save ? "Save_Baseline_Dialog" : "Clear_Baseline_Dialog");
		
		return instance;
	}

	private BaselineDialog(Frame owner, Form baselineForm, boolean hasTasksSelected) {
		super(owner, "", true); //$NON-NLS-1$
		this.hasTasksSelected = hasTasksSelected;
		if (baselineForm != null)
			form = baselineForm;
		else
			form = new Form();
		
	}

	// Component Creation and Initialization **********************************

	/**
	 * Creates, intializes and configures the UI components. Real applications
	 * may further bind the components to underlying models.
	 */
	protected void initControls() {
		baseline = new JComboBox(SnapshottableImpl.getSnapshotNames());

		entireProject = new JRadioButton(Messages.getString("Text.EntireProject")); //$NON-NLS-1$
		selectedTasks = new JRadioButton(Messages.getString("Text.SelectedTasks")); //$NON-NLS-1$
		if (allowRollup) {
			rollupToSummaryTasks = new JCheckBox(UsabilityStrings.text("baseline.rollupToSummaryTasks"));
			rollupFromSubtasks = new JCheckBox(UsabilityStrings.text("baseline.rollupFromSubtasks"));
		}
		
		// for some strange reason, the value of the buttons is not correct in bind at the end, so I am using a listener instead
		entireProject.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				entire = ((JRadioButton)e.getSource()).isSelected();
			}});
		selectedTasks.addActionListener(new ActionListener() {
			public void actionPerformed(ActionEvent e) {
				entire = !((JRadioButton)e.getSource()).isSelected();
				updateRollupEnabled();
			}});
		entireProject.addActionListener(e -> updateRollupEnabled());
		radioGroup = new ButtonGroup();
		radioGroup.add(entireProject);
		radioGroup.add(selectedTasks);
    	setHasTasksSelected(hasTasksSelected);

		bind(true);
	}


	// Building *************************************************************

	/**
	 * #863: the content is one bounded form, so the dialog keeps its packed size
	 * instead of showing an empty band when the user grows the window.
	 */
	@Override
	protected boolean isFixedSizeForm() {
		return true;
	}

	/**
	 * Builds the panel. Initializes and configures components first, then
	 * creates a FormLayout, configures the layout, creates a builder, sets a
	 * border, and finally adds the components.
	 * 
	 * @return the built panel
	 */

	public JComponent createContentPanel() {
		// Separating the component initialization and configuration
		// from the layout code makes both parts easier to read.
		initControls();
		FormLayout layout = new FormLayout("default, 3dlu, fill:80dlu:grow", // cols //$NON-NLS-1$
				FlatUiSupport.preferredFormRows(allowRollup ? 9 : 5)); // rows //$NON-NLS-1$

		// Create a builder that assists in adding components to the container.
		// Wrap the panel with a standardized border.
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		CellConstraints cc = new CellConstraints();
		builder.append(Messages.getString("BaselineDialog.Baseline")); //$NON-NLS-1$
		builder.append(baseline);
		builder.nextLine(2);
		builder.addSeparator(""); //$NON-NLS-1$
		builder.nextLine();
		builder.append(Messages.getString("BaselineDialog.For")); //$NON-NLS-1$
		builder.nextLine(2);
		builder.append(entireProject);
		builder.nextLine(2);
		builder.append(selectedTasks);
		if (allowRollup) {
			builder.nextLine(2);
			builder.append(rollupToSummaryTasks);
			builder.nextLine(2);
			builder.append(rollupFromSubtasks);
		}
		return builder.getPanel();
	}

	/**
	 * @return Returns the form.
	 */
	public Form getForm() {
		return form;
	}

	/** Installs a pre-accept check that can keep the chooser open when declined. */
	public void setBeforeAccept(Predicate<Form> beforeAccept) {
		this.beforeAccept = beforeAccept;
	}

	@Override
	protected boolean beforeAccept() {
		return beforeAccept == null || beforeAccept.test(form);
	}

	private void updateRollupEnabled() {
		if (rollupToSummaryTasks != null) rollupToSummaryTasks.setEnabled(!entire && hasTasksSelected);
		if (rollupFromSubtasks != null) rollupFromSubtasks.setEnabled(!entire && hasTasksSelected);
	}
	
	public Object getBean() {
		return form;
	}
}
