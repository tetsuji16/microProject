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
package com.microproject.ui.dialog.util;

import java.awt.Component;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.text.DateFormat;
import java.util.Date;
import java.util.logging.Logger;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;

import com.microproject.ui.dialog.FieldDialog;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.view.spreadsheet.editor.SpinEditor;
import com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport;
import com.microproject.datatype.Hyperlink;
import com.microproject.field.Field;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.field.ObjectRef;
import com.microproject.field.Range;
import com.microproject.field.StaticSelect;
import com.microproject.model.task.AccessControlPolicy;
import com.microproject.model.task.Project;
import com.microproject.i18n.Messages;
import com.microproject.util.Alert;
import com.microproject.util.ClassUtils;
import com.microproject.util.DateTime;
import com.microproject.ui.util.DateFieldSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.TextEntryShortcuts;
import com.microproject.util.MathUtils;

/**
 *
 */
public class ComponentFactory {
	private static final String DIRTY_GENERATION_PROPERTY = ComponentFactory.class.getName() + ".dirtyGeneration";
	private static final String DEFERRED_REFRESH_PROPERTY = ComponentFactory.class.getName() + ".imeDeferredRefresh";
	public static final int READ_ONLY = 1;
	public static final int SOMETIMES_READ_ONLY = 2;
	
	private static double MAX_VALUE = 60000000.0; 
	private static final Logger logger = Logger.getLogger(ComponentFactory.class.getName());
	
	private static FieldContext context = null;
	

	private static JComponent getFieldComponent(JComponent component) {
		if (component instanceof JScrollPane scrollPane)
			component = (JComponent) scrollPane.getViewport().getComponent(0);
		return component;
	}
	

	static JTextField getSpinnerTextField(JSpinner spinner) {
		return ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
	}
	
	public static Object getValueFromComponent(JComponent component, Field field) {
		component = getFieldComponent(component);

		if (component instanceof JTextField) 
			return ((JTextField)component).getText();
		else if (component instanceof JTextArea)
			return ((JTextArea)component).getText();
		else if (component instanceof JCheckBox) 
			return Boolean.valueOf(((JCheckBox)component).isSelected());
		else if (component instanceof ExtDateField) { 
			return ((ExtDateField)component).getDateValue();
		}
		else if (component instanceof JComboBox) 
			return ((JComboBox)component).getSelectedItem();
		else if (component instanceof JSpinner) {
			return SpinEditor.getValue((JSpinner)component,field);
		}
		return null;
	}
	
	static void  markComponentAsUnmodified(JComponent component) {
		JComponent verified = verifiedComponent(component);
		component.putClientProperty(DIRTY_GENERATION_PROPERTY, Integer.valueOf(dirtyGeneration(component) + 1));
		if (verified != component)
			verified.putClientProperty(DIRTY_GENERATION_PROPERTY, Integer.valueOf(dirtyGeneration(verified) + 1));
		component.setForeground(ThemeColor.of(FlatUiSupport::infoForeground));
		verified.setForeground(ThemeColor.of(FlatUiSupport::infoForeground));
	}

	private static int dirtyGeneration(JComponent component) {
		Object generation = component.getClientProperty(DIRTY_GENERATION_PROPERTY);
		return generation instanceof Integer ? ((Integer) generation).intValue() : 0;
	}

