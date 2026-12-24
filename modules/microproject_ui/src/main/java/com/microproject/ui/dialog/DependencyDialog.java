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
import java.text.ParseException;

import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTextField;

import com.microproject.ui.layout.DefaultFormBuilder;
import com.microproject.ui.layout.CellConstraints;
import com.microproject.ui.layout.FormLayout;
import com.microproject.association.InvalidAssociationException;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.datatype.DurationFormat;
import com.microproject.field.Field;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.i18n.Messages;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.util.Alert;

/**
 *  
 */
public class DependencyDialog extends AbstractDialog {
	private static final long serialVersionUID = 1L;
	static final int NAME_WIDTH = 270;
	protected JLabel preLabel, sucLabel;
	protected JComboBox<Object> typeCombo;
	protected JTextField lagTextField;
	protected JButton removeButton = new JButton();

	Field dependencyTypeField = Configuration.getFieldFromId("Field.dependencyType");
	boolean remove=false;
	Dependency dependency;
	private Project commandProject;
	private Project loadedProject;
	private DurationDefaults loadedDurationDefaults;
	private TaskCommandGateway.DependencyEditTarget localTarget;
	private TaskCommandGateway.CrossDocumentDependencyTarget crossDocumentTarget;
	private boolean modified;
	private String renderedLag;
	private long loadedLag;
	private DependencyType.Kind loadedType;
	
