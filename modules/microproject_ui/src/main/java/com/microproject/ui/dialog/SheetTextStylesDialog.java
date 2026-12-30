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

import java.awt.BorderLayout;
import java.awt.Frame;
import java.awt.FlowLayout;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

import com.microproject.configuration.Configuration;
import com.microproject.i18n.Messages;
import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.format.SheetTextStyleCategory;
import com.microproject.model.format.SheetTextStyles;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.field.FieldContext;
import com.microproject.ui.dialog.util.ComponentFactory;
import com.microproject.ui.dialog.util.FieldComponentMap;

/**
 * Microsoft Project "Text Styles" dialog for sheet and Gantt views.
 * The upper combo chooses the category; the existing task font panel edits the selected format.
 */
public final class SheetTextStylesDialog extends AbstractDialog {
	private static final long serialVersionUID = 1L;

	private final SheetTextStylesDialogModel model;
	private final Task prototype = new NormalTask();
	private final FieldComponentMap fields = new FieldComponentMap(prototype, detachedEditContext());
	private final TaskTextStylePanel panel;
	private final JComboBox<SheetTextStyleCategory> categoryBox;

	private static FieldContext detachedEditContext() {
		FieldContext context = new FieldContext();
		context.setNoUpdate(true);
		return context;
	}

	public SheetTextStylesDialog(Frame owner, Project project, List<SheetTextStyleCategory> categories,
			Runnable barLabelChooser, Runnable stylesChanged) {
		super(owner, Messages.getString("SheetTextStyles.Dialog.title"), true);
		this.model = new SheetTextStylesDialogModel(project, categories, barLabelChooser, stylesChanged);
		this.panel = new TaskTextStylePanel(owner, fields, prototype);
		this.categoryBox = new JComboBox<>(model.categories().toArray(SheetTextStyleCategory[]::new));
		this.categoryBox.setName("sheet-text-styles-category");
		this.categoryBox.addActionListener(event -> selectCategory((SheetTextStyleCategory) categoryBox.getSelectedItem()));
		selectCategory(model.categories().get(0));
	}

	/** Task-sheet categories, in the Microsoft Project order, plus row and column titles. */
	public static List<SheetTextStyleCategory> taskCategories() {
		return SheetTextStylesDialogModel.taskCategories();
	}

	/** Resource-sheet categories plus row and column titles. */
	public static List<SheetTextStyleCategory> resourceCategories() {
		return SheetTextStylesDialogModel.resourceCategories();
	}

	/** Switches category, keeping the format edited for the previous one. */
	public void selectCategory(SheetTextStyleCategory category) {
		if (category == null || !model.categories().contains(category))
			return;
		model.selectCategory(category, formatFromPanel());
		applyToPanel(model.currentFormat());
	}

	/** Opens the existing Gantt bar-label chooser from inside this dialog. */
	public void showBarLabels() {
		if (model.barLabelChooser() != null)
			model.barLabelChooser().run();
	}

	@Override
	protected boolean initialOkEnabledState() {
		return !model.isReadOnly();
	}

	@Override
	public JComponent createContentPanel() {
		JPanel content = new JPanel(new BorderLayout());
		JPanel choice = new JPanel(new FlowLayout(FlowLayout.LEADING));
		choice.add(new JLabel(Messages.getString("SheetTextStyles.Item")));
		choice.add(categoryBox);
		content.add(choice, BorderLayout.NORTH);
		JPanel center = new JPanel(new BorderLayout());
		center.add(panel.component(), BorderLayout.CENTER);
		JButton barLabels = new JButton(Messages.getString("SheetTextStyles.BarLabel"));
		barLabels.setName("sheet-text-styles-bar-label");
		barLabels.addActionListener(event -> showBarLabels());
		center.add(barLabels, BorderLayout.SOUTH);
		content.add(center, BorderLayout.CENTER);
		return content;
	}

	@Override
	public ButtonPanel createButtonPanel() {
		ButtonPanel buttons = super.createButtonPanel();
		if (ok != null)
			ok.setName("sheet-text-styles-ok");
		if (cancel != null)
			cancel.setName("sheet-text-styles-cancel");
		return buttons;
	}

	@Override
	protected boolean bind(boolean get) {
		if (!get)
			model.storeCurrent(formatFromPanel());
		return true;
	}

	@Override
	protected boolean beforeAccept() {
		if (model.isReadOnly())
			return false;
		model.commit();
		return true;
	}

	// --- panel <-> SheetTextFormat conversion, kept in one place ---

	private void applyToPanel(SheetTextFormat format) {
		prototype.setFontFamily(format == null ? null : format.family());
		prototype.setFontSize(format == null ? 0 : format.size());
		prototype.setFontBold(format != null && format.bold());
		prototype.setFontItalic(format != null && format.italic());
		prototype.setFontStrikethrough(format != null && format.strikethrough());
		prototype.setFontColor(format == null ? null : format.color());
		setValue("Field.fontFamily", prototype.getFontFamily());
		setValue("Field.fontSize", Integer.valueOf(prototype.getFontSize()));
		setValue("Field.fontBold", Boolean.valueOf(prototype.isFontBold()));
		setValue("Field.fontItalic", Boolean.valueOf(prototype.isFontItalic()));
		setValue("Field.fontStrikethrough", Boolean.valueOf(prototype.isFontStrikethrough()));
		panel.refresh(prototype);
	}

	private SheetTextFormat formatFromPanel() {
		SheetTextStyleCategory category = model.current();
		SheetTextFormat previous = category == null ? null : model.formatFor(category);
		// Underline and background have no control in the shared panel; keep their previous values.
		return new SheetTextFormat(text("Field.fontFamily"), number("Field.fontSize"), panel.fontColor(),
			bool("Field.fontBold"), bool("Field.fontItalic"), bool("Field.fontStrikethrough"),
			previous != null && previous.underline(), previous == null ? null : previous.background());
	}

	private void setValue(String fieldId, Object value) {
		ComponentFactory.setValueOfComponent(fields.getComponent(fieldId, 0), value, model.isReadOnly());
	}

	private String text(String fieldId) {
		Object value = ComponentFactory.getValueFromComponent(fields.getComponent(fieldId, 0),
			Configuration.getFieldFromId(fieldId));
		return value == null || value.toString().isBlank() ? null : value.toString();
	}

	private int number(String fieldId) {
		Object value = ComponentFactory.getValueFromComponent(fields.getComponent(fieldId, 0),
			Configuration.getFieldFromId(fieldId));
		return value instanceof Number number ? number.intValue() : 0;
	}

	private boolean bool(String fieldId) {
		return Boolean.TRUE.equals(ComponentFactory.getValueFromComponent(fields.getComponent(fieldId, 0),
			Configuration.getFieldFromId(fieldId)));
	}
}