	/** Refreshes the view of a dialog's private text draft, without posting a focus edit. */
	public static void restoreDraftText(JComponent component,String text) {
		var field=getFieldComponent(component);
		if (!(field instanceof javax.swing.text.JTextComponent input) || ImeTextInputSupport.isCompositionActive(input)) return;
		var verifier=input.getInputVerifier() instanceof FieldVerifier v ? v : null;
		if(verifier!=null) verifier.setUpdating(true);
		try {
			if (!java.util.Objects.equals(input.getText(),text)) setValueOfComponent(component,text,false);
			if(verifier!=null) verifier.setValue(text);
		} finally { if(verifier!=null) verifier.setUpdating(false); }
	}
	/** Captures text being typed over a value, to put both back after the dialog is refreshed (#2492).
	 *  Null when the component is not a text field or holds no typing. */
	public static Runnable keepTypedText(JComponent component) {
		var field=getFieldComponent(component);
		if (!(field instanceof javax.swing.text.JTextComponent input) || !(input.getInputVerifier() instanceof FieldVerifier verifier)
				|| ImeTextInputSupport.isCompositionActive(input))
			return null;
		String typed=input.getText();
		Object typedOver=verifier.value;
		if (java.util.Objects.equals(java.util.Objects.toString(typedOver,""),typed)) return null;
		return () -> {
			if (ImeTextInputSupport.isCompositionActive(input)) return;
			verifier.setUpdating(true);
			try {
				if (!typed.equals(input.getText())) FixedSizeFilter.showStoredValue(input, typed);
				// Keep the value it was typed over, so a change of the same field elsewhere is still a conflict.
				verifier.setValue(typedOver);
			} finally { verifier.setUpdating(false); }
		};
	}
	public static void setValueOfComponent(JComponent component, Object value, boolean readOnly) {
		boolean isMultipleValues = ClassUtils.isMultipleValue(value);
		component = getFieldComponent(component);
		if (component instanceof JTextField textField) {
			FixedSizeFilter.showStoredValue(textField, value == null || isMultipleValues ? "" : value.toString());
			if (textField instanceof ValueTextField valueField) valueField.showStart();
		}
		else if (component instanceof JTextArea) 
			((JTextArea)component).setText((value==null)?"":(isMultipleValues ? "" : value.toString()));
		else if (component instanceof JCheckBox) 
			((JCheckBox)component).setSelected(value == null ? false : ((Boolean)value).booleanValue());
		else if (component instanceof ExtDateField) {
			if (DateTime.getZeroDate().equals(value))
				value = null;
			((ExtDateField)component).setValue((value==null)?null:value);
		} else if (component instanceof TaskCalendarCombo calendars)
			calendars.refresh(value);
		else if (component instanceof JComboBox)
			((JComboBox)component).setSelectedItem(value);
		else if (component instanceof JSpinner&&value!=null) {
			((JSpinner)component).setValue(value);
			if (isMultipleValues) { // set editor to empty.  Unfortunately, this disables the spinner
				getSpinnerTextField((JSpinner)component).setText("");
			} else {
				// Keep the spinner editor in sync with the converted value until the escape-key restore path is fixed.
			}
		} else if (component instanceof LinkLabel) {
			((LinkLabel)component).setHyperlink((Hyperlink) value);
			
		}else if (component instanceof JLabel) {
			((JLabel)component).setText(value == null ? "" : value.toString());
		} else if (component instanceof LookupField) {
			((LookupField)component).setText(value == null ? "" : value.toString());
			
		}
		
		// A plain label is a value to read, not a control that is switched off: it keeps the normal text color.
		component.setEnabled(!readOnly || component.getClass() == JLabel.class);
		markComponentAsUnmodified(component);
	}
	
	/**
	 * 
	 */
	public ComponentFactory() {
		super();
	}

	// The task's current calendar may not be a global option. Keep its object,
	// not its display name, even when another definition has the same name.
	private static final class TaskCalendarCombo extends JComboBox<Object> {
		private final Field field;
		private final java.util.function.Supplier<Object> target;
		private WorkingCalendar local;

		TaskCalendarCombo(Field field, java.util.function.Supplier<Object> target) {
			this.field = field;
			this.target = target;
			setRenderer(new javax.swing.DefaultListCellRenderer() {
				@Override public Component getListCellRendererComponent(javax.swing.JList<?> list,
						Object item, int index, boolean selected, boolean focus) {
					super.getListCellRendererComponent(list, item, index, selected, focus);
					if (item instanceof WorkingCalendar calendar)
						setText(calendar == local ? CalendarLabels.withUid(calendar) : CalendarLabels.label(calendar, CalendarLabels.items(list)));
					return this;
				}
			});
		}

		void refresh(Object current) {
			FieldVerifier verifier = getInputVerifier() instanceof FieldVerifier v ? v : null;
			boolean updating = verifier != null && verifier.isUpdating();
			if (verifier != null) verifier.setUpdating(true);
			try {
				var model = new DefaultComboBoxModel<Object>(field.getOptions(target.get()));
				local = current instanceof WorkingCalendar calendar && model.getIndexOf(calendar) < 0
					? calendar : null;
				if (local != null) model.addElement(local);
				model.setSelectedItem(current);
				setModel(model);
			} finally {
				if (verifier != null) verifier.setUpdating(updating);
			}
		}
	}

