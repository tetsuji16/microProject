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

	/** A nullable text attribute is displayed as empty; merely visiting it must not create a FieldEdit. */
	@Test
	void refreshedEmptyFontFieldDoesNotCreateAnEditButTypingAndClearingStillDo() throws Exception {
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var undo = new com.microproject.undo.DataFactoryUndoController();
			var pool = com.microproject.model.resource.ResourcePool.createRourcePool("font-no-edit", undo);
			var project = com.microproject.model.task.Project.createProject(pool, undo);
			try {
				project.initialize(false, false);
				var task = project.createScriptedTask();
				task.setName("Font control");
				project.recalculate();
				project.markSaved();
				undo.discardAllEdits();
				var map = new FieldComponentMap(task);
				var field = (JTextField) map.getComponent("Field.fontFamily", 0);
				map.updateAll(); // production tab refresh installs the raw nullable model baseline
				var verifier = (FieldVerifier) field.getInputVerifier();
				org.junit.jupiter.api.Assertions.assertNull(task.getFontFamily());
				org.junit.jupiter.api.Assertions.assertNull(verifier.getValue());
				org.junit.jupiter.api.Assertions.assertEquals("", field.getText());
				org.junit.jupiter.api.Assertions.assertFalse(verifier.hasUnappliedText(field));
				var dirty = project.captureDirtyState();
				long revision = project.getMutationState().revision();
				org.junit.jupiter.api.Assertions.assertTrue(verifier.verify(field));
				org.junit.jupiter.api.Assertions.assertNull(task.getFontFamily());
				org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(), undo.getUndoNames(10),
					"leaving an untouched blank font field must not invent an Undo operation");
				org.junit.jupiter.api.Assertions.assertEquals(dirty, project.captureDirtyState());
				org.junit.jupiter.api.Assertions.assertEquals(revision, project.getMutationState().revision());
				org.junit.jupiter.api.Assertions.assertTrue(verifier.verify(field));
				org.junit.jupiter.api.Assertions.assertFalse(undo.canUndo());

				field.setText("Dialog");
				org.junit.jupiter.api.Assertions.assertTrue(verifier.verify(field));
				org.junit.jupiter.api.Assertions.assertEquals("Dialog", task.getFontFamily());
				org.junit.jupiter.api.Assertions.assertEquals(1, undo.getUndoNames(10).size());
				map.updateAll();
				field.setText("");
				org.junit.jupiter.api.Assertions.assertTrue(verifier.verify(field));
				org.junit.jupiter.api.Assertions.assertNull(task.getFontFamily(), "clearing an authored font is a real edit");
				org.junit.jupiter.api.Assertions.assertEquals(2, undo.getUndoNames(10).size());
				undo.undo();
				org.junit.jupiter.api.Assertions.assertEquals("Dialog", task.getFontFamily());
				undo.redo();
				org.junit.jupiter.api.Assertions.assertNull(task.getFontFamily());
				map.updateAll();
				org.junit.jupiter.api.Assertions.assertTrue(verifier.verify(field));
				org.junit.jupiter.api.Assertions.assertEquals(2, undo.getUndoNames(10).size());
			} finally {
				project.dispose();
			}
		});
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

	@Test
	void preeditAndPureCancellationCannotChangeTheUnderlyingRoundedValue() throws Exception {
		var calls = new java.util.concurrent.atomic.AtomicInteger();
		var inputRef = new java.util.concurrent.atomic.AtomicReference<javax.swing.JFormattedTextField>();
		var verifierRef = new java.util.concurrent.atomic.AtomicReference<FieldVerifier>();
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var field = rejectingPercentField(calls);
			var spinner = com.microproject.ui.view.spreadsheet.editor.SpinEditor.getJSpinnerInstance(field, 1D / 3, false);
			var input = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
			var verifier = new FieldVerifier(field, emptyRef(), 1D / 3);
			input.setInputVerifier(verifier);
			ComponentFactory.installTextStateTracker(input);
			inputRef.set(input); verifierRef.set(verifier);
			input.selectAll();
			fireIme(input, "5", 0);
			org.junit.jupiter.api.Assertions.assertEquals("5", input.getText());
			org.junit.jupiter.api.Assertions.assertFalse(verifier.verify(input));
			org.junit.jupiter.api.Assertions.assertEquals(0, calls.get(), "preedit reached model setter");
			org.junit.jupiter.api.Assertions.assertFalse(verifier.shouldYieldFocus(input));
			// Formatter reset is a separate existing Escape action; it must not reset
			// a field while the input method still owns the composing text.
			input.getActionMap().get("reset-field-edit").actionPerformed(new java.awt.event.ActionEvent(input, 0, "escape"));
			org.junit.jupiter.api.Assertions.assertEquals("5", input.getText());
			fireIme(input, "", 0);
			org.junit.jupiter.api.Assertions.assertFalse(verifier.verify(input), "wait for Swing cancellation to settle");
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var input = inputRef.get(); var verifier = verifierRef.get();
			org.junit.jupiter.api.Assertions.assertEquals("33%", input.getText());
			org.junit.jupiter.api.Assertions.assertFalse(verifier.hasUnappliedText(input));
			org.junit.jupiter.api.Assertions.assertTrue(verifier.verify(input));
			org.junit.jupiter.api.Assertions.assertEquals(0, calls.get());
			org.junit.jupiter.api.Assertions.assertEquals(1D / 3, verifier.getValue());
			input.selectAll();
			fireIme(input, "33%", 3);
			org.junit.jupiter.api.Assertions.assertTrue(verifier.hasUnappliedText(input), "confirmed identical text is an edit");
			org.junit.jupiter.api.Assertions.assertFalse(verifier.verify(input));
			org.junit.jupiter.api.Assertions.assertEquals(1, calls.get());
		});
	}

	@Test
	void sharedTrackerRestoresOnlyACancelledDraftAndRetainsCommittedPrefix() throws Exception {
		var text = new javax.swing.JTextArea("before Draft after");
		var parent = new javax.swing.JPanel();
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			parent.add(text); text.select(7, 12);
			com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.trackComposition(parent);
			int count = text.getInputMethodListeners().length;
			com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.trackComposition(parent);
			org.junit.jupiter.api.Assertions.assertEquals(count, text.getInputMethodListeners().length);
			fireIme(text, "ほぞん", 0);
			org.junit.jupiter.api.Assertions.assertEquals("before ほぞん after", text.getText());
			text.setVisible(false);
			org.junit.jupiter.api.Assertions.assertTrue(com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.hasComposition(parent), "hidden tab can still be bound");
			text.dispatchEvent(new java.awt.event.InputMethodEvent(text, java.awt.event.InputMethodEvent.CARET_POSITION_CHANGED, null, null));
			org.junit.jupiter.api.Assertions.assertTrue(com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.hasComposition(parent));
			fireIme(text, "", 0);
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			org.junit.jupiter.api.Assertions.assertEquals("before Draft after", text.getText());
			org.junit.jupiter.api.Assertions.assertEquals("Draft", text.getSelectedText());
			org.junit.jupiter.api.Assertions.assertFalse(com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.hasComposition(parent));
			text.setVisible(true);
			fireIme(text, "保ほ", 1);
			org.junit.jupiter.api.Assertions.assertTrue(com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.hasComposition(parent));
			fireIme(text, "", 0);
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			org.junit.jupiter.api.Assertions.assertEquals("before 保 after", text.getText(), "committed prefix survives cancelled remainder");
			org.junit.jupiter.api.Assertions.assertFalse(com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.hasComposition(parent));
			text.selectAll(); fireIme(text, "新規", 0); fireIme(text, "", 0);
			// A newer programmatic draft before the deferred settlement is never overwritten.
			text.setText("Newer");
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			org.junit.jupiter.api.Assertions.assertEquals("Newer", text.getText());
			org.junit.jupiter.api.Assertions.assertFalse(com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.hasComposition(parent));
		});
	}

	@Test
	void liveFieldMapRefreshAndRebindRetainOnlyTheOwningDraft() throws Exception {
		var undo = new com.microproject.undo.DataFactoryUndoController();
		var project = com.microproject.model.task.Project.createProject(
			com.microproject.model.resource.ResourcePool.createRourcePool("ime refresh", undo), undo);
		var otherUndo = new com.microproject.undo.DataFactoryUndoController();
		var otherProject = com.microproject.model.task.Project.createProject(
			com.microproject.model.resource.ResourcePool.createRourcePool("other document", otherUndo), otherUndo);
		var mapRef = new java.util.concurrent.atomic.AtomicReference<FieldComponentMap>();
		var nameRef = new java.util.concurrent.atomic.AtomicReference<javax.swing.text.JTextComponent>();
		var aRef = new java.util.concurrent.atomic.AtomicReference<com.microproject.model.task.NormalTask>();
		var bRef = new java.util.concurrent.atomic.AtomicReference<com.microproject.model.task.NormalTask>();
		var clean = new java.util.concurrent.atomic.AtomicReference<java.awt.Color>();
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			project.initialize(false, false);
			var a = project.createScriptedTask(); a.setName("Original");
			otherProject.initialize(false, false);
			var b = otherProject.createScriptedTask(); b.setName("Second");
			var map = new FieldComponentMap(a);
			var name = (javax.swing.text.JTextComponent) map.getComponent("Field.name", 0);
			mapRef.set(map); nameRef.set(name); aRef.set(a); bRef.set(b);
			clean.set(name.getForeground());
			name.selectAll(); fireIme(name, "ほぞん", 0);
			a.setName("External");
			map.updateAll(); // normal same-owner model notification
			org.junit.jupiter.api.Assertions.assertEquals("ほぞん", name.getText());
			org.junit.jupiter.api.Assertions.assertEquals("Original", ((FieldVerifier) name.getInputVerifier()).getValue());
			fireIme(name, "", 0);
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> { }); // restore and then refresh
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var map = mapRef.get(); var name = nameRef.get(); var a = aRef.get(); var b = bRef.get();
			var verifier = (FieldVerifier) name.getInputVerifier();
			org.junit.jupiter.api.Assertions.assertEquals("External", name.getText(), "cancelled clean draft reveals current model");
			org.junit.jupiter.api.Assertions.assertEquals("External", verifier.getValue());
			org.junit.jupiter.api.Assertions.assertFalse(verifier.hasUnappliedText(name));
			org.junit.jupiter.api.Assertions.assertEquals(clean.get(), name.getForeground(), "cancel must not mark field dirty");
			name.setText("Private draft"); name.selectAll(); fireIme(name, "ほぞん", 0);
			map.updateAll(); fireIme(name, "", 0);
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> { });
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var map = mapRef.get(); var name = nameRef.get(); var a = aRef.get(); var b = bRef.get();
			var verifier = (FieldVerifier) name.getInputVerifier();
			org.junit.jupiter.api.Assertions.assertEquals("Private draft", name.getText(), "an earlier uncommitted draft must survive");
			org.junit.jupiter.api.Assertions.assertEquals("External", verifier.getValue());
			org.junit.jupiter.api.Assertions.assertTrue(verifier.hasUnappliedText(name));
			org.junit.jupiter.api.Assertions.assertEquals("External", a.getName());
			name.selectAll(); fireIme(name, "ほぞん", 0); fireIme(name, "", 0);
			map.setObject(b); // explicit owner change while cancellation is queued
			org.junit.jupiter.api.Assertions.assertSame(otherProject, map.getDataFactory());
			org.junit.jupiter.api.Assertions.assertEquals("Second", name.getText());
			org.junit.jupiter.api.Assertions.assertEquals("Second", verifier.getValue());
		});
		javax.swing.SwingUtilities.invokeAndWait(() -> { });
		javax.swing.SwingUtilities.invokeAndWait(() -> {
			var name = nameRef.get(); var a = aRef.get(); var b = bRef.get();
			var verifier = (FieldVerifier) name.getInputVerifier();
			org.junit.jupiter.api.Assertions.assertEquals("Second", name.getText(), "deferred old-owner restore cannot touch new owner");
			org.junit.jupiter.api.Assertions.assertFalse(verifier.hasUnappliedText(name));
			long revision = project.getMutationState().revision();
			boolean couldUndo = undo.canUndo();
			long otherRevision = otherProject.getMutationState().revision();
			boolean otherCouldUndo = otherUndo.canUndo();
			org.junit.jupiter.api.Assertions.assertTrue(verifier.verify(name));
			org.junit.jupiter.api.Assertions.assertEquals("External", a.getName());
			org.junit.jupiter.api.Assertions.assertEquals("Second", b.getName());
			org.junit.jupiter.api.Assertions.assertEquals(revision, project.getMutationState().revision());
			org.junit.jupiter.api.Assertions.assertEquals(couldUndo, undo.canUndo());
			org.junit.jupiter.api.Assertions.assertEquals(otherRevision, otherProject.getMutationState().revision());
			org.junit.jupiter.api.Assertions.assertEquals(otherCouldUndo, otherUndo.canUndo());
		});
	}

	private static void fireIme(javax.swing.text.JTextComponent input, String text, int committed) {
		input.dispatchEvent(new java.awt.event.InputMethodEvent(input, java.awt.event.InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
			new java.text.AttributedString(text).getIterator(), committed, null, null));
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
