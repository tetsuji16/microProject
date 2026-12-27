/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.dialog.util;

import static org.junit.jupiter.api.Assertions.assertSame;

import javax.swing.JComponent;
import javax.swing.JSpinner;
import javax.swing.JTextField;

import org.junit.jupiter.api.Test;

class FieldVerifierTest {
	@Test
	void spinnerEditorResolvesToItsValueHoldingSpinner() {
		JSpinner spinner = new JSpinner();
		JTextField editor = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();

		assertSame(spinner, FieldVerifier.valueHoldingComponent(editor));
	}

	@Test
	void componentWithoutAParentRemainsTheValueHoldingComponent() {
		JComponent component = new JTextField();

		assertSame(component, FieldVerifier.valueHoldingComponent(component));
	}

	@Test
	void escapedRoundedNumberIsNotInputAndDoesNotCommitOnLeave() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var field = rejectingPercentField(new java.util.concurrent.atomic.AtomicInteger());
			var spinner = com.microproject.ui.view.spreadsheet.editor.SpinEditor.getJSpinnerInstance(field, 1D / 3, false);
			var input = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
			var verifier = new FieldVerifier(field, emptyRef(), 1D / 3);
			input.setInputVerifier(verifier);
			var inputMap = input.getInputMap();
			var stroke = javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0);
			Object originalResetKey = inputMap.get(stroke);
			var originalAction = input.getActionMap().get(originalResetKey);
			var originalKeys = java.util.Set.of(inputMap.allKeys());
			ComponentFactory.installTextStateTracker(input);
			assertSame(inputMap, input.getInputMap());
			assertSame(originalResetKey, inputMap.get(stroke));
			org.junit.jupiter.api.Assertions.assertEquals(originalKeys, java.util.Set.of(inputMap.allKeys()));
			org.junit.jupiter.api.Assertions.assertNotSame(originalAction, input.getActionMap().get(originalResetKey));
			String original = input.getText();
			org.junit.jupiter.api.Assertions.assertEquals("33%", original);
			typeText(input, verifier, "5%");
			org.junit.jupiter.api.Assertions.assertTrue(verifier.hasUnappliedText(input));
			// Swing's CancelAction resolves the last focused text component, not ActionEvent.source.
			// Deliver its genuine focus notifications in the headless test.
			for (var listener : input.getFocusListeners())
				listener.focusGained(new java.awt.event.FocusEvent(input, java.awt.event.FocusEvent.FOCUS_GAINED));
			Object reset = input.getInputMap().get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0));
			org.junit.jupiter.api.Assertions.assertNotNull(reset);
			var action = input.getActionMap().get(reset);
			org.junit.jupiter.api.Assertions.assertTrue(action.isEnabled());
			action.actionPerformed(new java.awt.event.ActionEvent(input, 0, "escape"));
			org.junit.jupiter.api.Assertions.assertFalse(action.isEnabled());
			org.junit.jupiter.api.Assertions.assertEquals(original, input.getText());
			org.junit.jupiter.api.Assertions.assertFalse(verifier.hasUnappliedText(input));
			org.junit.jupiter.api.Assertions.assertTrue(verifier.verify(input));
			org.junit.jupiter.api.Assertions.assertEquals(1D / 3, verifier.getValue());
		});
	}

	@Test
	void trackingDoesNotInstallAResetActionOrAKeyBindingWhenNoneExists() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var field = new javax.swing.JFormattedTextField();
			field.setActionMap(new javax.swing.ActionMap());
			var inputMap = field.getInputMap();
			var originalKeys = java.util.Set.of(inputMap.allKeys());
			ComponentFactory.installTextStateTracker(field);
			assertSame(inputMap, field.getInputMap());
			org.junit.jupiter.api.Assertions.assertEquals(originalKeys, java.util.Set.of(inputMap.allKeys()));
			org.junit.jupiter.api.Assertions.assertNull(field.getActionMap().get("reset-field-edit"));
		});
	}

	@Test
	void refusedSameTextRemainsPendingOnEveryVerificationAttempt() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var calls = new java.util.concurrent.atomic.AtomicInteger();
			var field = rejectingPercentField(calls);
			var spinner = com.microproject.ui.view.spreadsheet.editor.SpinEditor.getJSpinnerInstance(field, 1D / 3, false);
			var input = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
			var verifier = new FieldVerifier(field, emptyRef(), 1D / 3);
			input.setInputVerifier(verifier);
			ComponentFactory.installTextStateTracker(input);
			String original = input.getText();
			typeText(input, verifier, original);
			org.junit.jupiter.api.Assertions.assertFalse(verifier.verify(input));
			org.junit.jupiter.api.Assertions.assertTrue(verifier.hasUnappliedText(input));
			org.junit.jupiter.api.Assertions.assertFalse(verifier.verify(input));
			org.junit.jupiter.api.Assertions.assertEquals(2, calls.get());
			org.junit.jupiter.api.Assertions.assertEquals(original, input.getText());
			org.junit.jupiter.api.Assertions.assertEquals(1D / 3, verifier.getValue());
		});
	}

	private static void typeText(javax.swing.JFormattedTextField input, FieldVerifier verifier, String text) {
		input.setText(text);
		verifier.textChanged(new java.awt.event.KeyEvent(input, java.awt.event.KeyEvent.KEY_TYPED, 0, 0,
			java.awt.event.KeyEvent.VK_UNDEFINED, '3'));
	}

	private static com.microproject.field.Field rejectingPercentField(java.util.concurrent.atomic.AtomicInteger calls) {
		return new com.microproject.field.Field() {
			@Override public String getId() { return "Field.testPercent"; }
			@Override public boolean isPercent() { return true; }
			@Override public Object getValue(com.microproject.field.ObjectRef ref, com.microproject.field.FieldContext context) { return 1D / 3; }
			@Override public void setValue(com.microproject.field.ObjectRef ref, Object source, Object value,
					com.microproject.field.FieldContext context) throws com.microproject.field.FieldParseException {
				calls.incrementAndGet();
				throw new com.microproject.field.FieldParseException("refused test value");
			}
		};
	}

	private static com.microproject.field.ObjectRef emptyRef() {
		return new com.microproject.field.ObjectRef() {
			public com.microproject.node.Node getNode() { return null; }
			public com.microproject.node.model.WalkersNodeModel getNodeModel() { return null; }
			public Object getObject() { return null; }
			public java.util.Collection<?> getCollection() { return null; }
			public com.microproject.node.model.NodeModelDataFactory getDataFactory() { return null; }
		};
	}
}