	/** The object whose document supplies the choices of a list. A control can be bound to another object later. */
	private static Object choiceTarget(ObjectRef objectRef) {
		if (objectRef.getObject() != null || objectRef.getCollection() == null || objectRef.getCollection().isEmpty())
			return objectRef.getObject();
		return objectRef.getCollection().iterator().next();
	}

	private static JComponent componentFor(final Field field, Object value, boolean readOnly, ObjectRef objectRef) {
		JComponent component = null;
		Range range = field.getRange();
		JTextComponent text = null;
		if (value instanceof Boolean) {
			component = new JCheckBox(field.getName(), ((Boolean)value).booleanValue());
		} else if (readOnly) {
			if (field.isHyperlink())
				component = new LinkLabel((Hyperlink)value);
			else
				component = new JLabel();
			
		} else if (field.isDate()) {
			ExtDateField d = createDateField(field);
			d.getFormattedTextField().addActionListener(new FieldVerifier.VerifierListener());
			component = d;
			text = (JTextComponent) verifiedComponent(component);
		} else if (field.getLookupTypes() != null) {
			component = new LookupField(null);
		} else if (field.hasOptions()) {
			final JComboBox<Object> combo = "Field.taskCalendar".equals(field.getId())
				? new TaskCalendarCombo(field, () -> choiceTarget(objectRef))
				: new JComboBox<>(java.util.Objects.requireNonNullElse(field.getOptions(choiceTarget(objectRef)), new Object[0]));
			
			if (field.hasDynamicSelect() && !(combo instanceof TaskCalendarCombo)) CalendarLabels.install(combo);
			combo.addActionListener(new FieldVerifier.VerifierListener());
			component = combo;
			// if the combo can change dynamically, need to rebuild the combo dynamically
			if (field.isDynamicOptions()) {
				combo.getComponent(0).addMouseListener(new MouseListener() {

					public void mouseClicked(MouseEvent arg0) {
					}

					public void mouseEntered(MouseEvent arg0) {
					}

					public void mouseExited(MouseEvent arg0) {
					}

					public void mousePressed(MouseEvent arg0) {
						if (combo instanceof TaskCalendarCombo calendars)
							calendars.refresh(calendars.getSelectedItem());
						else combo.setModel(new DefaultComboBoxModel<>(field.getOptions(choiceTarget(objectRef))));
						combo.showPopup();
					}

					public void mouseReleased(MouseEvent arg0) {
					}});
				
			}
			
		} else if (range != null) {
			component = SpinEditor.getJSpinnerInstance(field,((Number)value).doubleValue(),false);
			final JSpinner spinner = (JSpinner)component;
			text = getSpinnerTextField(spinner);
			final JTextComponent t = text;
			((JSpinner)component).addChangeListener(new ChangeListener() {

				public void stateChanged(ChangeEvent arg0) {
					FieldVerifier v = (FieldVerifier)t.getInputVerifier();
					boolean same = true;
					if (v != null) {
						Number spinnerValue = (Number) spinner.getValue();
						if (spinnerValue == null)
							return;
						double spin = MathUtils.roundToDecentPrecision(spinnerValue.doubleValue());
						if (v == null || v.getValue() == null)
							same = false;
						else 
							same = spin == ((Number)v.getValue()).doubleValue();
					}
					t.setForeground(same ? ThemeColor.of(FlatUiSupport::infoForeground) : ThemeColor.of(FlatUiSupport::accentColor));
				}});
		} else {
			if (field.isMemo()) {
				JTextArea memo = new JTextArea();
				memo.setLineWrap(true);
				memo.setWrapStyleWord(true);
				TextEntryShortcuts.keepTaskCommandKeys(memo);
				text = memo;
				component = new JScrollPane(text);
			} else {
				text = new ValueTextField();
				FixedSizeFilter.install(text, field.getTextWidth(null, null));

				component = text;
			}
		}
		if (!(component instanceof JCheckBox))
			setValueOfComponent(component,value,readOnly);
		if (text != null) installTextStateTracker(text);
		// Addresses read left to right in every language.
		if (field.isHyperlink()) com.microproject.ui.util.LocaleOrientation.keepLeftToRight(component);
		return component;
		
	}