	/** Asks which of several dependencies to act on; returns {@code null} when cancelled. */
	public static Dependency chooseDependency(java.awt.Component parent, java.util.List<Dependency> dependencies) {
		Object[] choices = new Object[dependencies.size()];
		for (int i = 0; i < dependencies.size(); i++) {
			Dependency dependency = dependencies.get(i);
			choices[i] = dependency.getQualifiedPredecessorName() + " → "
				+ dependency.getQualifiedSuccessorName() + " ("
				+ DependencyType.toLongString(dependency.getDependencyKind()) + ")";
		}
		Object selected = JOptionPane.showInputDialog(parent,
			Messages.getString("UnlinkDialog.SelectDependency"), Messages.getString("UnlinkDialog.Title"),
			JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]);
		if (selected == null) return null;
		for (int i = 0; i < choices.length; i++) if (choices[i].equals(selected)) return dependencies.get(i);
		return null;
	}

	public static boolean doDialog(DependencyDialog dialog, Dependency dependency, Project project) {
		dialog.commandProject = project;
		try {
			dialog.setDependency(dependency);
			return dialog.doModal();
		} finally {
			dialog.dependency = null;
			dialog.commandProject = null;
			dialog.loadedProject = null;
			dialog.loadedDurationDefaults = null;
			dialog.localTarget = null;
			dialog.crossDocumentTarget = null;
		}
	}

	public DependencyDialog(Frame frame, Dependency dependency) {
		super(frame, Messages.getString("Text.TaskDependency"), true);
		initControls();
		setDependency(dependency);
		addDocHelp("Task_Dependency_Dialog");
	}

	public void setDependency(Dependency dependency) {
		remove = false;
		modified = false;
		this.dependency = dependency;
		if (dependency.isExternal()) {
			if (dependency.isDisabled())
				setTitle(Messages.getString("Text.DisabledExternalTaskDependency"));
			else
				setTitle(Messages.getString("Text.ExternalTaskDependency"));
		} else {
			setTitle(Messages.getString("Text.TaskDependency"));
		}
		bind(true);
		
	}
	protected void initComponents() {
		if (contentPanel != null) // if already shown once
			return;
		super.initComponents();
	}
	protected void initControls() {
		preLabel = new JLabel();
		sucLabel = new JLabel();
		Object[] options = dependencyTypeField.getOptions(null);
		typeCombo = new JComboBox<>(options);
		lagTextField = new JTextField();
		bind(true);
	}
	
	public ButtonPanel createButtonPanel() {
		AbstractAction action = new AbstractAction(Messages.getString("Text.Remove")) {
			public void actionPerformed(ActionEvent e) {
				delete();
			}
		};
		removeButton.setAction(action);
		removeButton.setEnabled(!isReadOnly());
		createOkCancelButtons();
		ButtonPanel buttonPanel = new ButtonPanel();
		buttonPanel.addButton(removeButton);
		buttonPanel.addButton(ok);
		buttonPanel.addButton(cancel);
		buttonPanel.add(getHelpButton());
		return buttonPanel;
	}   	

	public JComponent createContentPanel() {
		// Separating the component initialization and configuration
		// from the layout code makes both parts easier to read.
		initControls();
		FormLayout layout = new FormLayout(
			"pref,3dlu,90dlu,12dlu,pref,3dlu,60dlu", // cols; type and lag share a row, the names span both
				FlatUiSupport.preferredFormRows(8)); // rows

		// Create a builder that assists in adding components to the container.
		// Wrap the panel with a standardized border.
		DefaultFormBuilder builder = new DefaultFormBuilder(layout);
		builder.setDefaultDialogBorder();
		CellConstraints cc = new CellConstraints();
		builder.append(Messages.format("Format.label", Messages.getString("Text.DependencyPredecessor")));
		builder.add(preLabel,cc.xyw(builder.getColumn(), builder
				.getRow(), 5)); 
		builder.nextLine(2);
		builder.append(Messages.format("Format.label", Messages.getString("Text.DependencySuccessor")));
		builder.add(sucLabel,cc.xyw(builder.getColumn(), builder
				.getRow(), 5)); 
		
		builder.nextLine(2);
		builder.append(Messages.format("Format.label", Messages.getString("Text.Type")), typeCombo);

		builder.append(Messages.format("Format.label", Messages.getString("Text.Lag")), lagTextField);

		return builder.getPanel();
	}

	void delete() {
		if (!removeDependency())
			return;
		remove = true;
		setDialogResult(JOptionPane.OK_OPTION);
		setVisible(false);
	}

	protected boolean bind(boolean get) {
		if (dependency == null)
			return false;
		if (get) {
			loadedProject = commandProject == null ? ((Task) dependency.getPredecessor()).getProject() : commandProject;
			crossDocumentTarget = TaskCommandGateway.captureCrossDocumentDependency(loadedProject, dependency);
			FlatUiSupport.setWrappedText(preLabel, crossDocumentTarget == null ? dependency.getQualifiedPredecessorName() : crossDocumentTarget.predecessorLabel(), NAME_WIDTH);
			FlatUiSupport.setWrappedText(sucLabel, crossDocumentTarget == null ? dependency.getQualifiedSuccessorName() : crossDocumentTarget.successorLabel(), NAME_WIDTH);
			boolean localAtOpen = crossDocumentTarget == null && !dependency.isExternal() && TaskCommandGateway.hasLocalDependencyOwner(loadedProject,
				(Task) dependency.getPredecessor(), (Task) dependency.getSuccessor());
			localTarget = localAtOpen ? TaskCommandGateway.DependencyEditTarget.capture(dependency) : null;
			loadedDurationDefaults = crossDocumentTarget == null
				? (localAtOpen ? loadedProject : ((Task) dependency.getPredecessor()).getProject()).getDurationDefaults()
				: crossDocumentTarget.durationDefaults();
			loadedLag = crossDocumentTarget == null ? dependency.getLag() : crossDocumentTarget.lag();
			loadedType = crossDocumentTarget == null ? dependency.getDependencyKind() : crossDocumentTarget.type();
			typeCombo.setSelectedItem(DependencyType.mapValueToString(loadedType.code()));
			renderedLag = DurationFormat.getProjectInstance().format(new Duration(loadedLag), loadedDurationDefaults);
			lagTextField.setText(renderedLag);
			boolean readOnly = isReadOnly();
			boolean fieldsReadOnly = readOnly || (crossDocumentTarget != null && crossDocumentTarget.isDisabled());
			typeCombo.setEnabled(!fieldsReadOnly);
			lagTextField.setEnabled(!fieldsReadOnly);
			removeButton.setEnabled(!readOnly);
		} else {
			if ((isReadOnly() || (crossDocumentTarget != null && crossDocumentTarget.isDisabled()))
					&& lagTextField.getText().trim().equals(renderedLag)
					&& java.util.Objects.equals(typeCombo.getSelectedItem(), DependencyType.mapValueToString(loadedType.code())))
				return true; // Viewing a read-only link may still be closed with OK.
			try {
				String text = lagTextField.getText().trim();
				long lag = renderedLag.equals(text) ? loadedLag : parseLag(text);
				var type = DependencyType.Kind.fromCode(((Number) DependencyType.mapStringToValue(typeCombo.getSelectedItem().toString())).intValue());
				if (localTarget != null) {
					modified = TaskCommandGateway.applyLocalDependencyProperties(
						loadedProject, localTarget, type, lag, false, this);
				} else if (crossDocumentTarget != null) {
					modified = TaskCommandGateway.applyCrossDocumentDependencyProperties(
						crossDocumentTarget, type, lag, false, this);
				} else {
					modified = dependency.getLag() != lag || dependency.getDependencyKind() != type;
					DependencyService.getInstance().setFields(dependency, lag, type, this);
				}
			} catch (ParseException e) {
				Alert.warn(Messages.getString("Message.invalidDuration"),this);
				return false;
			} catch (InvalidAssociationException e) {
				Alert.warn(e.getMessage(),this);
				return false;
			}
		}
		return true;
	}

	boolean removeDependency() {
		try {
			if (localTarget != null) {
				modified = TaskCommandGateway.applyLocalDependencyProperties(
					loadedProject, localTarget, loadedType, loadedLag, true, this);
			} else if (crossDocumentTarget != null) {
				modified = TaskCommandGateway.applyCrossDocumentDependencyProperties(
					crossDocumentTarget, loadedType, loadedLag, true, this);
			} else {
				DependencyService.getInstance().remove(dependency, this, true);
				modified = true;
			}
			return true;
		} catch (InvalidAssociationException refused) {
			Alert.warn(refused.getMessage(), this);
			return false;
		}
	}

	boolean didModifyDependency() {
		return modified;
	}

	private long parseLag(String text) throws ParseException {
		java.text.ParsePosition position = new java.text.ParsePosition(0);
		Duration duration = (Duration) ((DurationFormat) DurationFormat.getSignedInstance())
			.parseObject(text, position, loadedDurationDefaults);
		if (duration == null || position.getIndex() != text.length())
			throw new ParseException(text, Math.max(0, position.getErrorIndex()));
		return duration.getEncodedMillis();
	}

	private boolean isReadOnly() {
		return dependency != null && (localTarget != null ? loadedProject.isReadOnly()
			: crossDocumentTarget != null ? crossDocumentTarget.isReadOnly()
			: ((Task) dependency.getPredecessor()).getProject().isReadOnly());
	}

	/**
	 * @return Returns the remove.
	 */
	public boolean isRemove() {
		return remove;
	}
}