	/** Keep Swing's formatter-specific Escape reset and its enablement. Only this
	 * explicit reset discards the typed-input intent, not retyping the same text. */
	private static void trackFormattedReset(JTextComponent text) {
		if (!(text instanceof JFormattedTextField)) return;
		// Decorate the formatter's existing action, not any keyboard binding.
		// The field/UI delegate retains ownership of its input map and AbstractDialog
		// retains ownership of generic dialog Escape/F1.
		String resetKey = "reset-field-edit";
		javax.swing.Action reset = text.getActionMap().get(resetKey);
		if (reset == null) return;
		text.getActionMap().put(resetKey, new javax.swing.AbstractAction() {
			@Override public boolean isEnabled() { return reset.isEnabled(); }
			@Override public void actionPerformed(java.awt.event.ActionEvent event) {
				if (ImeTextInputSupport.isCompositionActive(text)) return;
				reset.actionPerformed(event);
				if (text.getInputVerifier() instanceof FieldVerifier verifier) {
					verifier.discardTypedText();
					markComponentAsUnmodified(text);
				}
			}
		});
	}

	static void installTextStateTracker(JTextComponent trackedText) {
		trackFormattedReset(trackedText);
		class FieldStateTracker {
			void markDirtyIfCommitted(int expectedGeneration) {
				if (dirtyGeneration(trackedText) != expectedGeneration) return;
				if (ImeTextInputSupport.isCompositionActive(trackedText)) return;
				FieldDialog parentFieldDialog = getParentFieldDialog(trackedText);
				if (trackedText.getInputVerifier() instanceof FieldVerifier verifier && !verifier.hasUnappliedText(trackedText)) {
					// A cancelled preedit is not a dirty edit; retire only this field's marker.
					if (parentFieldDialog != null) parentFieldDialog.clearDirtyComponent(trackedText);
					markComponentAsUnmodified(trackedText);
					var deferred = trackedText.getClientProperty(DEFERRED_REFRESH_PROPERTY);
					trackedText.putClientProperty(DEFERRED_REFRESH_PROPERTY, null);
					if (deferred instanceof Runnable refresh) refresh.run();
					return;
				}
				// A confirmed draft must retain its original verifier baseline, not be overwritten.
				trackedText.putClientProperty(DEFERRED_REFRESH_PROPERTY, null);
				trackedText.setForeground(ThemeColor.of(FlatUiSupport::accentColor));
				if (parentFieldDialog != null) parentFieldDialog.setDirtyComponent(trackedText);
			}
		}
		FieldStateTracker stateTracker = new FieldStateTracker();
		ImeTextInputSupport.trackComposition(trackedText);
		trackedText.addPropertyChangeListener(ImeTextInputSupport.COMPOSITION_PROPERTY, event -> {
			if (Boolean.FALSE.equals(event.getNewValue())) {
				int expectedGeneration = dirtyGeneration(trackedText);
				SwingUtilities.invokeLater(() -> stateTracker.markDirtyIfCommitted(expectedGeneration));
			}
		});
		trackedText.addInputMethodListener(new InputMethodListener() {
			@Override public void inputMethodTextChanged(InputMethodEvent event) {
				if (event.getCommittedCharacterCount() > 0 && !ImeTextInputSupport.isComposing(event)) {
					int expectedGeneration = dirtyGeneration(trackedText);
					SwingUtilities.invokeLater(() -> stateTracker.markDirtyIfCommitted(expectedGeneration));
				}
			}
			@Override public void caretPositionChanged(InputMethodEvent event) { }
		});
		trackedText.getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent event) { deferUpdate(); }
			@Override public void removeUpdate(DocumentEvent event) { deferUpdate(); }
			@Override public void changedUpdate(DocumentEvent event) { deferUpdate(); }
			private void deferUpdate() {
				if (trackedText.getInputVerifier() instanceof FieldVerifier verifier)
					verifier.textChanged(java.awt.EventQueue.getCurrentEvent());
				int expectedGeneration = dirtyGeneration(trackedText);
				SwingUtilities.invokeLater(() -> stateTracker.markDirtyIfCommitted(expectedGeneration));
			}
		});
	}
	
	public static FieldDialog getParentFieldDialog(Component c) {
		while (c != null && !(c instanceof FieldDialog))
			c = c.getParent();
		return (FieldDialog) c;
	}
	public static Object getFieldValue(Field field,ObjectRef objectRef) {
		if (field.hasOptions() )
			return field.getText(objectRef,context);
		Object value = field.getValue(objectRef,context);
		if (value != null && field.isDate()) {
			value = new Date(DateTime.dayFloor(((Date)value).getTime()));
		}
		return value;
		
	}

	public static void updateValueOfComponent(JComponent component, Field field, ObjectRef objectRef) {
		JComponent verified = verifiedComponent(component);
		if (ImeTextInputSupport.hasComposition(component)) {
			// Same-owner refreshes must not overwrite Swing's composed document text or
			// the verifier's original baseline. Only a clean settlement may apply the refresh.
			Object owner = objectRef.getObject(), node = objectRef.getNode(), factory = objectRef.getDataFactory();
			var members = objectRef.getCollection() == null ? null : new java.util.ArrayList<>(objectRef.getCollection());
			verified.putClientProperty(DEFERRED_REFRESH_PROPERTY, (Runnable) () -> {
				if (owner == objectRef.getObject() && node == objectRef.getNode() && factory == objectRef.getDataFactory()
						&& sameMembers(members, objectRef.getCollection()))
					updateValueOfComponent(component, field, objectRef);
			});
			return;
		}
		verified.putClientProperty(DEFERRED_REFRESH_PROPERTY, null);
		Object value;
		boolean readOnly = component instanceof JLabel || field.isReadOnly(objectRef,context);
		// This is ugly
		if (component instanceof LinkLabel) {
			value = field.getValue(objectRef,context);
		} else if (component instanceof LookupField) {
			value = field.getValue(objectRef,context);
		} else if (component instanceof JLabel) {
			value = field.getText(objectRef,context);
		} else if (field.hasOptions() && field.getSelect() instanceof StaticSelect) {
			value = field.getText(objectRef,context);
			if (value instanceof String && ((String)value).length() == 0)
				value = null;
		} else if (field.isDuration() || field.isRate()) {
			value = field.getText(objectRef,context);
		} else {
			value = field.getValue(objectRef,context);
		}
		if ("Field.finishDate".equals(field.getId()) && component instanceof ExtDateField dateField
				&& objectRef.getObject() instanceof com.microproject.model.task.Project project
				&& !com.microproject.options.CalendarOption.getInstance().isShowTimeInDates()
				&& project.getCivilFinishDay() != null) {
			var zone = dateField.getDateFormat().getTimeZone().toZoneId();
			value = Date.from(project.getCivilFinishDay().day().atStartOfDay(zone).toInstant());
		}
		if (!readOnly && field.isDate() && value != null) {
			if (!(value instanceof Date)) {
				logger.warning("bad date");
				value = field.getValue(objectRef,context);
				return;
			}
		}

		JComponent verifiedComponent = verifiedComponent(component);
		FieldVerifier verifier = (FieldVerifier) verifiedComponent.getInputVerifier();
		if (verifier != null)
			verifier.setUpdating(true);
		setValueOfComponent(component,value,readOnly);
		
		// Need to update cached value of field verifier also
		if (verifier != null) {
			verifier.setValue(value);
			verifier.setUpdating(false);
		}
		markComponentAsUnmodified(component);
	}
	
	private static boolean sameMembers(java.util.Collection<?> expected, java.util.Collection<?> actual) {
		if (expected == null || actual == null) return expected == actual;
		if (expected.size() != actual.size()) return false;
		var a = expected.iterator();
		var b = actual.iterator();
		while (a.hasNext()) if (a.next() != b.next()) return false;
		return true;
	}

	/** Explicit owner change retires the old text's pending cancellation and refresh. */
	static void discardCompositionForRebind(JComponent component) {
		verifiedComponent(component).putClientProperty(DEFERRED_REFRESH_PROPERTY, null);
		ImeTextInputSupport.clearComposition(component);
		markComponentAsUnmodified(component);
	}

	static JComponent verifiedComponent(JComponent component) {
		if (component instanceof ExtDateField) { // The editor component is what we want
			return (JComponent) ((ExtDateField)component).getFormattedTextField();
		} else if (component instanceof JSpinner) { // spinners are strange.  See http://mindprod.com/jgloss/focus.html
			return getSpinnerTextField((JSpinner)component);
		} else if (component instanceof LookupField) {
			return ((LookupField)component).getDisplay();
		} else {
			return component; // for normal fields, the component itself is verified
		}
	}

	/**
	 * Use java 1.4s InputVerifier class to check value on focus loss
	 * @param component
	 * @param verifier
	 */
	private static void setVerifier(JComponent component, FieldVerifier verifier) {
		component = getFieldComponent(component);
		JComponent verifiedComponent = verifiedComponent(component);
		verifiedComponent.setInputVerifier(verifier);
	}
	
	/** Get the componenet to use for the field
	 * 
	 * @param field
	 * @param objectRef
	 * @param flag can be READ_ONLY to force the field as a label, or SOMETIMES_READ_ONLY, in which case the component will
	 * not be a label even if the field is read only.  value can also be 0 for default case
	 * @return
	 */
	public static JComponent componentFor(Field field, ObjectRef objectRef, int flag) {
		return componentFor(field, objectRef, flag, null);
	}

	/** Creates field controls with a context dedicated to their local edit lifecycle. */
	public static JComponent componentFor(Field field, ObjectRef objectRef, int flag, FieldContext editContext) {
		Object value = "Field.taskCalendar".equals(field.getId()) ? field.getValue(objectRef, context)
			: getFieldValue(field,objectRef);
		
		boolean readOnly = (flag & READ_ONLY) != 0;
		boolean sometimesReadOnly = (flag & SOMETIMES_READ_ONLY) != 0;
		boolean fieldReadOnly = field.isReadOnly(objectRef,context);
		readOnly |= fieldReadOnly;
		if (sometimesReadOnly)
			readOnly = false;
		JComponent component = componentFor(field,value,readOnly, objectRef);
		if (!readOnly) {
			if (component instanceof JCheckBox) { //checkboxes update immediately on clicking
				((JCheckBox)component).addActionListener(new FieldChangeListener(field,objectRef,editContext));
			} else {
				// Keep the access-control verifier on the combo box path so the public/restricted transition stays enforced.
				if (isAccessControlPolicyField(field)){
					component.setInputVerifier(new FieldVerifier(field,objectRef, getValueFromComponent(component, field)){
						public boolean verify(JComponent component) {
							final JComboBox<?> c=(JComboBox<?>)component;
							Object  newValue = ComponentFactory.getValueFromComponent(component, field);
							Object publicValue=c.getItemAt(AccessControlPolicy.Kind.PUBLIC.code());
							if (newValue != value){
								Integer oldValue=(Integer)field.getValue(objectRef, context);
								try {
									if (AccessControlPolicy.Kind.fromCodeOrNull(oldValue) == AccessControlPolicy.Kind.RESTRICTED&&publicValue.equals(newValue)){
										if(Alert.okCancel(Messages.getString("Text.resetRoles"))){
											Project project=(Project)objectRef.getObject();
											project.resetRoles(true);
											field.setValue(objectRef,source,newValue,editContext == null ? context : editContext);
											return true;
										}else{
											c.setSelectedIndex(oldValue);
											return false;
										}
					}else field.setValue(objectRef,source,newValue,editContext == null ? context : editContext);
								} catch (FieldParseException e) {//never happen
								}
							}
							return true;
						}
						public boolean shouldYieldFocus(JComponent component) {
							return true;
						}

					});
				}
				else setVerifier(component,new FieldVerifier(field,objectRef, getValueFromComponent(component, field), editContext));
			}
		} else {
			if (component instanceof JLabel) {
				((JLabel)component).setText(field.getText(objectRef,context));
			}
		}
		// if field may be read only, set its status based on field read only
		if (sometimesReadOnly && fieldReadOnly)
			component.setEnabled(false);
		return component;
	}

	private static boolean isAccessControlPolicyField(Field field) {
		return "Field.accessControlPolicy".equals(field.getId());
	}
	public static ExtDateField createDateField() {
		return createDateField(null);
	}
	public static ExtDateField createDateField(Field field) {
    	DateFormat format = DateFieldSupport.dateFormatFor(field);
	    ExtDateField df = new ExtDateField(format);
	    df.getFormattedTextField().addPropertyChangeListener(new PropertyChangeListener() {

			public void propertyChange(PropertyChangeEvent evt) {
				JFormattedTextField field = (JFormattedTextField)evt.getSource();
				if (evt.getPropertyName().equals("value") && evt.getNewValue() != evt.getOldValue()) {
					if (field.getInputVerifier() != null)
						field.getInputVerifier().verify(field);
				}
			}});
	    return df;
	}
	
}


